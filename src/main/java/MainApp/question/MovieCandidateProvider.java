package MainApp.question;

import MainApp.service.QuestionConfig;
import MainApp.tmdb.TmdbClient;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Live TMDB movie answer/candidate provider (guide section 4.1). All calls are
 * uncached and every search goes back to TMDB.
 */
public final class MovieCandidateProvider implements CandidateProvider {

    public static final String PROVIDER = FeatureKeys.PROVIDER_TMDB;
    // TMDB discover returns 20 rows per page; two pages give a pool large
    // enough that one or two filtered rows never sink a whole build.
    private static final int DISCOVER_PAGES = 2;
    private static final int PRE_RANK_LIMIT = 20;

    @Override
    public String providerKey() {
        return PROVIDER;
    }

    @Override
    public Candidate fetchAnswer(String externalId) throws ProviderException {
        int id = parsePositiveInt(externalId);
        if (id <= 0) {
            throw ProviderErrors.notFound(PROVIDER, "Invalid TMDB movie id.");
        }
        try {
            Map<String, Object> root = TmdbClient.liveMovieFull(id);
            Candidate candidate = parseMovie(root, id);
            if (candidate.title().isBlank()) {
                throw ProviderErrors.notFound(PROVIDER, "TMDB movie has no title.");
            }
            return candidate;
        } catch (IOException e) {
            throw ProviderErrors.translate(PROVIDER, e);
        }
    }

    @Override
    public List<Candidate> searchLive(Candidate answer, int widen, String category)
            throws ProviderException {
        if (answer == null) {
            return List.of();
        }
        int margin = widen <= 0 ? 5 : 10;
        Map<String, String> params = new LinkedHashMap<>();
        List<Long> genreIds = longList(answer.features().get(FeatureKeys.GENRE_IDS));
        // TMDB treats comma-separated with_genres as AND and pipe as OR. A
        // movie sharing just one tag with the content is a valid distractor,
        // so ask for any shared genre instead of requiring every genre.
        if (!genreIds.isEmpty()) {
            StringBuilder genres = new StringBuilder();
            for (Long genreId : genreIds) {
                if (genreId == null || genreId <= 0) {
                    continue;
                }
                if (genres.length() > 0) {
                    genres.append('|');
                }
                genres.append(genreId);
            }
            if (genres.length() > 0) {
                params.put("with_genres", genres.toString());
            }
        }
        int year = answer.featureInt(FeatureKeys.YEAR);
        if (year > 0) {
            params.put("primary_release_date.gte", (year - margin) + "-01-01");
            params.put("primary_release_date.lte", (year + margin) + "-12-31");
        }
        params.put("vote_count.gte", widen <= 0 ? "50" : "20");
        String cat = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);
        String language = "";
        if ("domestic".equals(cat)) {
            language = QuestionConfig.domesticLanguage();
        } else if (answer.featureText(FeatureKeys.ORIGINAL_LANGUAGE).isBlank()) {
            language = "";
        } else {
            language = answer.featureText(FeatureKeys.ORIGINAL_LANGUAGE);
        }
        if (!language.isBlank()) {
            params.put("with_original_language", language);
        }

        Map<Integer, Map<String, Object>> pool = new LinkedHashMap<>();
        addSummaryRows(pool, answer.features().get(FeatureKeys.EXTRA_CANDIDATES));
        IOException discoverFailure = null;
        for (int page = 1; page <= DISCOVER_PAGES; page++) {
            try {
                for (Map<String, Object> row : TmdbClient.liveDiscover(params, page)) {
                    addSummaryRow(pool, row);
                }
            } catch (IOException e) {
                discoverFailure = e;
                break;
            }
        }
        if (pool.isEmpty() && discoverFailure != null) {
            throw ProviderErrors.translate(PROVIDER, discoverFailure);
        }
        int answerId = parsePositiveInt(answer.externalId());
        pool.remove(answerId);

        List<Candidate> summaries = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, Object>> entry : pool.entrySet()) {
            Candidate summary = parseMovie(entry.getValue(), entry.getKey());
            if (!summary.title().isBlank()) {
                summaries.add(summary);
            }
        }
        summaries.sort(Comparator.comparingDouble(
                (Candidate c) -> CandidateScorer.score(answer, c, "movie")).reversed());
        int limit = Math.min(PRE_RANK_LIMIT, summaries.size());
        List<Candidate> ranked = new ArrayList<>(summaries.subList(0, limit));

        List<Candidate> detailed = new ArrayList<>();
        IOException lastError = null;
        for (Candidate summary : ranked) {
            int movieId = parsePositiveInt(summary.externalId());
            if (movieId <= 0) {
                continue;
            }
            try {
                Map<String, Object> full = TmdbClient.liveMovieCandidate(movieId);
                Candidate candidate = parseMovie(full, movieId);
                if (!candidate.title().isBlank()) {
                    detailed.add(candidate);
                }
            } catch (IOException e) {
                lastError = e;
            }
        }
        if (detailed.isEmpty() && lastError != null) {
            throw ProviderErrors.translate(PROVIDER, lastError);
        }
        return detailed;
    }

    private static void addSummaryRows(Map<Integer, Map<String, Object>> pool, Object raw) {
        if (!(raw instanceof Iterable<?> rows)) {
            return;
        }
        for (Object row : rows) {
            if (row instanceof Map<?, ?> map) {
                Map<String, Object> cast = stringMap(map);
                addSummaryRow(pool, cast);
            }
        }
    }

    private static void addSummaryRow(Map<Integer, Map<String, Object>> pool,
                                      Map<String, Object> row) {
        if (row == null) {
            return;
        }
        int id = intValue(row.get("id"));
        if (id > 0 && !pool.containsKey(id)) {
            pool.put(id, row);
        }
    }

    private static Candidate parseMovie(Map<String, Object> root, int fallbackId) {
        int id = intValue(root.get("id"));
        if (id <= 0) {
            id = fallbackId;
        }
        String title = text(root.get("title"));
        if (title.isBlank()) {
            title = text(root.get("original_title"));
        }
        String releaseDate = text(root.get("release_date"));
        int year = yearOf(releaseDate);
        if (year <= 0) {
            year = intValue(root.get("year"));
        }
        boolean adult = bool(root.get("adult"));

        List<String> genres = new ArrayList<>();
        List<Long> genreIds = new ArrayList<>();
        for (Object raw : list(root.get("genres"))) {
            Map<String, Object> genre = map(raw);
            String name = text(genre.get("name"));
            if (!name.isBlank() && !genres.contains(name)) {
                genres.add(name);
            }
            long genreId = longValue(genre.get("id"));
            if (genreId > 0 && !genreIds.contains(genreId)) {
                genreIds.add(genreId);
            }
        }
        for (Object raw : list(root.get("genre_ids"))) {
            long genreId = longValue(raw);
            if (genreId > 0 && !genreIds.contains(genreId)) {
                genreIds.add(genreId);
            }
        }

        List<String> keywords = new ArrayList<>();
        Object keywordNode = root.get("keywords");
        if (keywordNode instanceof Map<?, ?> keywordMap) {
            for (Object raw : list(keywordMap.get("keywords"))) {
                String name = text(map(raw).get("name"));
                if (!name.isBlank() && !keywords.contains(name)) {
                    keywords.add(name);
                }
            }
        } else if (keywordNode instanceof List<?> keywordList) {
            for (Object raw : keywordList) {
                String name = text(map(raw).get("name"));
                if (!name.isBlank() && !keywords.contains(name)) {
                    keywords.add(name);
                }
            }
        }

        List<String> directors = new ArrayList<>();
        List<String> cast = new ArrayList<>();
        Object creditsNode = root.get("credits");
        if (creditsNode instanceof Map<?, ?> credits) {
            for (Object raw : list(credits.get("crew"))) {
                Map<String, Object> member = map(raw);
                if ("Director".equalsIgnoreCase(text(member.get("job")))) {
                    addUnique(directors, text(member.get("name")));
                }
            }
            int castCount = 0;
            for (Object raw : list(credits.get("cast"))) {
                if (castCount >= 12) {
                    break;
                }
                String name = text(map(raw).get("name"));
                if (!name.isBlank() && !cast.contains(name)) {
                    cast.add(name);
                    castCount++;
                }
            }
        }

        Map<String, Object> features = new LinkedHashMap<>();
        features.put(FeatureKeys.GENRES, genres);
        features.put(FeatureKeys.GENRE_IDS, genreIds);
        features.put(FeatureKeys.KEYWORDS, keywords);
        features.put(FeatureKeys.DIRECTORS, directors);
        features.put(FeatureKeys.CAST, cast);
        if (year > 0) {
            features.put(FeatureKeys.YEAR, year);
        }
        long popularity = Math.round(doubleValue(root.get("popularity")));
        if (popularity > 0) {
            features.put(FeatureKeys.POPULARITY, popularity);
        }
        Map<String, Object> collection = map(root.get("belongs_to_collection"));
        long collectionId = longValue(collection.get("id"));
        if (collectionId > 0) {
            features.put(FeatureKeys.COLLECTION_ID, collectionId);
        }
        features.put(FeatureKeys.ADULT, adult);
        features.put(FeatureKeys.RELEASED, isReleased(releaseDate, text(root.get("status"))));
        String originalLanguage = text(root.get("original_language"));
        if (!originalLanguage.isBlank()) {
            features.put(FeatureKeys.ORIGINAL_LANGUAGE, originalLanguage);
        }
        List<String> originCountries = new ArrayList<>();
        for (Object raw : list(root.get("origin_country"))) {
            String country = text(raw);
            if (!country.isBlank()) {
                originCountries.add(country);
            }
        }
        features.put(FeatureKeys.ORIGIN_COUNTRIES, originCountries);
        String overview = text(root.get("overview"));
        if (!overview.isBlank()) {
            features.put(FeatureKeys.OVERVIEW, overview);
        }

        List<Map<String, Object>> extras = new ArrayList<>();
        addResultList(extras, root.get("recommendations"));
        addResultList(extras, root.get("similar"));
        if (!extras.isEmpty()) {
            features.put(FeatureKeys.EXTRA_CANDIDATES, extras);
        }

        String subtitle = year > 0 ? String.valueOf(year)
                : (directors.isEmpty() ? "" : directors.get(0));
        return new Candidate(PROVIDER, String.valueOf(id), title, subtitle, features);
    }

    private static void addResultList(List<Map<String, Object>> out, Object node) {
        if (!(node instanceof Map<?, ?> container)) {
            return;
        }
        for (Object raw : list(container.get("results"))) {
            if (raw instanceof Map<?, ?> map && !map.isEmpty()) {
                out.add(stringMap(map));
            }
        }
    }

    private static boolean isReleased(String releaseDate, String status) {
        String s = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (s.equals("rumored") || s.equals("planned") || s.equals("in production")
                || s.equals("post production") || s.equals("canceled")) {
            return false;
        }
        if (!releaseDate.isBlank()) {
            try {
                return !LocalDate.parse(releaseDate).isAfter(LocalDate.now());
            } catch (DateTimeParseException e) {
                int year = yearOf(releaseDate);
                return year > 0 && year <= LocalDate.now().getYear();
            }
        }
        return "released".equals(s);
    }

    private static int yearOf(String date) {
        Integer parsed = MainApp.util.Normalization.parseYear(date);
        return parsed == null ? 0 : parsed;
    }

    private static List<Long> longList(Object value) {
        List<Long> out = new ArrayList<>();
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                long v = longValue(item);
                if (v > 0 && !out.contains(v)) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static void addUnique(List<String> list, String value) {
        if (!value.isBlank() && !list.contains(value)) {
            list.add(value);
        }
    }

    private static int parsePositiveInt(String value) {
        try {
            return value == null ? 0 : Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> raw ? (Map<String, Object>) raw : Map.of();
    }

    private static Map<String, Object> stringMap(Map<?, ?> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (entry.getKey() != null) {
                out.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return out;
    }

    private static List<Object> list(Object value) {
        if (value instanceof List<?> raw) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) raw;
            return list;
        }
        return List.of();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static int intValue(Object value) {
        if (value instanceof Number n) {
            return (int) Math.round(n.doubleValue());
        }
        try {
            return Integer.parseInt(text(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long longValue(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(text(value));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static double doubleValue(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(text(value));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        return "true".equalsIgnoreCase(text(value));
    }
}
