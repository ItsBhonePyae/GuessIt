package MainApp.util;

import java.util.Locale;

/** The content types supported by asset management and their labels. */
public final class AssetTypes {

    public static final String MOVIE = "movie";
    public static final String SONG = "song";
    public static final String CELEBRITY = "celebrity";
    public static final String EASTER_EGG = "ester_egg";

    private AssetTypes() {
    }

    /** Normalizes a stored content type or display label to the database token. */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return MOVIE;
        }
        String key = value.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        return switch (key) {
            case "movie", "movies" -> MOVIE;
            case "song", "songs" -> SONG;
            case "celebrity", "celebrities" -> CELEBRITY;
            case "ester_egg", "easter_egg", "ester_eggs", "easter_eggs",
                 "esteregg", "easteregg" -> EASTER_EGG;
            default -> key;
        };
    }

    /**
     * Maps an asset-management filter label to the database token, or
     * {@code null} when the filter shows every type.
     */
    public static String filterValue(String label) {
        if (label == null || label.isBlank() || "All types".equalsIgnoreCase(label.trim())) {
            return null;
        }
        return normalize(label);
    }

    /** Human readable label used by asset rows and cards. */
    public static String displayName(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        return switch (normalize(value)) {
            case MOVIE -> "Movie";
            case SONG -> "Song";
            case CELEBRITY -> "Celebrity";
            case EASTER_EGG -> "Easter Egg";
            default -> {
                String lower = value.trim().toLowerCase(Locale.ROOT);
                yield Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
            }
        };
    }

    /** Movie and Song are the types played by the guessing game. */
    public static boolean isGameType(String value) {
        String type = normalize(value);
        return MOVIE.equals(type) || SONG.equals(type);
    }

    /** Number of media files / scene rows stored for the type. */
    public static int sceneCount(String value) {
        return switch (normalize(value)) {
            case MOVIE -> 3;
            case SONG, EASTER_EGG -> 1;
            default -> 0;
        };
    }
}
