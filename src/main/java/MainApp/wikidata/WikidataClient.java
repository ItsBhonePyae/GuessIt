package MainApp.wikidata;

import MainApp.api.ApiClient;
import MainApp.service.QuestionConfig;
import MainApp.tmdb.MiniJson;
import MainApp.util.Normalization;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * Public Wikidata API and Query Service client. Search/person details feed
 * admin import, and the live methods feed question building. No provider
 * response cache is kept: every live question build queries again.
 */
public final class WikidataClient {

    private static final String API = "https://www.wikidata.org/w/api.php";
    private static final String SPARQL = "https://query.wikidata.org/sparql";
    private static final int MAX_RESULTS = 12;
    /** Query Service allows 5 parallel queries per IP. */
    private static final Semaphore QUERY_PARALLEL = new Semaphore(5, true);

    private WikidataClient() {
    }

    public record ArtistPeer(String qid, String appleArtistId, int sitelinks) {
    }

    private static String userAgent() {
        return "GuessIt/1.0 (contact: " + QuestionConfig.wikidataContactEmail() + ")";
    }

    private static Map<String, String> wikidataHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", userAgent());
        headers.put("Accept", "application/json");
        return headers;
    }

    /**
     * Reads structured properties for one confirmed Wikidata person: occupation
     * (P106), citizenship (P27), gender (P21), birth date/place (P569/P19),
     * notable works (P800), awards (P166), education (P69) and image (P18).
     */
    public static WikidataPerson personDetails(String qid) throws IOException {
        return personDetails(qid, true);
    }

    /** Live variant used by question building: always uncached. */
    public static WikidataPerson personDetailsLive(String qid) throws IOException {
        return personDetails(qid, false);
    }

    private static WikidataPerson personDetails(String qid, boolean allowLabelBatch)
            throws IOException {
        String id = normalizeQid(qid);
        String url = API + "?action=wbgetentities&ids=" + encode(id)
                + "&props=claims%7Clabels%7Cdescriptions%7Csitelinks"
                + "&languages=en%7Cmul&format=json";
        Map<String, Object> root = MiniJson.object(fetchWikidata(url));
        Map<String, Object> entity = asMap(asMap(root.get("entities")).get(id));
        if (entity.isEmpty()) {
            throw new IOException("Wikidata entity was not found: " + id);
        }
        Map<String, Object> claims = asMap(entity.get("claims"));

        List<String> occupations = claimEntityIds(claims, "106");
        List<String> citizenship = claimEntityIds(claims, "27");
        List<String> birthPlaces = claimEntityIds(claims, "19");
        List<String> notableWorks = claimEntityIds(claims, "800");
        List<String> awards = claimEntityIds(claims, "166");
        List<String> educatedAt = claimEntityIds(claims, "69");
        String genderId = firstEntityId(claims, "21");

        Set<String> referenced = new LinkedHashSet<>();
        referenced.addAll(occupations);
        referenced.addAll(citizenship);
        referenced.addAll(birthPlaces);
        referenced.addAll(notableWorks);
        referenced.addAll(awards);
        referenced.addAll(educatedAt);
        Map<String, String> labels = labelsFor(referenced, allowLabelBatch);

        int sitelinks = asMap(entity.get("sitelinks")).size();
        return new WikidataPerson(
                id,
                label(entity),
                description(entity),
                resolve(occupations, labels),
                resolve(citizenship, labels),
                genderId,
                firstTime(claims, "569"),
                resolve(birthPlaces, labels),
                resolve(notableWorks, labels),
                resolve(awards, labels),
                resolve(educatedAt, labels),
                sitelinks,
                posterFile(entity),
                occupations,
                citizenship);
    }

    /**
     * Live SPARQL query for artists sharing a genre with the answer artist
     * (P2850 Apple artist id, P136 genre, sitelinks &gt; 20, LIMIT 30).
     */
    public static List<ArtistPeer> songPeers(String appleArtistId) throws IOException {
        String apple = appleArtistId == null ? "" : appleArtistId.trim()
                .replace("\"", "");
        if (apple.isEmpty()) {
            return List.of();
        }
        String query = """
                SELECT DISTINCT ?peer ?appleId ?links WHERE {
                  ?artist wdt:P2850 "%s"; wdt:P136 ?genre.
                  ?peer wdt:P136 ?genre; wdt:P2850 ?appleId; wikibase:sitelinks ?links.
                  FILTER(?peer != ?artist && ?links > 20)
                }
                ORDER BY DESC(?links) LIMIT 30
                """.formatted(apple);
        List<Map<String, String>> rows = sparql(query);
        List<ArtistPeer> peers = new ArrayList<>();
        for (Map<String, String> row : rows) {
            String qid = qidFromUri(row.get("peer"));
            String appleId = row.getOrDefault("appleId", "").trim();
            int links = parseInt(row.get("links"));
            if (!qid.isEmpty() && !appleId.isEmpty() && !appleId.equals(apple)) {
                peers.add(new ArtistPeer(qid, appleId, links));
            }
        }
        return peers;
    }

    /**
     * Live SPARQL query for humans (P31 = Q5) sharing the answer's occupation
     * and citizenship, born within +/- {@code yearWindow} years, ordered by
     * sitelink count, LIMIT 60.
     */
    public static List<CelebrityPeer> celebrityPeers(List<String> occupationIds,
                                                      List<String> citizenshipIds,
                                                      String genderId,
                                                      int birthYear,
                                                      int yearWindow,
                                                      boolean relaxCitizenship,
                                                      String excludeQid)
            throws IOException {
        if (occupationIds == null || occupationIds.isEmpty()) {
            return List.of();
        }
        String answerQid = excludeQid == null ? "" : excludeQid.trim().toUpperCase(Locale.ROOT);
        StringBuilder values = new StringBuilder();
        for (String occ : occupationIds) {
            String qid = normalizeQidQuiet(occ);
            if (!qid.isEmpty()) {
                if (values.length() > 0) {
                    values.append(' ');
                }
                values.append("wd:").append(qid);
            }
        }
        if (values.length() == 0) {
            return List.of();
        }
        StringBuilder citizenshipFilter = new StringBuilder();
        if (!relaxCitizenship && citizenshipIds != null && !citizenshipIds.isEmpty()) {
            StringBuilder citValues = new StringBuilder();
            for (String cit : citizenshipIds) {
                String qid = normalizeQidQuiet(cit);
                if (!qid.isEmpty()) {
                    if (citValues.length() > 0) {
                        citValues.append(' ');
                    }
                    citValues.append("wd:").append(qid);
                }
            }
            if (citValues.length() > 0) {
                citizenshipFilter.append("  VALUES ?cit { ").append(citValues)
                        .append(" } ?person wdt:P27 ?cit .\n");
            }
        }
        String genderFilter = "";
        String genderQid = normalizeQidQuiet(genderId);
        if (!genderQid.isEmpty()) {
            genderFilter = "  ?person wdt:P21 wd:" + genderQid + " .\n";
        }
        String excludeFilter = answerQid.matches("Q\\d+")
                ? "  FILTER(?person != wd:" + answerQid + ")\n" : "";
        int fromYear = birthYear - yearWindow;
        int toYear = birthYear + yearWindow;
        // "mul" is Wikidata's language-neutral label (many people only have
        // that); without it the label service falls back to the raw QID.
        String query = """
                SELECT ?person ?personLabel ?birth ?links ?gender
                       (GROUP_CONCAT(DISTINCT STR(?occ); separator=",") AS ?occList)
                       (GROUP_CONCAT(DISTINCT STR(?cit); separator=",") AS ?citList)
                WHERE {
                  VALUES ?answerOcc { %s }
                  ?person wdt:P31 wd:Q5; wdt:P106 ?answerOcc; wdt:P106 ?occ; wdt:P569 ?birth .
                  OPTIONAL { ?person wdt:P27 ?cit . }
                  OPTIONAL { ?person wdt:P21 ?gender . }
                  ?person wikibase:sitelinks ?links .
                  FILTER(?links >= 20)
                %s%s%s  FILTER(YEAR(?birth) >= %d && YEAR(?birth) <= %d)
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "en,mul". }
                }
                GROUP BY ?person ?personLabel ?birth ?links ?gender
                ORDER BY DESC(?links) LIMIT 60
                """.formatted(values, citizenshipFilter, genderFilter, excludeFilter,
                fromYear, toYear);
        List<Map<String, String>> rows = sparql(query);
        List<CelebrityPeer> peers = new ArrayList<>();
        for (Map<String, String> row : rows) {
            String qid = qidFromUri(row.get("person"));
            if (qid.isEmpty() || qid.equals(answerQid)) {
                continue;
            }
            peers.add(new CelebrityPeer(
                    qid,
                    row.getOrDefault("personLabel", "").trim(),
                    parseYear(row.get("birth")),
                    parseInt(row.get("links")),
                    qidFromUri(row.get("gender")),
                    splitQids(row.get("occList")),
                    splitQids(row.get("citList"))));
        }
        return peers;
    }

    public record CelebrityPeer(String qid, String label, int birthYear, int sitelinks,
                                String genderId, List<String> occupationIds,
                                List<String> citizenshipIds) {
    }

    private static List<Map<String, String>> sparql(String query) throws IOException {
        boolean acquired = false;
        try {
            QUERY_PARALLEL.acquire();
            acquired = true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Wikidata query was interrupted.", e);
        }
        try {
            String url = SPARQL + "?query=" + encode(query) + "&format=json";
            Map<String, String> headers = wikidataHeaders();
            headers.put("Accept", "application/sparql-results+json");
            JsonNode root = ApiClient.getJson("wikidata-query", url, headers);
            JsonNode bindings = root.path("results").path("bindings");
            List<Map<String, String>> rows = new ArrayList<>();
            if (!bindings.isArray()) {
                return rows;
            }
            for (JsonNode binding : bindings) {
                Map<String, String> row = new LinkedHashMap<>();
                binding.fields().forEachRemaining(entry ->
                        row.put(entry.getKey(), entry.getValue().path("value").asText("")));
                rows.add(row);
            }
            return rows;
        } finally {
            if (acquired) {
                QUERY_PARALLEL.release();
            }
        }
    }

    private static String fetchWikidata(String url) throws IOException {
        return ApiClient.get("wikidata", url, wikidataHeaders());
    }

    private static String normalizeQid(String qid) {
        String id = qid == null ? "" : qid.trim().toUpperCase(Locale.ROOT);
        if (!id.matches("Q\\d+")) {
            throw new IllegalArgumentException("Invalid Wikidata item id: " + qid);
        }
        return id;
    }

    private static String normalizeQidQuiet(String qid) {
        String id = qid == null ? "" : qid.trim().toUpperCase(Locale.ROOT);
        return id.matches("Q\\d+") ? id : "";
    }

    private static List<String> claimEntityIds(Map<String, Object> claims, String property) {
        List<String> ids = new ArrayList<>();
        for (Object rawClaim : asList(claims.get("P" + property))) {
            String id = statementEntityId(rawClaim);
            if (!id.isEmpty() && !ids.contains(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String firstEntityId(Map<String, Object> claims, String property) {
        for (Object rawClaim : asList(claims.get("P" + property))) {
            String id = statementEntityId(rawClaim);
            if (!id.isEmpty()) {
                return id;
            }
        }
        return "";
    }

    private static String statementEntityId(Object rawClaim) {
        Map<String, Object> claim = asMap(rawClaim);
        if ("deprecated".equalsIgnoreCase(text(claim.get("rank")))) {
            return "";
        }
        Map<String, Object> snak = asMap(claim.get("mainsnak"));
        Map<String, Object> value = asMap(snak.get("datavalue"));
        Map<String, Object> object = asMap(value.get("value"));
        return text(object.get("id"));
    }

    /** First non-deprecated time statement (for example P569 birth date). */
    private static String firstTime(Map<String, Object> claims, String property) {
        for (Object rawClaim : asList(claims.get("P" + property))) {
            Map<String, Object> claim = asMap(rawClaim);
            if ("deprecated".equalsIgnoreCase(text(claim.get("rank")))) {
                continue;
            }
            Map<String, Object> snak = asMap(claim.get("mainsnak"));
            Map<String, Object> value = asMap(snak.get("datavalue"));
            Map<String, Object> object = asMap(value.get("value"));
            String time = text(object.get("time"));
            if (!time.isBlank()) {
                return cleanWikidataTime(time);
            }
        }
        return null;
    }

    private static String cleanWikidataTime(String value) {
        String text = value.startsWith("+") ? value.substring(1) : value;
        int t = text.indexOf('T');
        if (t > 0) {
            text = text.substring(0, t);
        }
        return text;
    }

    private static List<String> resolve(List<String> ids, Map<String, String> labels) {
        List<String> out = new ArrayList<>();
        for (String id : ids) {
            String label = labels.get(id);
            if (label != null && !label.isBlank() && !out.contains(label)) {
                out.add(label);
            }
        }
        return out;
    }

    private static Map<String, String> labelsFor(Set<String> ids, boolean allowBatch)
            throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        List<String> chunk = new ArrayList<>(ids);
        for (int start = 0; start < chunk.size(); start += 40) {
            List<String> slice = chunk.subList(start, Math.min(chunk.size(), start + 40));
            String url = API + "?action=wbgetentities&ids=" + encode(String.join("|", slice))
                    + "&props=labels&languages=en%7Cmul&format=json";
            try {
                Map<String, Object> root = MiniJson.object(fetchWikidata(url));
                Map<String, Object> entities = asMap(root.get("entities"));
                for (String id : slice) {
                    String label = label(asMap(entities.get(id)));
                    if (!label.isBlank()) {
                        out.put(id, label);
                    }
                }
            } catch (IOException e) {
                if (!allowBatch) {
                    throw e;
                }
                // Enrichment labels are optional; keep whatever was fetched.
            }
        }
        return out;
    }

    /** Searches Wikidata items for a celebrity name, with posters when P18 exists. */
    public static List<WikidataCelebrity> search(String query) throws IOException {
        if (query == null || query.trim().isEmpty()) {
            return List.of();
        }
        String term = query.trim();
        String searchUrl = API + "?action=wbsearchentities&search=" + encode(term)
                + "&language=en&uselang=en&type=item&limit=" + MAX_RESULTS + "&format=json";
        Map<String, Object> searchRoot = MiniJson.object(fetchWikidata(searchUrl));
        List<Object> hits = asList(searchRoot.get("search"));
        if (hits.isEmpty()) {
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
                        + "&props=claims%7Clabels%7Cdescriptions"
                        + "&languages=en%7Cmul&format=json";
                Map<String, Object> entityRoot = MiniJson.object(fetchWikidata(entityUrl));
                entities = asMap(entityRoot.get("entities"));
            } catch (IOException ignored) {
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
            if (name.isBlank() || Normalization.isWikidataId(name)) {
                continue;
            }
            String description = text(hit.get("description"));
            if (description.isBlank()) {
                description = description(entity);
            }
            results.add(new WikidataCelebrity(id, name, description, posterFile(entity)));
        }
        return List.copyOf(results);
    }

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

    /** English label, falling back to the language-neutral {@code mul} label. */
    private static String label(Map<String, Object> entity) {
        Map<String, Object> labels = asMap(entity.get("labels"));
        for (String key : new String[]{"en", "mul", "en-gb", "en-us", "en-ca"}) {
            String value = text(asMap(labels.get(key)).get("value"));
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static String description(Map<String, Object> entity) {
        Map<String, Object> descriptions = asMap(entity.get("descriptions"));
        return text(asMap(descriptions.get("en")).get("value"));
    }

    private static String qidFromUri(String uri) {
        if (uri == null) {
            return "";
        }
        String value = uri.trim();
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('#'));
        String tail = slash >= 0 ? value.substring(slash + 1) : value;
        return normalizeQidQuiet(tail);
    }

    private static List<String> splitQids(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : csv.split(",")) {
            String qid = qidFromUri(part);
            if (!qid.isEmpty() && !out.contains(qid)) {
                out.add(qid);
            }
        }
        return out;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int parseYear(String value) {
        if (value == null) {
            return 0;
        }
        String text = value.trim();
        if (text.startsWith("+")) {
            text = text.substring(1);
        }
        if (text.length() >= 4) {
            try {
                return Integer.parseInt(text.substring(0, 4));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return 0;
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
