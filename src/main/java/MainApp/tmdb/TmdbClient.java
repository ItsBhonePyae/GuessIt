package MainApp.tmdb;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Talks to the TMDB HTTP API and keeps every answer on disk so repeated
 * searches and detail lookups are instant and offline-friendly.
 */
public final class TmdbClient {

    private static final String API = "https://api.themoviedb.org/3";
    private static final String IMAGES = "https://image.tmdb.org/t/p/";
    private static final String PROXY = "https://wsrv.nl/";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(12);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration SEARCH_TTL = Duration.ofHours(24);
    private static final Duration DETAIL_TTL = Duration.ofDays(7);

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final Map<String, String> MEMORY_CACHE = new LinkedHashMap<>();

    /** Set when image.tmdb.org cannot be reached, so posters skip straight to the proxy. */
    private static volatile boolean imageHostBlocked;
    private static volatile boolean directImagesVerified;
    private static final Object IMAGE_HOST_LOCK = new Object();
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(6);
    private static final HttpClient PROBE_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private TmdbClient() {
    }

    public static boolean configured() {
        return TmdbConfig.configured();
    }

    /** Poster paths are requested with this size; keep the UI in sync with it. */
    public static String posterSize() {
        return TmdbConfig.posterSize();
    }

    /** Searches movies by title, newest result first. */
    public static List<TmdbMovie> search(String query) throws IOException {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        StringBuilder url = new StringBuilder("/search/movie?query=")
                .append(encode(query.trim()))
                .append("&page=1&include_adult=false&language=")
                .append(encode(TmdbConfig.language()));
        String region = TmdbConfig.region();
        if (!region.isBlank()) {
            url.append("&region=").append(encode(region));
        }
        Map<String, Object> root = object(url.toString(), SEARCH_TTL);
        List<TmdbMovie> movies = new ArrayList<>();
        for (Object item : list(root.get("results"))) {
            Map<String, Object> row = map(item);
            int id = integer(row.get("id"));
            if (id <= 0) {
                continue;
            }
            movies.add(new TmdbMovie(
                    id,
                    text(row.get("title")),
                    text(row.get("original_title")),
                    year(text(row.get("release_date"))),
                    text(row.get("overview")),
                    text(row.get("poster_path")),
                    text(row.get("original_language")),
                    List.of(),
                    0,
                    decimal(row.get("vote_average"))));
        }
        return movies;
    }

    /** Full record for one movie: adds genres, runtime and the synopsis. */
    public static TmdbMovie details(int movieId) throws IOException {
        Map<String, Object> row = object("/movie/" + movieId + "?language="
                + encode(TmdbConfig.language()), DETAIL_TTL);
        List<String> genres = new ArrayList<>();
        for (Object genre : list(row.get("genres"))) {
            String name = text(map(genre).get("name"));
            if (!name.isBlank()) {
                genres.add(name);
            }
        }
        return new TmdbMovie(
                integer(row.get("id")),
                text(row.get("title")),
                text(row.get("original_title")),
                year(text(row.get("release_date"))),
                text(row.get("overview")),
                text(row.get("poster_path")),
                text(row.get("original_language")),
                genres,
                integer(row.get("runtime")),
                decimal(row.get("vote_average")));
    }

    /** Searches people (celebrities) by name, same pattern as {@link #search(String)}. */
    public static List<TmdbCelebrity> searchCelebrities(String query) throws IOException {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String url = "/search/person?query=" + encode(query.trim())
                + "&page=1&include_adult=false&language=" + encode(TmdbConfig.language());
        Map<String, Object> root = object(url, SEARCH_TTL);

        List<TmdbCelebrity> people = new ArrayList<>();
        for (Object item : list(root.get("results"))) {
            Map<String, Object> row = map(item);
            int id = integer(row.get("id"));
            if (id <= 0) {
                continue;
            }
            // known_for is a list of movie/TV objects; keep their titles.
            List<String> knownFor = new ArrayList<>();
            for (Object known : list(row.get("known_for"))) {
                Map<String, Object> entry = map(known);
                String title = text(entry.get("title"));
                if (title.isBlank()) {
                    title = text(entry.get("name"));
                }
                if (!title.isBlank()) {
                    knownFor.add(title);
                }
            }
            people.add(new TmdbCelebrity(
                    id,
                    text(row.get("name")),
                    text(row.get("original_name")),
                    text(row.get("known_for_department")),
                    text(row.get("profile_path")),
                    String.join(", ", knownFor),
                    "",   // people have no original language
                    "",   // birthday / birth place / biography come from the details call
                    "",
                    ""));
        }
        return people;
    }

    /** Full record for one person: adds birthday, place of birth and biography. */
    public static TmdbCelebrity celebrityDetails(int personId) throws IOException {
        Map<String, Object> row = object("/person/" + personId + "?language="
                + encode(TmdbConfig.language()), DETAIL_TTL);

        String alias = "";
        for (Object value : list(row.get("also_known_as"))) {
            alias = text(value);
            if (!alias.isBlank()) {
                break;
            }
        }
        return new TmdbCelebrity(
                integer(row.get("id")),
                text(row.get("name")),
                alias.isBlank() ? text(row.get("name")) : alias,
                text(row.get("known_for_department")),
                text(row.get("profile_path")),
                "",   // known_for is only in the search response
                "",
                text(row.get("birthday")),
                text(row.get("place_of_birth")),
                text(row.get("biography")));
    }

    /** Poster URL on TMDB's own CDN. */
    public static String imageUrl(String size, String posterPath) {
        String path = posterPath != null && posterPath.startsWith("/")
                ? posterPath.substring(1) : posterPath;
        return IMAGES + size + "/" + path;
    }

    /**
     * The same poster through the public wsrv.nl image proxy. Some networks
     * (offices, mobile carriers) reset every connection to image.tmdb.org;
     * the proxy fetches the image server side and hands back a plain JPEG.
     */
    public static String proxyImageUrl(String size, String posterPath) {
        return PROXY + "?url=" + encode(imageUrl(size, posterPath)) + "&output=jpg";
    }

    /** Raw poster bytes in the configured size. */
    public static byte[] poster(String posterPath) throws IOException {
        return imageBytes(posterSize(), posterPath);
    }

    /**
     * Any TMDB image (poster size such as {@code w92}, {@code w500}) as bytes.
     * The direct CDN is probed once with a short timeout; when it refuses
     * connections (some networks reset image.tmdb.org), every image is fetched
     * through the proxy instead, so no thread ever waits on a dead host.
     */
    public static byte[] imageBytes(String size, String posterPath) throws IOException {
        if (posterPath == null || posterPath.isBlank()) {
            throw new IOException("This movie has no poster on TMDB.");
        }
        if (imageHostUsable(posterPath)) {
            try {
                return download(imageUrl(size, posterPath));
            } catch (IOException directFailure) {
                imageHostBlocked = true;
                try {
                    return download(proxyImageUrl(size, posterPath));
                } catch (IOException proxyFailure) {
                    throw new IOException("Poster download failed: "
                            + directFailure.getMessage(), proxyFailure);
                }
            }
        }
        return download(proxyImageUrl(size, posterPath));
    }

    /** True once image.tmdb.org refused a connection from this machine. */
    public static boolean imageHostBlocked() {
        return imageHostBlocked;
    }

    /**
     * One answer per JVM for "can this machine reach image.tmdb.org?". A few
     * kilobytes are fetched as a probe, guarded so threads queue on it only
     * while it is unresolved.
     */
    private static boolean imageHostUsable(String posterPath) {
        if (directImagesVerified) {
            return true;
        }
        if (imageHostBlocked) {
            return false;
        }
        synchronized (IMAGE_HOST_LOCK) {
            if (directImagesVerified) {
                return true;
            }
            if (imageHostBlocked) {
                return false;
            }
            try {
                probe(imageUrl("w92", posterPath));
                directImagesVerified = true;
                return true;
            } catch (IOException e) {
                imageHostBlocked = true;
                return false;
            }
        }
    }

    /** Short-timeout request used only to see whether the image CDN answers. */
    private static void probe(String url) throws IOException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", "GuessIt/1.0")
                .timeout(PROBE_TIMEOUT)
                .GET()
                .build();
        try {
            HttpResponse<byte[]> response = PROBE_HTTP.send(request,
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length == 0) {
                throw new IOException("Image host answered HTTP " + response.statusCode() + ".");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Image host probe was interrupted.", e);
        }
    }

    private static byte[] download(String url) throws IOException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", "GuessIt/1.0")
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        try {
            HttpResponse<byte[]> response = HTTP.send(request,
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length == 0) {
                throw new IOException("Poster download failed (HTTP " + response.statusCode() + ").");
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Poster download was interrupted.", e);
        }
    }

    // ------------------------------------------------------------------
    // HTTP + caching
    // ------------------------------------------------------------------

    private static Map<String, Object> object(String pathAndQuery, Duration ttl)
            throws IOException {
        String body = cached(pathAndQuery, ttl);
        Object parsed = MiniJson.parse(body);
        if (parsed instanceof Map<?, ?> raw) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) raw;
            return map;
        }
        return Map.of();
    }

    private static String cached(String pathAndQuery, Duration ttl) throws IOException {
        String key = cacheKey(pathAndQuery);
        String memory = MEMORY_CACHE.get(key);
        if (memory != null) {
            return memory;
        }
        Path file = cacheDir().resolve(key + ".json");
        if (Files.isReadable(file)) {
            Instant modified = Files.getLastModifiedTime(file).toInstant();
            if (Duration.between(modified, Instant.now()).compareTo(ttl) < 0) {
                String body = Files.readString(file, StandardCharsets.UTF_8);
                MEMORY_CACHE.put(key, body);
                return body;
            }
        }
        String body = fetch(pathAndQuery);
        try {
            Files.createDirectories(cacheDir());
            Files.writeString(file, body, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // A failing cache must not break the request.
        }
        MEMORY_CACHE.put(key, body);
        return body;
    }

    private static String fetch(String pathAndQuery) throws IOException {
        if (!configured()) {
            throw new IOException("No TMDB API key yet. Add TMDB_API_KEY to .env "
                    + "or set the TMDB_API_KEY environment variable.");
        }
        String separator = pathAndQuery.contains("?") ? "&" : "?";
        String url = API + pathAndQuery;
        HttpRequest.Builder builder = HttpRequest.newBuilder().timeout(REQUEST_TIMEOUT);
        String key = TmdbConfig.apiKey();
        if (looksLikeToken(key)) {
            builder.header("Authorization", "Bearer " + key);
        } else {
            url = url + separator + "api_key=" + encode(key);
        }
        builder.uri(URI.create(url)).GET();

        try {
            HttpResponse<String> response = sendString(builder.build());
            int status = response.statusCode();
            if (status == 401 || status == 403) {
                throw new IOException("TMDB rejected the API key. Check TMDB_API_KEY in .env "
                        + "(or the environment).");
            }
            if (status == 429) {
                sleep(600);
                HttpResponse<String> retry = sendString(builder.build());
                if (retry.statusCode() == 200) {
                    return retry.body();
                }
                throw new IOException("TMDB rate limit reached. Try again in a moment.");
            }
            if (status != 200) {
                throw new IOException("TMDB request failed (HTTP " + status + ").");
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("The TMDB request was interrupted.", e);
        }
    }

    private static HttpResponse<String> sendString(HttpRequest request)
            throws IOException, InterruptedException {
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static boolean looksLikeToken(String key) {
        return key.startsWith("eyJ") || key.length() > 60;
    }

    private static String cacheKey(String pathAndQuery) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest((pathAndQuery + "|" + TmdbConfig.language())
                    .getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(pathAndQuery.hashCode());
        }
    }

    public static Path cacheDir() {
        return Path.of(System.getProperty("user.home"), ".guessit", "tmdb-cache");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------
    // Small JSON helpers
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value) {
        return value instanceof List ? (List<Object>) value : List.of();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static int integer(Object value) {
        return value instanceof Number number ? (int) Math.round(number.doubleValue()) : 0;
    }

    private static double decimal(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0;
    }

    private static int year(String releaseDate) {
        if (releaseDate == null || releaseDate.length() < 4) {
            return 0;
        }
        try {
            return Integer.parseInt(releaseDate.substring(0, 4));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
