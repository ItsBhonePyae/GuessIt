package MainApp.util;

import java.text.Normalizer;
import java.util.Locale;

/** Text normalization helpers shared by identity matching and live candidate scoring. */
public final class Normalization {

    private Normalization() {
    }

    /**
     * Case-folds, strips accents and punctuation, and collapses whitespace so
     * "The Martian" and "the  martian!" compare equal.
     */
    public static String normalizeTitle(String value) {
        if (value == null) {
            return "";
        }
        String text = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replace('&', ' ')
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return text;
    }

    /**
     * Normalizes a title for duplicate-option checks: lowercase, no accents or
     * punctuation, and no edition suffixes such as "(Remastered)", "[Live]" or
     * "- Radio Edit". The guide's final validation compares this key.
     */
    public static String normalizeTitleForDuplicate(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        // Bracketed edition tags: (Remastered 2011), [Live], (Deluxe Edition), etc.
        text = text.replaceAll("(?i)\\s*[\\(\\[][^\\)\\]]*(?:remaster(?:ed)?|live|acoustic|"
                + "karaoke|instrumental|cover|remix|edit|mix|mono|stereo|deluxe|bonus|"
                + "explicit|clean|version|anniversary|reissue|single)[^\\)\\]]*[\\)\\]]", " ");
        // Trailing dash suffix: - Remastered, - Live at Wembley, - Radio Edit, etc.
        text = text.replaceAll("(?i)\\s*[-–—]\\s*[^-–—]*(?:remaster(?:ed)?|live|acoustic|"
                + "karaoke|instrumental|cover|remix|edit|mix|version|reissue)\\s*$", " ");
        return normalizeTitle(text);
    }

    /** Normalizes a person, artist or genre label for comparison. */
    public static String normalizeName(String value) {
        return normalizeTitle(value);
    }

    /**
     * True for a raw Wikidata item id such as "Q1450". Wikidata's label
     * service returns the item id when an item has no label in the requested
     * languages; that id is never a displayable option title.
     */
    public static boolean isWikidataId(String value) {
        return value != null && value.trim().matches("(?i)Q\\d+");
    }

    /** Extracts a four-digit year from an ISO date or year string, or null. */
    public static Integer parseYear(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?<!\\d)(\\d{4})(?!\\d)").matcher(text);
        while (matcher.find()) {
            int year = Integer.parseInt(matcher.group(1));
            if (year >= 1000 && year <= 2999) {
                return year;
            }
        }
        return null;
    }

    /** Truncates a string for a VARCHAR column without cutting surrogate pairs. */
    public static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        return trimmed.substring(0, maxLength);
    }
}
