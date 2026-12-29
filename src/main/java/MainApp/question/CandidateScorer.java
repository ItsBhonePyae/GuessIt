package MainApp.question;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure quality scoring from guide section 5. Missing provider data removes its
 * weight and the remaining weights are renormalized; values are never invented.
 */
public final class CandidateScorer {

    // Movie weights
    public static final double MOVIE_GENRE = .30;
    public static final double MOVIE_KEYWORDS = .25;
    public static final double MOVIE_PEOPLE = .20;
    public static final double MOVIE_YEAR = .15;
    public static final double MOVIE_POPULARITY = .10;

    // Song weights
    public static final double SONG_GENRE = .35;
    public static final double SONG_YEAR = .25;
    public static final double SONG_MARKET = .20;
    public static final double SONG_POPULARITY = .20;

    // Celebrity weights
    public static final double CELEB_OCCUPATION = .35;
    public static final double CELEB_YEAR = .25;
    public static final double CELEB_CITIZENSHIP = .20;
    public static final double CELEB_FAME = .20;

    private CandidateScorer() {
    }

    public static double score(Candidate answer, Candidate candidate, String contentType) {
        if (answer == null || candidate == null) {
            return 0;
        }
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "song" -> scoreSong(answer, candidate);
            case "celebrity" -> scoreCelebrity(answer, candidate);
            default -> scoreMovie(answer, candidate);
        };
    }

    private static double scoreMovie(Candidate answer, Candidate candidate) {
        Weighted w = new Weighted();
        w.add(MOVIE_GENRE, jaccard(
                stringSet(answer, FeatureKeys.GENRES),
                stringSet(candidate, FeatureKeys.GENRES)));
        w.add(MOVIE_KEYWORDS, jaccard(
                stringSet(answer, FeatureKeys.KEYWORDS),
                stringSet(candidate, FeatureKeys.KEYWORDS)));
        w.add(MOVIE_PEOPLE, jaccard(
                union(stringSet(answer, FeatureKeys.DIRECTORS),
                        stringSet(answer, FeatureKeys.CAST)),
                union(stringSet(candidate, FeatureKeys.DIRECTORS),
                        stringSet(candidate, FeatureKeys.CAST))));
        w.add(MOVIE_YEAR, yearScore(answer.featureInt(FeatureKeys.YEAR),
                candidate.featureInt(FeatureKeys.YEAR)));
        w.add(MOVIE_POPULARITY, popularityScore(answer.featureLong(FeatureKeys.POPULARITY),
                candidate.featureLong(FeatureKeys.POPULARITY)));
        return w.value();
    }

    private static double scoreSong(Candidate answer, Candidate candidate) {
        Weighted w = new Weighted();
        w.add(SONG_GENRE, jaccard(
                stringSet(answer, FeatureKeys.GENRES),
                stringSet(candidate, FeatureKeys.GENRES)));
        w.add(SONG_YEAR, yearScore(answer.featureInt(FeatureKeys.YEAR),
                candidate.featureInt(FeatureKeys.YEAR)));
        String marketA = answer.featureText(FeatureKeys.MARKET);
        String marketB = candidate.featureText(FeatureKeys.MARKET);
        String langA = answer.featureText(FeatureKeys.LANGUAGE);
        String langB = candidate.featureText(FeatureKeys.LANGUAGE);
        Double sameMarket = null;
        if (!langA.isBlank() && !langB.isBlank()) {
            sameMarket = langA.equalsIgnoreCase(langB) ? 1.0 : 0.0;
        } else if (!marketA.isBlank() && !marketB.isBlank()) {
            sameMarket = marketA.equalsIgnoreCase(marketB) ? 1.0 : 0.0;
        }
        if (sameMarket != null) {
            w.add(SONG_MARKET, sameMarket);
        }
        w.add(SONG_POPULARITY, popularityScore(answer.featureLong(FeatureKeys.POPULARITY),
                candidate.featureLong(FeatureKeys.POPULARITY)));
        return w.value();
    }

    private static double scoreCelebrity(Candidate answer, Candidate candidate) {
        Weighted w = new Weighted();
        w.add(CELEB_OCCUPATION, jaccard(
                stringSet(answer, FeatureKeys.OCCUPATION_IDS),
                stringSet(candidate, FeatureKeys.OCCUPATION_IDS)));
        w.add(CELEB_YEAR, yearScore(answer.featureInt(FeatureKeys.YEAR),
                candidate.featureInt(FeatureKeys.YEAR)));
        w.add(CELEB_CITIZENSHIP, jaccard(
                stringSet(answer, FeatureKeys.CITIZENSHIP_IDS),
                stringSet(candidate, FeatureKeys.CITIZENSHIP_IDS)));
        w.add(CELEB_FAME, popularityScore(answer.featureLong(FeatureKeys.SITELINKS),
                candidate.featureLong(FeatureKeys.SITELINKS)));
        return w.value();
    }

    public static Double jaccard(Set<String> a, Set<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return null;
        }
        Set<String> union = new LinkedHashSet<>(a);
        union.addAll(b);
        if (union.isEmpty()) {
            return null;
        }
        int shared = 0;
        for (String value : a) {
            if (b.contains(value)) {
                shared++;
            }
        }
        return shared / (double) union.size();
    }

    public static Double yearScore(int yearA, int yearB) {
        if (yearA <= 0 || yearB <= 0) {
            return null;
        }
        int diff = Math.abs(yearA - yearB);
        return Math.max(0.0, 1.0 - diff / 10.0);
    }

    public static Double popularityScore(long a, long b) {
        long max = Math.max(a, b);
        if (a <= 0 || b <= 0 || max <= 0) {
            return null;
        }
        return Math.max(0.0, 1.0 - Math.abs((double) a - (double) b) / (double) max);
    }

    private static Set<String> stringSet(Candidate candidate, String key) {
        Set<String> out = new LinkedHashSet<>();
        Object value = candidate.features().get(key);
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item == null) {
                    continue;
                }
                String text = String.valueOf(item).trim().toLowerCase(Locale.ROOT);
                if (!text.isEmpty()) {
                    out.add(text);
                }
            }
        } else if (value instanceof String text && !text.isBlank()) {
            out.add(text.trim().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.addAll(b);
        return out;
    }

    private static final class Weighted {
        private double total;
        private double weight;

        void add(double w, Double component) {
            if (component == null) {
                return;
            }
            total += w * component;
            weight += w;
        }

        double value() {
            return weight <= 0 ? 0 : total / weight;
        }
    }
}
