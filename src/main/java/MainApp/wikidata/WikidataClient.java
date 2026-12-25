package MainApp.wikidata;

import MainApp.tmdb.MiniJson;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Public Wikidata API lookup for celebrity names and photos. The search API
 * finds matching items, then one batched entity request reads each item's
 * image (P18) and English description. No API key is needed.
 */
public final class WikidataClient {

    private static final String API = "https://www.wikidata.org/w/api.php";
    private static final String USER_AGENT = "GuessIt/1.0 (JavaFX guessing game)";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(18);
    private static final int MAX_RESULTS = 12;
    private static final int CACHE_LIMIT = 32;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final Map<String, List<WikidataCelebrity>> CACHE =
            Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<WikidataCelebrity>> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });

    private WikidataClient() {
    }

    /** Searches Wikidata items for a celebrity name, with posters when P18 exists. */
    public static List<WikidataCelebrity> search(String query) throws IOException {
        if (query == null || query.trim().isEmpty()) {
            return List.of();
        }
        String term = query.trim();
        String cacheKey = term.toLowerCase(Locale.ROOT);
        List<WikidataCelebrity> cached = CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        String searchUrl = API + "?action=wbsearchentities&search=" + encode(term)
                + "&language=en&uselang=en&type=item&limit=" + MAX_RESULTS + "&format=json";
        Map<String, Object> searchRoot = MiniJson.object(fetch(searchUrl));
        List<Object> hits = asList(searchRoot.get("search"));
        if (hits.isEmpty()) {
            CACHE.put(cacheKey, List.of());
            return List.of();
        }

        List<String> ids = new ArrayList<>();
        for (Object raw : hits) {
            String id = text(asMap(raw).get("id"));
            if (!id.isBlank() && !ids.contains(id)) {
                ids.add(id);
            }
        }
        Map<String, Object> entities = Map.of();
        if (!ids.isEmpty()) {
            try {
                String entityUrl = API + "?action=wbgetentities&ids="
                        + encode(String.join("|", ids))
                        + "&props=claims%7Cdescriptions&languages=en&format=json";
                Map<String, Object> entityRoot = MiniJson.object(fetch(entityUrl));
                entities = asMap(entityRoot.get("entities"));
            } catch (IOException ignored) {
                // Names from the search response are still useful if details fail.
                entities = Map.of();
            }
        }

        List<WikidataCelebrity> results = new ArrayList<>();
        for (Object raw : hits) {
            Map<String, Object> hit = asMap(raw);
            String id = text(hit.get("id"));
            if (id.isBlank()) {
                continue;
            }
            Map<String, Object> entity = asMap(entities.get(id));
            if (!isHumanOrUnknown(entity)) {
                continue;
            }
            String name = text(hit.get("label"));
            if (name.isBlank()) {
                name = label(entity);
            }
            if (name.isBlank()) {
                continue;
            }
            String description = text(hit.get("description"));
            if (description.isBlank()) {
                description = description(entity);
            }
            results.add(new WikidataCelebrity(id, name, description, posterFile(entity)));
        }
        List<WikidataCelebrity> frozen = List.copyOf(results);
        CACHE.put(cacheKey, frozen);
        return frozen;
    }

    /**
     * Keeps people (P31 = Q5) and items whose type is unknown; drops groups,
     * songs, films and other non-person matches when their type is known.
     */
    private static boolean isHumanOrUnknown(Map<String, Object> entity) {
        if (entity.isEmpty()) {
            return true;
        }
        Map<String, Object> claims = asMap(entity.get("claims"));
        List<Object> types = asList(claims.get("P31"));
        if (types.isEmpty()) {
            return true;
        }
        for (Object raw : types) {
            Map<String, Object> snak = asMap(asMap(raw).get("mainsnak"));
            Map<String, Object> value = asMap(snak.get("datavalue"));
            Map<String, Object> entityValue = asMap(value.get("value"));
            if ("Q5".equals(text(entityValue.get("id")))) {
                return true;
            }
        }
        return false;
    }

    /** First non-deprecated P18 image file name on a Wikidata entity, or "". */
    private static String posterFile(Map<String, Object> entity) {
        Map<String, Object> claims = asMap(entity.get("claims"));
        for (Object rawClaim : asList(claims.get("P18"))) {
            Map<String, Object> claim = asMap(rawClaim);
            if ("deprecated".equalsIgnoreCase(text(claim.get("rank")))) {
                continue;
            }
            Map<String, Object> snak = asMap(claim.get("mainsnak"));
            Map<String, Object> value = asMap(snak.get("datavalue"));
            String file = text(value.get("value"));
            if (!file.isBlank()) {
                return file;
            }
        }
        return "";
    }

    private static String label(Map<String, Object> entity) {
        Map<String, Object> labels = asMap(entity.get("labels"));
        return text(asMap(labels.get("en")).get("value"));
    }

    private static String description(Map<String, Object> entity) {
        Map<String, Object> descriptions = asMap(entity.get("descriptions"));
        return text(asMap(descriptions.get("en")).get("value"));
    }

    private static String fetch(String url) throws IOException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        try {
            HttpResponse<String> response = HTTP.send(request,
                    HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 429) {
                throw new IOException("Wikidata rate limit reached. Try again in a moment.");
            }
            if (status != 200) {
                throw new IOException("Wikidata request failed (HTTP " + status + ").");
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Wikidata search was interrupted.", e);
        }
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
