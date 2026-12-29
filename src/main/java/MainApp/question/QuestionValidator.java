package MainApp.question;

import MainApp.util.Normalization;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Final validation from guide section 5. If any check fails the whole question
 * is rejected; the question builder tries again or fails.
 */
public final class QuestionValidator {

    private QuestionValidator() {
    }

    public static boolean isValid(Candidate answer, List<Candidate> options,
                                  List<String> hints) {
        if (answer == null || options == null || options.size() != 6) {
            return false;
        }
        Set<String> ids = new HashSet<>();
        Set<String> titles = new HashSet<>();
        int answerCount = 0;
        for (Candidate option : options) {
            if (option == null) {
                return false;
            }
            if (option.provider().isBlank() || option.externalId().isBlank()
                    || option.title().isBlank()
                    || Normalization.isWikidataId(option.title())) {
                return false;
            }
            String idKey = option.provider().toLowerCase(Locale.ROOT) + "|"
                    + option.externalId().trim();
            if (!ids.add(idKey)) {
                return false;
            }
            String titleKey = Normalization.normalizeTitleForDuplicate(option.title());
            if (titleKey.isEmpty() || !titles.add(titleKey)) {
                return false;
            }
            if (sameIdentity(answer, option)) {
                answerCount++;
            }
        }
        if (answerCount != 1) {
            return false;
        }
        // No distractor may also fit the scene/hints. We cannot inspect video
        // frames here, so every stored hint is checked for a distractor title.
        if (hints != null) {
            for (Candidate option : options) {
                if (sameIdentity(answer, option)) {
                    continue;
                }
                if (fitsHints(option, hints)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean sameIdentity(Candidate a, Candidate b) {
        return a.provider().equalsIgnoreCase(b.provider())
                && a.externalId().trim().equals(b.externalId().trim());
    }

    private static boolean fitsHints(Candidate option, List<String> hints) {
        String title = Normalization.normalizeTitleForDuplicate(option.title());
        if (title.isEmpty()) {
            return false;
        }
        for (String hint : hints) {
            String normalizedHint = Normalization.normalizeTitle(hint);
            if (normalizedHint.isEmpty()) {
                continue;
            }
            if (normalizedHint.equals(title)
                    || normalizedHint.contains(" " + title + " ")
                    || normalizedHint.startsWith(title + " ")
                    || normalizedHint.endsWith(" " + title)
                    || normalizedHint.contains(title) && title.length() >= 3) {
                return true;
            }
            String artist = Normalization.normalizeName(option.featureText(FeatureKeys.ARTIST_NAME));
            if (!artist.isEmpty() && !artist.equals(title)
                    && (normalizedHint.contains(artist) && artist.length() >= 3)) {
                // The hint explicitly names the distractor's artist.
                return true;
            }
        }
        return false;
    }
}
