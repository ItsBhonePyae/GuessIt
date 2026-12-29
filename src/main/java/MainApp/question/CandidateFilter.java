package MainApp.question;

import MainApp.service.QuestionConfig;
import MainApp.util.Normalization;
import MainApp.util.AssetTypes;

import java.time.Year;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure candidate filter matching guide section 4 and section 5. Providers use
 * it before the minimum-candidate check; no stored database rows are
 * consulted here. A movie or song candidate needs only one shared tag with
 * the content (genre, or keyword for movies) to be accepted.
 */
public final class CandidateFilter {

    private static final Pattern SONG_VARIANT = Pattern.compile(
            "(?i)\\b(remaster(?:ed)?|cover|remix|live|karaoke|instrumental|acoustic|"
                    + "radio edit|extended mix|club mix|demo|reprise)\\b");
    private static final Pattern BRACKET_SUFFIX = Pattern.compile("\\s*[\\(\\[].*[\\)\\]]\\s*$");

    private CandidateFilter() {
    }

    public static List<Candidate> apply(Candidate answer, List<Candidate> candidates,
                                        String contentType, String category) {
        List<Candidate> out = new ArrayList<>();
        if (answer == null || candidates == null) {
            return out;
        }
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        String cat = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);
        String answerTitleKey = titleKey(answer);
        Set<String> seenIds = new HashSet<>();
        Set<String> seenTitles = new HashSet<>();
        for (Candidate candidate : candidates) {
            if (!isValid(answer, candidate, type, cat)) {
                continue;
            }
            String idKey = candidate.provider() + "|" + candidate.externalId();
            String tKey = titleKey(candidate);
            if (idKey.equals(answer.provider() + "|" + answer.externalId())
                    || tKey.equals(answerTitleKey)) {
                continue;
            }
            if (!seenIds.add(idKey) || !seenTitles.add(tKey)) {
                continue;
            }
            out.add(candidate);
        }
        return out;
    }

    public static boolean isValid(Candidate answer, Candidate candidate,
                                  String type, String category) {
        if (answer == null || candidate == null) {
            return false;
        }
        if (candidate.provider().isBlank() || candidate.externalId().isBlank()
                || candidate.title().isBlank()) {
            return false;
        }
        if (normalizedTitle(candidate).isEmpty()) {
            return false;
        }
        String cat = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "song" -> validSong(answer, candidate);
            case "celebrity" -> validCelebrity(answer, candidate, cat);
            default -> validMovie(answer, candidate, cat);
        };
    }

    private static boolean validMovie(Candidate answer, Candidate candidate, String category) {
        if (candidate.featureBoolean(FeatureKeys.ADULT)) {
            return false;
        }
        if (!candidate.featureBoolean(FeatureKeys.RELEASED)) {
            return false;
        }
        int candidateYear = candidate.featureInt(FeatureKeys.YEAR);
        if (candidateYear <= 0 || candidateYear > Year.now().getValue() + 1) {
            return false;
        }
        if (empty(candidate, FeatureKeys.GENRES)) {
            return false;
        }
        // A movie that shares even one tag (genre or keyword) with the content
        // is accepted; only zero shared tags are rejected.
        if (!sharesAnyTag(answer, candidate, "movie")) {
            return false;
        }
        long answerCollection = answer.featureLong(FeatureKeys.COLLECTION_ID);
        long candidateCollection = candidate.featureLong(FeatureKeys.COLLECTION_ID);
        if (answerCollection > 0 && answerCollection == candidateCollection) {
            return false;
        }
        return categoryAllowed(answer, candidate, category, "movie");
    }

    private static boolean validSong(Candidate answer, Candidate candidate) {
        if (empty(candidate, FeatureKeys.GENRES)) {
            return false;
        }
        // A song sharing even one genre tag with the content is accepted.
        if (!sharesAnyTag(answer, candidate, "song")) {
            return false;
        }
        String candidateTitle = candidate.title();
        String answerTitle = answer.title();
        String key = normalizedTitle(candidate);
        if (key.isEmpty() || key.equals(normalizedTitle(answer))) {
            return false;
        }
        // Same base title with a different edition/remix/cover/live suffix.
        if (baseTitleKey(candidateTitle).equals(baseTitleKey(answerTitle))) {
            return false;
        }
        if (SONG_VARIANT.matcher(candidateTitle).find()
                && !SONG_VARIANT.matcher(answerTitle).find()) {
            return false;
        }
        return true;
    }

    private static boolean validCelebrity(Candidate answer, Candidate candidate,
                                          String category) {
        if (candidate.title().isBlank()) {
            return false;
        }
        if (candidate.featureLong(FeatureKeys.SITELINKS) < 20) {
            return false;
        }
        String answerGender = answer.featureText(FeatureKeys.GENDER);
        if (!answerGender.isBlank()) {
            if (!answerGender.equalsIgnoreCase(candidate.featureText(FeatureKeys.GENDER))) {
                return false;
            }
        }
        if ("domestic".equals(category)) {
            Set<String> answerCit = stringSet(answer, FeatureKeys.CITIZENSHIP_IDS);
            Set<String> candidateCit = stringSet(candidate, FeatureKeys.CITIZENSHIP_IDS);
            if (!answerCit.isEmpty() && !candidateCit.isEmpty()
                    && answerCit.stream().noneMatch(candidateCit::contains)) {
                return false;
            }
        }
        return true;
    }

    private static boolean categoryAllowed(Candidate answer, Candidate candidate,
                                           String category, String type) {
        if (!"domestic".equals(category) && !"international".equals(category)) {
            return true;
        }
        String domesticLanguage = QuestionConfig.domesticLanguage()
                .toLowerCase(Locale.ROOT);
        String domesticCountry = QuestionConfig.domesticCountry()
                .toUpperCase(Locale.ROOT);
        if (!"movie".equals(type)) {
            return true;
        }
        String language = candidate.featureText(FeatureKeys.ORIGINAL_LANGUAGE)
                .toLowerCase(Locale.ROOT);
        Set<String> countries = stringSetUpper(candidate, FeatureKeys.ORIGIN_COUNTRIES);
        boolean domesticByLanguage = !domesticLanguage.isBlank()
                && domesticLanguage.equals(language);
        boolean hasDomesticCountry = !domesticCountry.isBlank()
                && countries.contains(domesticCountry);
        boolean onlyDomesticCountry = hasDomesticCountry && countries.size() == 1;
        if ("domestic".equals(category)) {
            return domesticByLanguage || hasDomesticCountry;
        }
        // International excludes domestic-only results.
        if (onlyDomesticCountry || (domesticByLanguage && !hasDomesticCountry)) {
            return false;
        }
        return !domesticByLanguage || countries.size() > 1;
    }

    public static String normalizedTitle(Candidate candidate) {
        return Normalization.normalizeTitleForDuplicate(candidate.title());
    }

    public static String titleKey(Candidate candidate) {
        return normalizedTitle(candidate);
    }

    private static String baseTitleKey(String title) {
        if (title == null) {
            return "";
        }
        String stripped = title;
        for (int i = 0; i < 3; i++) {
            stripped = BRACKET_SUFFIX.matcher(stripped).replaceFirst("");
        }
        return Normalization.normalizeTitleForDuplicate(stripped);
    }

    private static boolean sharesAnyTag(Candidate answer, Candidate candidate, String type) {
        if (sharesAny(stringSet(answer, FeatureKeys.GENRES),
                stringSet(candidate, FeatureKeys.GENRES))) {
            return true;
        }
        if ("movie".equals(type)) {
            return sharesAny(stringSet(answer, FeatureKeys.KEYWORDS),
                    stringSet(candidate, FeatureKeys.KEYWORDS));
        }
        return false;
    }

    private static boolean sharesAny(Set<String> left, Set<String> right) {
        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }
        for (String value : left) {
            if (right.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean empty(Candidate candidate, String key) {
        Object value = candidate.features().get(key);
        if (value instanceof Collection<?> c) {
            return c.isEmpty();
        }
        if (value instanceof String s) {
            return s.isBlank();
        }
        return value == null;
    }

    private static Set<String> stringSet(Candidate candidate, String key) {
        Set<String> out = new HashSet<>();
        Object value = candidate.features().get(key);
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    out.add(String.valueOf(item).trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    private static Set<String> stringSetUpper(Candidate candidate, String key) {
        Set<String> out = new HashSet<>();
        Object value = candidate.features().get(key);
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    out.add(String.valueOf(item).trim().toUpperCase(Locale.ROOT));
                }
            }
        } else if (value instanceof String text && !text.isBlank()) {
            out.add(text.trim().toUpperCase(Locale.ROOT));
        }
        return out;
    }
}
