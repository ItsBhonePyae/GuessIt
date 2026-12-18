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
import java.util.concurrent.TimeUnit;

/** Google OpenID Connect authorization-code flow for the installed desktop app. */
public final class GoogleAuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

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
        String verifier = randomUrlToken(64);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256")
                        .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        CompletableFuture<String> authorizationCode = new CompletableFuture<>();
        HttpServer callbackServer = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 1);
        callbackServer.createContext("/oauth2callback", exchange ->
                handleCallback(exchange, state, authorizationCode));
        callbackServer.start();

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
            return AuthDao.googleAccount(email, name);
        } finally {
            callbackServer.stop(0);
        }
    }

    private static void handleCallback(HttpExchange exchange, String expectedState,
                                      CompletableFuture<String> result) throws IOException {
        String response;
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
            response = "Google sign-in complete. You can close this browser window.";
        } catch (Exception e) {
            status = 400;
            result.completeExceptionally(new IOException(
                    "Google sign-in could not be completed."));
            response = "Google sign-in could not be completed. Return to GuessIt and try again.";
        }
        byte[] body = ("<!doctype html><meta charset=\"utf-8\"><title>GuessIt</title>"
                + "<p>" + response + "</p>").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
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
