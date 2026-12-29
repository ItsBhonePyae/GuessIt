package MainApp.tmdb;

import MainApp.api.ApiClient;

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
import java.util.Collections;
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

    private static final int MEMORY_CACHE_LIMIT = 256;
    private static final Map<String, String> MEMORY_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MEMORY_CACHE_LIMIT;
                }
            });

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
            movies.add(movieSummary(row));
        }
        return movies;
    }

    /** Full record for one movie: adds genres, runtime and the synopsis. */
    public static TmdbMovie details(int movieId) throws IOException {
        Map<String, Object> row = object("/movie/" + movieId + "?language="
                + encode(TmdbConfig.language()), DETAIL_TTL);
        return movieDetails(row);
    }

    /**
     * Retrieves everything needed to enrich one confirmed movie: details,
     * credits, keywords, recommendations and similar titles. Individual
     * sections are optional and a missing/failed side section never discards
     * the core movie details.
     */
    public static TmdbMovieEnrichment enrichment(int movieId) throws IOException {
        TmdbMovieEnrichment base = metadata(movieId);
        List<TmdbMovie> recommendations = movieList("/movie/" + movieId
                + "/recommendations?language=" + encode(TmdbConfig.language()) + "&page=1");
        List<TmdbMovie> similar = movieList("/movie/" + movieId
                + "/similar?language=" + encode(TmdbConfig.language()) + "&page=1");
        return new TmdbMovieEnrichment(base.movie(), base.productionCountries(),
                base.directors(), base.writers(), base.cast(), base.keywords(),
                recommendations, similar);
    }

    /**
     * Metadata-only variant used for candidate import: details, credits and
     * keywords without recommendations/similar lists.
     */
    public static TmdbMovieEnrichment metadata(int movieId) throws IOException {
        Map<String, Object> detailRow = object("/movie/" + movieId + "?language="
                + encode(TmdbConfig.language()), DETAIL_TTL);
        TmdbMovie movie = movieDetails(detailRow);

        List<String> countries = new ArrayList<>();
        for (Object item : list(detailRow.get("production_countries"))) {
            String name = text(map(item).get("name"));
            if (!name.isBlank() && !countries.contains(name)) {
                countries.add(name);
            }
        }

        List<String> directors = new ArrayList<>();
        List<String> writers = new ArrayList<>();
        List<String> cast = new ArrayList<>();
        try {
            Map<String, Object> credits = object("/movie/" + movieId + "/credits?language="
                    + encode(TmdbConfig.language()), DETAIL_TTL);
            for (Object item : list(credits.get("crew"))) {
                Map<String, Object> row = map(item);
                String name = text(row.get("name"));
                String job = text(row.get("job"));
                if (name.isBlank()) {
                    continue;
                }
                if ("Director".equalsIgnoreCase(job) && !directors.contains(name)) {
                    directors.add(name);
                } else if (("Writer".equalsIgnoreCase(job)
                        || "Screenplay".equalsIgnoreCase(job)
                        || "Story".equalsIgnoreCase(job)) && !writers.contains(name)) {
                    writers.add(name);
                }
            }
            int castLimit = 15;
            for (Object item : list(credits.get("cast"))) {
                String name = text(map(item).get("name"));
                if (!name.isBlank() && !cast.contains(name)) {
                    cast.add(name);
                    if (cast.size() >= castLimit) {
                        break;
                    }
                }
            }
        } catch (IOException ignored) {
            // Core details are still useful.
        }

        List<String> keywords = new ArrayList<>();
        try {
            Map<String, Object> keywordRoot = object("/movie/" + movieId + "/keywords", DETAIL_TTL);
            for (Object item : list(keywordRoot.get("keywords"))) {
                String name = text(map(item).get("name"));
                if (!name.isBlank() && !keywords.contains(name)) {
                    keywords.add(name);
                }
            }
        } catch (IOException ignored) {
            // Keywords are optional metadata.
        }

        return new TmdbMovieEnrichment(movie, countries, directors, writers, cast,
                keywords, List.of(), List.of());
    }

    private static TmdbMovie movieDetails(Map<String, Object> row) {
        List<String> genres = new ArrayList<>();
        for (Object genre : list(row.get("genres"))) {
            String name = text(map(genre).get("name"));
            if (!name.isBlank() && !genres.contains(name)) {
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
                strings(row.get("origin_country")),
                genres,
                integer(row.get("runtime")),
                decimal(row.get("vote_average")));
    }

    private static TmdbMovie movieSummary(Map<String, Object> row) {
        return new TmdbMovie(
                integer(row.get("id")),
                text(row.get("title")),
                text(row.get("original_title")),
                year(text(row.get("release_date"))),
                text(row.get("overview")),
                text(row.get("poster_path")),
                text(row.get("original_language")),
                strings(row.get("origin_country")),
                List.of(),
                0,
                decimal(row.get("vote_average")));
    }

    private static List<TmdbMovie> movieList(String pathAndQuery) throws IOException {
        Map<String, Object> root;
        try {
            root = object(pathAndQuery, DETAIL_TTL);
        } catch (IOException ignored) {
            return List.of();
        }
        List<TmdbMovie> movies = new ArrayList<>();
        for (Object item : list(root.get("results"))) {
            Map<String, Object> row = map(item);
            int id = integer(row.get("id"));
            if (id <= 0) {
                continue;
            }
            String title = text(row.get("title"));
            if (title.isBlank()) {
                title = text(row.get("original_title"));
            }
            if (title.isBlank()) {
                continue;
            }
            movies.add(movieSummary(row));
        }
        return movies;
    }

    /** Poster URL on TMDB's own CDN. */
    public static String imageUrl(String size, String posterPath) {
        String path = posterPath != null && posterPath.startsWith("/")
                ? posterPath.substring(1) : posterPath;
        return IMAGES + size + "/" + path;
    }

    /** TMDB genre id for a genre name, or 0 when TMDB does not know it. */
    public static int genreId(String name) throws IOException {
        if (name == null || name.isBlank()) {
            return 0;
        }
        Map<String, Object> root = object("/genre/movie/list?language="
                + encode(TmdbConfig.language()), DETAIL_TTL);
        for (Object item : list(root.get("genres"))) {
            Map<String, Object> row = map(item);
            if (name.equalsIgnoreCase(text(row.get("name")))) {
                return integer(row.get("id"));
            }
        }
        return 0;
    }

    /**
     * Popular movie titles in one genre. Used as multiple-choice distractors
     * that feel close to the answer instead of random titles.
     */
    public static List<String> discoverTitlesByGenre(String genre, int limit)
            throws IOException {
        int id = genreId(genre);
        if (id <= 0) {
            return List.of();
        }
        Map<String, Object> root = object("/discover/movie?with_genres=" + id
                + "&sort_by=popularity.desc&page=1&include_adult=false&language="
                + encode(TmdbConfig.language()), SEARCH_TTL);
        List<String> titles = new ArrayList<>();
        for (Object item : list(root.get("results"))) {
            String title = text(map(item).get("title"));
            if (!title.isBlank() && !titles.contains(title)) {
                titles.add(title);
            }
            if (titles.size() >= limit) {
                break;
            }
        }
        return titles;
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
    // Live (uncached) question-search calls
    // ------------------------------------------------------------------

    /**
     * Live answer fetch for question building: one call with all append
     * sections, never served from the disk/memory enrichment cache.
     */
    public static java.util.Map<String, Object> liveMovieFull(int movieId)
            throws IOException {
        String path = "/movie/" + movieId + "?language=" + encode(TmdbConfig.language())
                + "&append_to_response=keywords,credits,recommendations,similar";
        return liveObject(path);
    }

    /**
     * Live candidate detail fetch used after pre-ranking: keywords and credits
     * appended in one uncached request.
     */
    public static java.util.Map<String, Object> liveMovieCandidate(int movieId)
            throws IOException {
        String path = "/movie/" + movieId + "?language=" + encode(TmdbConfig.language())
                + "&append_to_response=keywords,credits";
        return liveObject(path);
    }

    /** Live {@code /discover/movie} query for question candidates, uncached. */
    public static List<java.util.Map<String, Object>> liveDiscover(
            Map<String, String> params) throws IOException {
        return liveDiscover(params, 1);
    }

    public static List<java.util.Map<String, Object>> liveDiscover(
            Map<String, String> params, int page) throws IOException {
        StringBuilder query = new StringBuilder("/discover/movie?language=")
                .append(encode(TmdbConfig.language()))
                .append("&include_adult=false&sort_by=popularity.desc&page=")
                .append(Math.max(1, page));
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null
                        && !entry.getValue().isBlank()) {
                    query.append('&').append(encode(entry.getKey()))
                            .append('=').append(encode(entry.getValue()));
                }
            }
        }
        Map<String, Object> root = liveObject(query.toString());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list(root.get("results"))) {
            rows.add(map(item));
        }
        return rows;
    }

    public static java.util.Map<String, Object> liveMapFromNode(
            com.fasterxml.jackson.databind.JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        return ApiClient.mapper().convertValue(node,
                ApiClient.mapper().getTypeFactory().constructMapType(
                        LinkedHashMap.class, String.class, Object.class));
    }

    private static Map<String, Object> liveObject(String pathAndQuery) throws IOException {
        if (!configured()) {
            throw new IOException("No TMDB API key yet. Add TMDB_API_KEY to .env "
                    + "or set the TMDB_API_KEY environment variable.");
        }
        String separator = pathAndQuery.contains("?") ? "&" : "?";
        String url = API + pathAndQuery;
        Map<String, String> headers = new LinkedHashMap<>();
        String key = TmdbConfig.apiKey();
        if (looksLikeToken(key)) {
            headers.put("Authorization", "Bearer " + key);
        } else {
            url = url + separator + "api_key=" + encode(key);
        }
        com.fasterxml.jackson.databind.JsonNode node =
                ApiClient.getJson("tmdb", url, headers);
        if (!node.isObject()) {
            throw new IOException("TMDB returned an unexpected response.");
        }
        return liveMapFromNode(node);
    }

    // ------------------------------------------------------------------
    // HTTP + caching (enrichment/search UI only; never used for live questions)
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

    /** Reads a JSON string array such as {@code origin_country}. */
    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> values)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : values) {
            String text = text(item);
            if (!text.isBlank()) {
                out.add(text);
            }
        }
        return out;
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
