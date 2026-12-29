package MainApp.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small shared HTTP/JSON layer for provider calls.
 *
 * <p>Implements the live-search rules: 5 s connect / 10 s request timeouts,
 * at most two retries for HTTP 429 and 5xx with backoff, {@code Retry-After}
 * support, and one shared rate limiter per provider for the whole process.
 * Secrets are never included in errors.</p>
 */
public final class ApiClient {

    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    /** One initial attempt + at most two retries. */
    public static final int MAX_ATTEMPTS = 3;
    private static final long BASE_BACKOFF_MILLIS = 500L;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Map<String, ProviderRateLimiter> LIMITERS =
            new ConcurrentHashMap<>();

    private ApiClient() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /** Shared limiter for a provider key. */
    public static ProviderRateLimiter limiter(String provider) {
        return LIMITERS.computeIfAbsent(normalizeProvider(provider),
                ApiClient::limiterFor);
    }

    private static ProviderRateLimiter limiterFor(String provider) {
        return switch (provider) {
            // Roughly 20 calls per minute, per IP.
            case "itunes" -> new ProviderRateLimiter(Duration.ofSeconds(3).toNanos());
            // About 40 requests per second.
            case "tmdb" -> new ProviderRateLimiter(Duration.ofMillis(25).toNanos());
            // Query service: 60 query-seconds per minute; stay conservative.
            case "wikidata-query" -> new ProviderRateLimiter(Duration.ofSeconds(1).toNanos());
            case "wikidata" -> new ProviderRateLimiter(Duration.ofMillis(150).toNanos());
            case "genius" -> new ProviderRateLimiter(Duration.ofMillis(250).toNanos());
            default -> new ProviderRateLimiter(Duration.ofMillis(100).toNanos());
        };
    }

    private static String normalizeProvider(String provider) {
        return provider == null || provider.isBlank()
                ? "default" : provider.trim().toLowerCase(Locale.ROOT);
    }

    public static JsonNode getJson(String url, Map<String, String> headers)
            throws IOException {
        return getJson("default", url, headers);
    }

    public static JsonNode getJson(String provider, String url,
                                   Map<String, String> headers) throws IOException {
        return parse(get(provider, url, headers));
    }

    /** Performs the request with rate limiting, retries and Retry-After support. */
    public static String get(String provider, String url,
                             Map<String, String> headers) throws IOException {
        limiter(provider).acquire();
        IOException lastFailure = null;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .header("Accept", "application/json")
                        .header("User-Agent", "GuessIt/1.0")
                        .timeout(REQUEST_TIMEOUT)
                        .GET();
                if (headers != null) {
                    for (Map.Entry<String, String> header : headers.entrySet()) {
                        if (header.getKey() != null && header.getValue() != null) {
                            builder.setHeader(header.getKey(), header.getValue());
                        }
                    }
                }
                HttpResponse<String> response = HTTP.send(builder.build(),
                        HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return response.body() == null ? "" : response.body();
                }
                boolean retryable = status == 429 || status >= 500;
                long retryAfter = parseRetryAfter(response);
                ApiException failure = new ApiException(status, retryable,
                        "Provider request failed (HTTP " + status + ").",
                        retryAfter, null);
                if (!retryable) {
                    throw failure;
                }
                lastFailure = failure;
                if (attempt < MAX_ATTEMPTS - 1) {
                    sleep(delayMillis(attempt, retryAfter));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException(0, true, "Provider request was interrupted.", e);
            } catch (ApiException e) {
                if (!e.retryable()) {
                    throw e;
                }
                lastFailure = e;
                if (e.retryAfterMillis() > 0 || attempt < MAX_ATTEMPTS - 1) {
                    if (attempt < MAX_ATTEMPTS - 1) {
                        sleep(delayMillis(attempt, e.retryAfterMillis()));
                    }
                }
            } catch (IOException e) {
                lastFailure = new ApiException(0, true,
                        "Provider request failed: " + safeMessage(e), e);
                if (attempt < MAX_ATTEMPTS - 1) {
                    sleep(delayMillis(attempt, 0L));
                }
            }
        }
        throw lastFailure != null ? lastFailure
                : new ApiException(0, true, "Provider request failed.");
    }

    private static long delayMillis(int attempt, long retryAfterMillis) {
        if (retryAfterMillis > 0L) {
            return retryAfterMillis;
        }
        return BASE_BACKOFF_MILLIS * (1L << Math.min(attempt, 5));
    }

    private static long parseRetryAfter(HttpResponse<?> response) {
        String value = response.headers().firstValue("Retry-After").orElse("");
        if (value.isBlank()) {
            return 0L;
        }
        String trimmed = value.trim();
        try {
            // Retry-After can be delta-seconds.
            long seconds = Long.parseLong(trimmed);
            return Math.max(0L, seconds) * 1000L;
        } catch (NumberFormatException ignored) {
            // Or an HTTP date.
        }
        try {
            ZonedDateTime when = ZonedDateTime.parse(trimmed,
                    DateTimeFormatter.RFC_1123_DATE_TIME);
            long millis = when.toInstant().toEpochMilli() - System.currentTimeMillis();
            return Math.max(0L, millis);
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    public static JsonNode parse(String body) throws IOException {
        if (body == null || body.isBlank()) {
            return MissingNode.getInstance();
        }
        try {
            return MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ApiException(0, true, "Provider returned invalid JSON.", e);
        }
    }

    private static String safeMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message.length() > 240 ? message.substring(0, 240) : message;
    }

    private static void sleep(long millis) {
        if (millis <= 0L) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
