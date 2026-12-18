package MainApp.util;

import MainApp.tmdb.MiniJson;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Looks up a song's primary genre from the public iTunes Search catalog.
 * Genius does not expose a genre field, so this enriches a picked Genius song.
 * No API key is required.
 */
public final class SongGenreLookup {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(6);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private SongGenreLookup() {
    }

    /** Returns a genre such as "Pop", "Rock" or "Alternative", or "" when unknown. */
    public static String lookup(String title, String artist) throws IOException {
        if (title == null || title.isBlank()) {
            return "";
        }
        String term = ((artist == null ? "" : artist.trim()) + " " + title.trim()).trim();
        String url = "https://itunes.apple.com/search?term=" + encode(term)
                + "&entity=song&limit=10";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Accept", "application/json")
                .header("User-Agent", "GuessIt/1.0")
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return "";
            }
            Map<String, Object> root = MiniJson.object(response.body());
            List<Object> results = asList(root.get("results"));
            String wantedTitle = normalize(title);
            String wantedArtist = normalize(artist);

            String fallback = "";
            String best = "";
            int bestScore = -1;
            for (Object raw : results) {
                Map<String, Object> row = asMap(raw);
                String genre = text(row.get("primaryGenreName"));
                if (genre.isBlank()) {
                    continue;
                }
                String trackName = normalize(text(row.get("trackName")));
                String artistName = normalize(text(row.get("artistName")));
                if (fallback.isBlank()) {
                    fallback = genre;
                }
                int score = 0;
                if (!wantedTitle.isEmpty() && trackName.equals(wantedTitle)) {
                    score += 4;
                } else if (!wantedTitle.isEmpty() && trackName.contains(wantedTitle)) {
                    score += 2;
                }
                if (!wantedArtist.isEmpty() && artistName.contains(wantedArtist)) {
                    score += 2;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = genre;
                }
            }
            return bestScore > 0 ? best : fallback;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Genre lookup was interrupted.", e);
        }
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\[[^]]*]", " ")
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> raw) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) raw;
            return map;
        }
        return Map.of();
    }

    private static List<Object> asList(Object value) {
        if (value instanceof List<?> raw) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) raw;
            return list;
        }
        return List.of();
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }
}
