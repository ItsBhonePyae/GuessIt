package MainApp.question;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure candidate ranking and diversity selection (guide sections 5 and 6).
 *
 * <p>Valid candidates are ranked by quality score. The requested difficulty
 * chooses a third of the ranked list: top third = hard, middle = medium,
 * bottom = easy. One item is then picked at a time with the diversity penalty
 * {@code score - 0.3 * maxSimilarityToAlreadyPicked} while enforcing the
 * franchise/director/artist limits.</p>
 */
public final class QuestionSelector {

    public static final double DIVERSITY_PENALTY = 0.3;
    private static final int MAX_DISTRACTORS = 5;
    private static final int MAX_FILMS_PER_DIRECTOR = 2;
    private static final int MAX_SONGS_PER_ARTIST = 2;

    private QuestionSelector() {
    }

    public static List<Candidate> pick(Candidate answer, List<Candidate> validCandidates,
                                       String difficulty, int count, String contentType) {
        return pick(answer, validCandidates, difficulty, count, contentType, false);
    }

    /**
     * Like {@link #pick}, but if the diversity limits (franchise, director,
     * artist) leave fewer than {@code count} candidates, the remaining slots
     * are filled from the other valid candidates in rank order. Any two valid
     * candidates already share a tag with the content, so a shortfall never
     * fails the question.
     */
    public static List<Candidate> pickWithFallback(Candidate answer,
                                                   List<Candidate> validCandidates,
                                                   String difficulty, int count,
                                                   String contentType) {
        return pick(answer, validCandidates, difficulty, count, contentType, true);
    }

    private static List<Candidate> pick(Candidate answer, List<Candidate> validCandidates,
                                        String difficulty, int count, String contentType,
                                        boolean fillShortfall) {
        if (answer == null || validCandidates == null || count <= 0) {
            return List.of();
        }
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        List<Candidate> ranked = new ArrayList<>(validCandidates);
        ranked.sort(Comparator.comparingDouble((Candidate c) ->
                CandidateScorer.score(answer, c, type)).reversed());

        int n = ranked.size();
        if (n == 0) {
            return List.of();
        }
        int third = Math.max(1, n / 3);
        String bandDifficulty = normalizeDifficulty(difficulty);
        int start;
        int end;
        switch (bandDifficulty) {
            case "hard" -> {
                start = 0;
                end = third;
            }
            case "easy" -> {
                start = Math.min(n, 2 * third);
                end = n;
            }
            default -> {
                start = Math.min(n, third);
                end = Math.min(n, 2 * third);
            }
        }
        // Each band must be able to fill a full option set when the pool can.
        if (end - start < count) {
            if ("hard".equals(bandDifficulty)) {
                end = Math.min(n, start + count);
            } else if ("easy".equals(bandDifficulty)) {
                start = Math.max(0, end - count);
            } else {
                end = Math.min(n, start + count);
                start = Math.max(0, end - count);
            }
        }
        List<Candidate> band = new ArrayList<>(ranked.subList(start, Math.max(start, end)));
        if (band.size() < count && !fillShortfall) {
            return List.of();
        }

        List<Candidate> picked = new ArrayList<>();
        List<Candidate> remaining = new ArrayList<>(band);
        while (picked.size() < count && !remaining.isEmpty()) {
            Candidate best = null;
            double bestAdjusted = Double.NEGATIVE_INFINITY;
            for (Candidate candidate : remaining) {
                if (!allowed(candidate, picked, answer, type)) {
                    continue;
                }
                double base = CandidateScorer.score(answer, candidate, type);
                double maxSimilarity = 0.0;
                for (Candidate chosen : picked) {
                    maxSimilarity = Math.max(maxSimilarity,
                            attributeSimilarity(candidate, chosen, type));
                }
                double adjusted = base - DIVERSITY_PENALTY * maxSimilarity;
                if (adjusted > bestAdjusted) {
                    bestAdjusted = adjusted;
                    best = candidate;
                }
            }
            if (best == null) {
                break;
            }
            picked.add(best);
            remaining.remove(best);
        }
        if (fillShortfall && picked.size() < count) {
            for (Candidate candidate : ranked) {
                if (picked.size() >= count) {
                    break;
                }
                if (!picked.contains(candidate)) {
                    picked.add(candidate);
                }
            }
        }
        return picked;
    }

    public static String normalizeDifficulty(String difficulty) {
        String value = difficulty == null ? "" : difficulty.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "easy", "hard" -> value;
            default -> "medium";
        };
    }

    private static boolean allowed(Candidate candidate, List<Candidate> picked,
                                   Candidate answer, String type) {
        if (!"song".equals(type)) {
            long collection = candidate.featureLong(FeatureKeys.COLLECTION_ID);
            if (collection > 0) {
                if (collection == answer.featureLong(FeatureKeys.COLLECTION_ID)) {
                    return false;
                }
                for (Candidate chosen : picked) {
                    if (chosen.featureLong(FeatureKeys.COLLECTION_ID) == collection) {
                        return false;
                    }
                }
            }
        }
        if ("movie".equals(type) || "".equals(type)) {
            for (String director : textSet(candidate, FeatureKeys.DIRECTORS)) {
                int count = 0;
                for (Candidate chosen : picked) {
                    if (textSet(chosen, FeatureKeys.DIRECTORS).contains(director)) {
                        count++;
                    }
                }
                if (count >= MAX_FILMS_PER_DIRECTOR) {
                    return false;
                }
            }
        }
        if ("song".equals(type)) {
            String artist = artistKey(candidate);
            if (!artist.isEmpty()) {
                int count = 0;
                for (Candidate chosen : picked) {
                    if (artist.equals(artistKey(chosen))) {
                        count++;
                    }
                }
                if (count >= MAX_SONGS_PER_ARTIST) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String artistKey(Candidate candidate) {
        long artistId = candidate.featureLong(FeatureKeys.ARTIST_ID);
        if (artistId > 0) {
            return "id:" + artistId;
        }
        String name = CandidateScorerKey.normalize(candidate.featureText(FeatureKeys.ARTIST_NAME));
        return name.isEmpty() ? "" : "name:" + name;
    }

    /** Attribute overlap used for the diversity penalty (0..1). */
    public static double attributeSimilarity(Candidate a, Candidate b, String type) {
        if (a == null || b == null) {
            return 0;
        }
        Set<String> left = attributeTokens(a, type);
        Set<String> right = attributeTokens(b, type);
        Double jaccard = CandidateScorer.jaccard(left, right);
        if (jaccard != null) {
            return jaccard;
        }
        // A shared artist is still a meaningful similarity for songs even if
        // no genre was returned.
        if ("song".equals(type)) {
            String artistA = artistKey(a);
            String artistB = artistKey(b);
            if (!artistA.isEmpty() && artistA.equals(artistB)) {
                return 1.0;
            }
        }
        return 0.0;
    }

    private static Set<String> attributeTokens(Candidate candidate, String type) {
        Set<String> out = new HashSet<>();
        if ("song".equals(type)) {
            out.addAll(textSet(candidate, FeatureKeys.GENRES));
            String artist = CandidateScorerKey.normalize(
                    candidate.featureText(FeatureKeys.ARTIST_NAME));
            if (!artist.isEmpty()) {
                out.add("artist:" + artist);
            }
        } else if ("celebrity".equals(type)) {
            out.addAll(textSet(candidate, FeatureKeys.OCCUPATION_IDS));
            out.addAll(textSet(candidate, FeatureKeys.CITIZENSHIP_IDS));
        } else {
            out.addAll(textSet(candidate, FeatureKeys.GENRES));
            out.addAll(textSet(candidate, FeatureKeys.KEYWORDS));
            out.addAll(textSet(candidate, FeatureKeys.DIRECTORS));
            out.addAll(textSet(candidate, FeatureKeys.CAST));
        }
        return out;
    }

    private static Set<String> textSet(Candidate candidate, String key) {
        Set<String> out = new HashSet<>();
        Object value = candidate.features().get(key);
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                String text = CandidateScorerKey.normalize(
                        item == null ? "" : String.valueOf(item));
                if (!text.isEmpty()) {
                    out.add(text);
                }
            }
        } else if (value instanceof String text && !text.isBlank()) {
            out.add(CandidateScorerKey.normalize(text));
        }
        return out;
    }

    private static final class CandidateScorerKey {
        static String normalize(String value) {
            return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        }
    }
}
