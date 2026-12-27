package MainApp.util;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Google OpenID Connect authorization-code flow for the installed desktop app. */
public final class GoogleAuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    /** Loopback server whose success page is still open in the browser. */
    private static final Object SERVER_LOCK = new Object();
    private static HttpServer activeServer;
    private static ExecutorService activeExecutor;

    private GoogleAuthService() {
    }

    public static User signIn() throws Exception {
        String clientId = System.getProperty("guessit.google.clientId");
        if (!EnvConfig.present(clientId)) {
            clientId = EnvConfig.os("GUESSIT_GOOGLE_CLIENT_ID");
        }
        if (!EnvConfig.present(clientId)) {
            clientId = EnvConfig.dotenv("GUESSIT_GOOGLE_CLIENT_ID");
        }
        if (!EnvConfig.present(clientId)) {
            throw new IllegalStateException(
                    "Google sign-in is not configured. Set GUESSIT_GOOGLE_CLIENT_ID "
                            + "in .env or the environment to your Google OAuth desktop client ID.");
        }
        clientId = clientId.trim();

        String state = randomUrlToken(32);
        String pageToken = randomUrlToken(18);
        String verifier = randomUrlToken(64);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256")
                        .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        CompletableFuture<String> authorizationCode = new CompletableFuture<>();
        CompletableFuture<SignInOutcome> outcome = new CompletableFuture<>();
        ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "guessit-google-callback");
            thread.setDaemon(true);
            return thread;
        });
        HttpServer callbackServer = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        callbackServer.setExecutor(executor);
        callbackServer.createContext("/oauth2callback", exchange ->
                handleCallback(exchange, state, pageToken, authorizationCode, outcome));
        callbackServer.createContext("/dashboard", exchange ->
                handleDashboard(exchange, pageToken));
        callbackServer.createContext("/signout", exchange ->
                handleSignOut(exchange, pageToken, callbackServer, executor));
        callbackServer.start();
        replaceActiveServer(callbackServer, executor);

        boolean keepServer = false;
        try {
            String redirectUri = "http://127.0.0.1:"
                    + callbackServer.getAddress().getPort() + "/oauth2callback";
            String authorizationUri = "https://accounts.google.com/o/oauth2/v2/auth?"
                    + form(Map.of(
                    "client_id", clientId,
                    "redirect_uri", redirectUri,
                    "response_type", "code",
                    "scope", "openid email profile",
                    "state", state,
                    "code_challenge", challenge,
                    "code_challenge_method", "S256",
                    "access_type", "online",
                    "prompt", "select_account"));
            if (!Desktop.isDesktopSupported()
                    || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                throw new IllegalStateException(
                        "This computer cannot open a browser for Google sign-in.");
            }
            Desktop.getDesktop().browse(URI.create(authorizationUri));
            String code = authorizationCode.get(3, TimeUnit.MINUTES);

            Map<String, Object> tokens = exchangeCode(code, clientId, redirectUri, verifier);
            Object tokenValue = tokens.get("access_token");
            if (!(tokenValue instanceof String accessToken) || accessToken.isBlank()) {
                throw new IOException("Google did not return an access token.");
            }
            Map<String, Object> profile = loadProfile(accessToken);
            Object emailValue = profile.get("email");
            Object verifiedValue = profile.get("email_verified");
            if (!(emailValue instanceof String email)
                    || !Boolean.TRUE.equals(verifiedValue)) {
                throw new IOException("Google did not provide a verified email address.");
            }
            String name = profile.get("name") instanceof String value ? value : "";
            User user = AuthDao.googleAccount(email, name);
            // Lets the waiting callback page render the signed-in name and email.
            outcome.complete(new SignInOutcome(true, name, email));
            // The success page's Dashboard / Sign out buttons keep using this
            // loopback server until the next sign-in or the app exits.
            keepServer = true;
            return user;
        } finally {
            outcome.complete(new SignInOutcome(false, "", ""));
            if (!keepServer) {
                releaseActiveServer(callbackServer, executor);
            }
        }
    }

    /** Result shown on the browser tab once the app has finished signing in. */
    private record SignInOutcome(boolean ok, String name, String email) {
    }

    private static void replaceActiveServer(HttpServer server, ExecutorService executor) {
        HttpServer previousServer;
        ExecutorService previousExecutor;
        synchronized (SERVER_LOCK) {
            previousServer = activeServer;
            previousExecutor = activeExecutor;
            activeServer = server;
            activeExecutor = executor;
        }
        stopServer(previousServer, previousExecutor, 0);
    }

    private static void releaseActiveServer(HttpServer server, ExecutorService executor) {
        synchronized (SERVER_LOCK) {
            if (activeServer == server) {
                activeServer = null;
                activeExecutor = null;
            }
        }
        stopServer(server, executor, 1);
    }

    private static void stopServer(HttpServer server, ExecutorService executor,
                                   int delaySeconds) {
        if (server != null) {
            server.stop(delaySeconds);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /** Background release so the response being written can finish first. */
    private static void releaseActiveServerLater(HttpServer server, ExecutorService executor) {
        Thread closer = new Thread(
                () -> releaseActiveServer(server, executor),
                "guessit-google-callback-close");
        closer.setDaemon(true);
        closer.start();
    }

    private static void handleCallback(HttpExchange exchange, String expectedState,
                                      String pageToken,
                                      CompletableFuture<String> result,
                                      CompletableFuture<SignInOutcome> outcome) throws IOException {
        byte[] body;
        int status = 200;
        try {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                throw new IOException("Unexpected Google sign-in response.");
            }
            Map<String, String> parameters = queryParameters(
                    exchange.getRequestURI().getRawQuery());
            String receivedState = parameters.get("state");
            if (receivedState == null || !MessageDigest.isEqual(
                    expectedState.getBytes(StandardCharsets.US_ASCII),
                    receivedState.getBytes(StandardCharsets.US_ASCII))) {
                throw new IOException("Google sign-in state did not match.");
            }
            if (parameters.containsKey("error")) {
                throw new IOException("Google sign-in was cancelled or denied.");
            }
            String code = parameters.get("code");
            if (code == null || code.isBlank()) {
                throw new IOException("Google did not return an authorization code.");
            }
            if (!result.complete(code)) {
                throw new IOException("This sign-in request has already been completed.");
            }
            SignInOutcome signIn = outcome.get(25, TimeUnit.SECONDS);
            if (!signIn.ok()) {
                throw new IOException("Google sign-in could not be completed.");
            }
            body = successPage(signIn.name(), signIn.email(), pageToken)
                    .getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            status = 400;
            result.completeExceptionally(new IOException(
                    "Google sign-in could not be completed."));
            body = errorPage().getBytes(StandardCharsets.UTF_8);
        }
        respond(exchange, status, body);
    }

    private static void handleDashboard(HttpExchange exchange, String pageToken)
            throws IOException {
        if (!validPageRequest(exchange, pageToken)) {
            respond(exchange, 403, "Not allowed.".getBytes(StandardCharsets.UTF_8));
            return;
        }
        runOnFxThread(GoogleAuthService::focusAppWindow);
        respond(exchange, 200, "GuessIt is open".getBytes(StandardCharsets.UTF_8));
    }

    private static void handleSignOut(HttpExchange exchange, String pageToken,
                                      HttpServer server, ExecutorService executor)
            throws IOException {
        if (!validPageRequest(exchange, pageToken)) {
            respond(exchange, 403, "Not allowed.".getBytes(StandardCharsets.UTF_8));
            return;
        }
        runOnFxThread(GoogleAuthService::signOutInApp);
        respond(exchange, 200, signedOutPage().getBytes(StandardCharsets.UTF_8));
        releaseActiveServerLater(server, executor);
    }

    private static boolean validPageRequest(HttpExchange exchange, String pageToken) {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            return false;
        }
        String provided = queryParameters(exchange.getRequestURI().getRawQuery()).get("t");
        return provided != null && MessageDigest.isEqual(
                pageToken.getBytes(StandardCharsets.US_ASCII),
                provided.getBytes(StandardCharsets.US_ASCII));
    }

    private static void respond(HttpExchange exchange, int status, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private static void runOnFxThread(Runnable action) {
        try {
            javafx.application.Platform.runLater(action);
        } catch (RuntimeException ignored) {
            // JavaFX toolkit is not running (e.g. in tests).
        }
    }

    private static void focusAppWindow() {
        try {
            javafx.stage.Stage stage = Navigator.stage();
            if (stage == null) {
                return;
            }
            if (stage.isIconified()) {
                stage.setIconified(false);
            }
            stage.toFront();
            stage.requestFocus();
        } catch (RuntimeException ignored) {
            // Focusing is best effort.
        }
    }

    private static void signOutInApp() {
        try {
            if (Session.signedIn()) {
                AuthLogout.run();
            }
            for (String page : new String[]{"menu", "cards", "movie", "song", "celebrity",
                    "admin", "play", "result"}) {
                Navigator.clear(page);
            }
            Navigator.go("login");
        } catch (RuntimeException ignored) {
            // The browser page still confirms the sign-out.
        }
        focusAppWindow();
    }

    private static String errorPage() {
        return "<!doctype html><meta charset=\"utf-8\"><title>GuessIt</title>"
                + "<p>Google sign-in could not be completed. Return to GuessIt and try again.</p>";
    }

    private static String successPage(String name, String email, String pageToken) {
        String displayName = name == null || name.isBlank() ? "Google user" : name.trim();
        String initial = displayName.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
        String token = encode(pageToken);
        return LOGIN_SUCCESS_HTML
                .replace("{{INITIAL}}", escapeHtml(initial))
                .replace("{{NAME}}", escapeHtml(displayName))
                .replace("{{EMAIL}}", escapeHtml(email == null ? "" : email.trim()))
                .replace("{{DASHBOARD_URL}}", "/dashboard?t=" + token)
                .replace("{{SIGNOUT_URL}}", "/signout?t=" + token);
    }

    private static String signedOutPage() {
        return SIGNED_OUT_HTML;
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static Map<String, Object> exchangeCode(String code, String clientId,
                                                     String redirectUri, String verifier)
            throws IOException, InterruptedException {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("code", code);
        parameters.put("client_id", clientId);
        parameters.put("redirect_uri", redirectUri);
        parameters.put("grant_type", "authorization_code");
        parameters.put("code_verifier", verifier);
        String clientSecret = System.getProperty("guessit.google.clientSecret");
        if (!EnvConfig.present(clientSecret)) {
            clientSecret = EnvConfig.os("GUESSIT_GOOGLE_CLIENT_SECRET");
        }
        if (!EnvConfig.present(clientSecret)) {
            clientSecret = EnvConfig.dotenv("GUESSIT_GOOGLE_CLIENT_SECRET");
        }
        if (EnvConfig.present(clientSecret)) {
            parameters.put("client_secret", clientSecret.trim());
        }
        String body = form(parameters);
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("https://oauth2.googleapis.com/token"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("Google could not exchange the sign-in code.");
        }
        return JsonObject.parse(response.body());
    }

    private static Map<String, Object> loadProfile(String accessToken)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("https://openidconnect.googleapis.com/v1/userinfo"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("Google could not verify the signed-in account.");
        }
        return JsonObject.parse(response.body());
    }

    static Map<String, Object> parseResponse(String response) throws IOException {
        return JsonObject.parse(response);
    }

    private static String randomUrlToken(int bytesCount) {
        byte[] bytes = new byte[bytesCount];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String form(Map<String, String> values) {
        List<String> pairs = new ArrayList<>();
        values.forEach((key, value) -> pairs.add(encode(key) + "=" + encode(value)));
        return String.join("&", pairs);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static Map<String, String> queryParameters(String query) {
        Map<String, String> result = new LinkedHashMap<>();
        if (query == null || query.isBlank()) {
            return result;
        }
        for (String pair : query.split("&")) {
            int separator = pair.indexOf('=');
            String key = separator < 0 ? pair : pair.substring(0, separator);
            String value = separator < 0 ? "" : pair.substring(separator + 1);
            result.put(URLDecoder.decode(key, StandardCharsets.UTF_8),
                    URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return result;
    }

    /**
     * Browser page returned to the loopback callback after a successful Google
     * sign-in. The demo values are filled in server-side by {@link #successPage}.
     */
    private static final String LOGIN_SUCCESS_HTML = """
            <!DOCTYPE html>
            <html lang="en" data-bs-theme="light">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>Login Successful</title>

                <!-- Apply the saved theme before paint to avoid a flash -->
                <script>
                    (function () {
                        var t = null;
                        try { t = localStorage.getItem('google-login-theme'); } catch (e) {}
                        if (!t && window.matchMedia) {
                            t = window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
                        }
                        document.documentElement.setAttribute('data-bs-theme', t || 'light');
                    })();
                </script>

                <link href="https://cdn.jsdelivr.net/npm/bootstrap@5.3.8/dist/css/bootstrap.min.css" rel="stylesheet"
                      integrity="sha384-sRIl4kxILFvY47J16cr9ZwB07vP4J8+LH7qKQnuqkuIAvNWLzeN8tE5YBujZqJLB" crossorigin="anonymous">

                <style>
                    :root {
                        --page-bg: #f6f8fa;
                        --card-bg: #ffffff;
                        --ring: rgba(25, 135, 84, .18);
                    }
                    [data-bs-theme="dark"] {
                        --page-bg: #0b1120;
                        --card-bg: #151d2e;
                        --ring: rgba(25, 135, 84, .3);
                    }

                    body {
                        min-height: 100vh;
                        display: grid;
                        place-items: center;
                        background:
                            radial-gradient(1200px 500px at 50% -10%, rgba(66, 133, 244, .14), transparent 60%),
                            var(--page-bg);
                        padding: 1.5rem;
                        transition: background-color .25s ease;
                    }

                    .success-card {
                        background: var(--card-bg);
                        max-width: 460px;
                        width: 100%;
                        border-radius: 1.25rem;
                        box-shadow: 0 20px 50px rgba(15, 23, 42, .12);
                        padding: 2.5rem 2rem;
                        text-align: center;
                        animation: rise .5s ease both;
                    }
                    @keyframes rise {
                        from { opacity: 0; transform: translateY(14px); }
                        to   { opacity: 1; transform: translateY(0); }
                    }

                    /* Animated check mark */
                    .check-wrap {
                        width: 88px;
                        height: 88px;
                        margin: 0 auto 1.25rem;
                        border-radius: 50%;
                        background: #198754;
                        box-shadow: 0 0 0 10px var(--ring);
                        display: grid;
                        place-items: center;
                        animation: pop .45s .1s ease both;
                    }
                    @keyframes pop {
                        0%   { transform: scale(.4); opacity: 0; }
                        70%  { transform: scale(1.06); }
                        100% { transform: scale(1); opacity: 1; }
                    }
                    .check-wrap svg { width: 42px; height: 42px; }
                    .check-wrap path {
                        stroke-dasharray: 60;
                        stroke-dashoffset: 60;
                        animation: draw .45s .4s ease forwards;
                    }
                    @keyframes draw { to { stroke-dashoffset: 0; } }

                    .google-badge {
                        display: inline-flex;
                        align-items: center;
                        gap: .45rem;
                        font-size: .8rem;
                        color: var(--bs-secondary-color);
                        border: 1px solid var(--bs-border-color);
                        border-radius: 999px;
                        padding: .25rem .75rem;
                        margin-bottom: 1rem;
                    }

                    .avatar {
                        width: 56px;
                        height: 56px;
                        border-radius: 50%;
                        display: grid;
                        place-items: center;
                        font-weight: 700;
                        font-size: 1.25rem;
                        color: #fff;
                        background: linear-gradient(135deg, #4285f4, #7c3aed);
                        margin: 0 auto .75rem;
                    }

                    .user-name  { font-weight: 600; margin-bottom: .1rem; }
                    .user-email { color: var(--bs-secondary-color); font-size: .9rem; margin-bottom: 1.5rem; }

                    .details {
                        text-align: left;
                        font-size: .82rem;
                        border: 1px solid var(--bs-border-color);
                        border-radius: .75rem;
                        padding: .75rem 1rem;
                        margin-bottom: 1.5rem;
                    }
                    .details div { display: flex; justify-content: space-between; gap: 1rem; padding: .15rem 0; }
                    .details span:first-child { color: var(--bs-secondary-color); }
                    .details code { font-size: .78rem; word-break: break-all; }

                    .btn-google {
                        background: #1a73e8;
                        border-color: #1a73e8;
                        color: #fff;
                        font-weight: 600;
                        border-radius: .6rem;
                        padding: .6rem 1rem;
                    }
                    .btn-google:hover { background: #1765cc; border-color: #1765cc; color: #fff; }

                    .btn-signout {
                        display: inline-flex;
                        align-items: center;
                        justify-content: center;
                        gap: .4rem;
                        font-size: .9rem;
                        font-weight: 600;
                        color: var(--bs-body-color);
                        background: transparent;
                        border: 1px solid var(--bs-border-color);
                        border-radius: .6rem;
                        padding: .55rem 1.25rem;
                        text-decoration: none;
                        transition: background-color .15s ease, border-color .15s ease, color .15s ease;
                    }
                    .btn-signout:hover {
                        background: rgba(220, 53, 69, .1);
                        border-color: #dc3545;
                        color: #dc3545;
                    }

                    .theme-toggle {
                        position: fixed;
                        top: 1rem;
                        right: 1rem;
                        border-radius: 999px;
                    }

                    .small-note { font-size: .78rem; color: var(--bs-secondary-color); }
                </style>
            </head>
            <body>

            <button id="themeToggle" class="btn btn-sm btn-outline-secondary theme-toggle" type="button"
                    aria-label="Toggle light and dark theme">
                <span id="themeIcon" aria-hidden="true">🌙</span>
                <span id="themeLabel">Dark</span>
            </button>

            <main class="success-card" role="main">
                <div class="check-wrap" aria-hidden="true">
                    <svg viewBox="0 0 52 52" fill="none">
                        <path d="M14 27 L23 36 L38 18" stroke="#fff" stroke-width="5"
                              stroke-linecap="round" stroke-linejoin="round"/>
                    </svg>
                </div>

                <h1 class="h4 mb-2">Login successful</h1>
                <p class="mb-3 text-secondary">You have been signed in with your Google account.</p>

                <div class="google-badge">
                    <svg width="14" height="14" viewBox="0 0 48 48" aria-hidden="true">
                        <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"/>
                        <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"/>
                        <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"/>
                        <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"/>
                    </svg>
                    Signed in with Google
                </div>

                <div class="avatar" id="avatar" aria-hidden="true">{{INITIAL}}</div>
                <div class="user-name" id="userName">{{NAME}}</div>
                <div class="user-email" id="userEmail">{{EMAIL}}</div>

                <div class="details" aria-label="Login details">
                    <div><span>Provider</span><span>Google OAuth 2.0</span></div>
                    <div><span>Status</span><span class="text-success fw-semibold">Authenticated</span></div>
                    <div><span>Time</span><span id="loginTime">-</span></div>
                </div>

                <a href="{{DASHBOARD_URL}}" id="continueBtn" class="btn btn-google w-100 mb-2" role="button">Continue to dashboard</a>
                <a href="{{SIGNOUT_URL}}" class="btn-signout" role="button">
                    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                        <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/>
                        <polyline points="16 17 21 12 16 7"/>
                        <line x1="21" y1="12" x2="9" y2="12"/>
                    </svg>
                    Sign out
                </a>
            </main>

            <script src="https://cdn.jsdelivr.net/npm/bootstrap@5.3.8/dist/js/bootstrap.bundle.min.js"
                    integrity="sha384-FKyoEForCGlyvwx9Hj09JcYn3nv7wiPVlz7YYwJrWVcXK/BmnVDxM+D2scQbITxI"
                    crossorigin="anonymous"></script>

            <script>
                (function () {
                    var KEY = 'google-login-theme';
                    var root = document.documentElement;
                    var btn = document.getElementById('themeToggle');
                    var icon = document.getElementById('themeIcon');
                    var label = document.getElementById('themeLabel');

                    function paint(theme, persist) {
                        var dark = theme === 'dark';
                        root.setAttribute('data-bs-theme', theme);
                        icon.textContent = dark ? '☀️' : '🌙';
                        label.textContent = dark ? 'Light' : 'Dark';
                        if (persist) {
                            try { localStorage.setItem(KEY, theme); } catch (e) {}
                        }
                    }

                    paint(root.getAttribute('data-bs-theme') === 'dark' ? 'dark' : 'light', false);

                    btn.addEventListener('click', function () {
                        paint(root.getAttribute('data-bs-theme') === 'dark' ? 'light' : 'dark', true);
                    });

                    var continueBtn = document.getElementById('continueBtn');
                    continueBtn.addEventListener('click', function (event) {
                        event.preventDefault();
                        continueBtn.textContent = 'Opening GuessIt...';
                        fetch(continueBtn.getAttribute('href'), { cache: 'no-store' })
                            .then(function () {
                                continueBtn.textContent = 'GuessIt is open — you can close this tab';
                                window.close();
                            })
                            .catch(function () {
                                continueBtn.textContent = 'Could not reach GuessIt';
                            });
                    });

                    document.getElementById('loginTime').textContent = new Date().toLocaleString();
                })();
            </script>
            </body>
            </html>
            """;

    /** Self-contained confirmation shown after signing out from the login tab. */
    private static final String SIGNED_OUT_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>Signed Out</title>
                <style>
                    :root {
                        --page-bg: #f6f8fa;
                        --card-bg: #ffffff;
                        --text: #1f2937;
                        --muted: #6b7280;
                        --ring: rgba(220, 53, 69, .18);
                        --line: #e5e7eb;
                    }
                    @media (prefers-color-scheme: dark) {
                        :root {
                            --page-bg: #0b1120;
                            --card-bg: #151d2e;
                            --text: #f3f4f6;
                            --muted: #9ca3af;
                            --ring: rgba(220, 53, 69, .3);
                            --line: #2a3550;
                        }
                    }
                    body {
                        margin: 0;
                        min-height: 100vh;
                        display: grid;
                        place-items: center;
                        padding: 1.5rem;
                        box-sizing: border-box;
                        font-family: "Segoe UI", Arial, sans-serif;
                        background:
                            radial-gradient(1200px 500px at 50% -10%, rgba(66, 133, 244, .14), transparent 60%),
                            var(--page-bg);
                        color: var(--text);
                    }
                    .card {
                        background: var(--card-bg);
                        max-width: 460px;
                        width: 100%;
                        border-radius: 1.25rem;
                        box-shadow: 0 20px 50px rgba(15, 23, 42, .12);
                        padding: 2.5rem 2rem;
                        text-align: center;
                        animation: rise .5s ease both;
                    }
                    @keyframes rise {
                        from { opacity: 0; transform: translateY(14px); }
                        to   { opacity: 1; transform: translateY(0); }
                    }
                    .icon {
                        width: 88px;
                        height: 88px;
                        margin: 0 auto 1.25rem;
                        border-radius: 50%;
                        background: #dc3545;
                        box-shadow: 0 0 0 10px var(--ring);
                        display: grid;
                        place-items: center;
                    }
                    .icon svg { width: 38px; height: 38px; }
                    h1 { font-size: 1.5rem; margin: 0 0 .5rem; }
                    p { color: var(--muted); line-height: 1.6; margin: 0 0 1.5rem; }
                    .btn-close-tab {
                        background: #1a73e8;
                        color: #fff;
                        font-weight: 600;
                        font-size: .95rem;
                        border: 0;
                        border-radius: .6rem;
                        padding: .65rem 1.25rem;
                        cursor: pointer;
                    }
                    .btn-close-tab:hover { background: #1765cc; }
                    .note { font-size: .8rem; margin: 1rem 0 0; }
                </style>
            </head>
            <body>
            <main class="card" role="main">
                <div class="icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24" fill="none" stroke="#fff" stroke-width="2"
                         stroke-linecap="round" stroke-linejoin="round">
                        <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/>
                        <polyline points="16 17 21 12 16 7"/>
                        <line x1="21" y1="12" x2="9" y2="12"/>
                    </svg>
                </div>
                <h1>Signed out</h1>
                <p>You have been signed out of GuessIt on this device.
                   The app is back on the sign-in screen.</p>
                <button type="button" class="btn-close-tab" onclick="window.close()">Close tab</button>
                <p class="note">If the tab does not close, you can close it manually.</p>
            </main>
            </body>
            </html>
            """;

    /** Minimal JSON value parser for the small Google token and userinfo responses. */
    private static final class JsonObject {
        private final String source;
        private int index;

        private JsonObject(String source) {
            this.source = source;
        }

        static Map<String, Object> parse(String source) throws IOException {
            JsonObject parser = new JsonObject(source);
            Object value = parser.readValue();
            parser.skipWhitespace();
            if (!(value instanceof Map<?, ?> map) || parser.index != source.length()) {
                throw new IOException("Google returned an invalid response.");
            }
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IOException("Google returned an invalid response.");
                }
                result.put(key, entry.getValue());
            }
            return result;
        }

        private Object readValue() throws IOException {
            skipWhitespace();
            if (index >= source.length()) {
                throw invalid();
            }
            return switch (source.charAt(index)) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't' -> readLiteral("true", Boolean.TRUE);
                case 'f' -> readLiteral("false", Boolean.FALSE);
                case 'n' -> readLiteral("null", null);
                default -> readNumber();
            };
        }

        private Map<String, Object> readObject() throws IOException {
            Map<String, Object> result = new LinkedHashMap<>();
            index++;
            skipWhitespace();
            if (take('}')) {
                return result;
            }
            do {
                skipWhitespace();
                if (index >= source.length() || source.charAt(index) != '"') {
                    throw invalid();
                }
                String key = readString();
                skipWhitespace();
                if (!take(':')) {
                    throw invalid();
                }
                result.put(key, readValue());
                skipWhitespace();
                if (take('}')) {
                    return result;
                }
            } while (take(','));
            throw invalid();
        }

        private List<Object> readArray() throws IOException {
            List<Object> result = new ArrayList<>();
            index++;
            skipWhitespace();
            if (take(']')) {
                return result;
            }
            do {
                result.add(readValue());
                skipWhitespace();
                if (take(']')) {
                    return result;
                }
            } while (take(','));
            throw invalid();
        }

        private String readString() throws IOException {
            if (!take('"')) {
                throw invalid();
            }
            StringBuilder result = new StringBuilder();
            while (index < source.length()) {
                char ch = source.charAt(index++);
                if (ch == '"') {
                    return result.toString();
                }
                if (ch == '\\') {
                    if (index >= source.length()) {
                        throw invalid();
                    }
                    char escaped = source.charAt(index++);
                    switch (escaped) {
                        case '"', '\\', '/' -> result.append(escaped);
                        case 'b' -> result.append('\b');
                        case 'f' -> result.append('\f');
                        case 'n' -> result.append('\n');
                        case 'r' -> result.append('\r');
                        case 't' -> result.append('\t');
                        case 'u' -> result.append(readUnicode());
                        default -> throw invalid();
                    }
                } else {
                    if (ch < 0x20) {
                        throw invalid();
                    }
                    result.append(ch);
                }
            }
            throw invalid();
        }

        private char readUnicode() throws IOException {
            if (index + 4 > source.length()) {
                throw invalid();
            }
            try {
                char value = (char) Integer.parseInt(source.substring(index, index + 4), 16);
                index += 4;
                return value;
            } catch (NumberFormatException e) {
                throw invalid();
            }
        }

        private Object readLiteral(String text, Object value) throws IOException {
            if (!source.startsWith(text, index)) {
                throw invalid();
            }
            index += text.length();
            return value;
        }

        private Number readNumber() throws IOException {
            int start = index;
            while (index < source.length()
                    && "-+0123456789.eE".indexOf(source.charAt(index)) >= 0) {
                index++;
            }
            if (start == index) {
                throw invalid();
            }
            try {
                String number = source.substring(start, index);
                return number.contains(".") || number.contains("e") || number.contains("E")
                        ? Double.parseDouble(number) : Long.parseLong(number);
            } catch (NumberFormatException e) {
                throw invalid();
            }
        }

        private boolean take(char ch) {
            if (index < source.length() && source.charAt(index) == ch) {
                index++;
                return true;
            }
            return false;
        }

        private void skipWhitespace() {
            while (index < source.length() && Character.isWhitespace(source.charAt(index))) {
                index++;
            }
        }

        private IOException invalid() {
            return new IOException("Google returned an invalid response.");
        }
    }
}
