package MainApp.genius;

import MainApp.util.EnvConfig;

/**
 * Genius API credentials, read from the JVM system property
 * {@code genius.apiKey}, OS environment variables ({@code GENIUS_API_KEY} /
 * {@code GENIUS_ACCESS_TOKEN}), or the project-root {@code .env} file.
 */
public final class GeniusConfig {

    private GeniusConfig() {
    }

    /** True once a real client access token has been entered. */
    public static boolean configured() {
        return !apiKey().isBlank();
    }

    public static String apiKey() {
        String value = System.getProperty("genius.apiKey");
        if (valid(value)) {
            return value.trim();
        }
        value = EnvConfig.os("GENIUS_API_KEY");
        if (valid(value)) {
            return value;
        }
        value = EnvConfig.os("GENIUS_ACCESS_TOKEN");
        if (valid(value)) {
            return value;
        }
        value = EnvConfig.dotenv("GENIUS_API_KEY");
        if (valid(value)) {
            return value;
        }
        value = EnvConfig.dotenv("GENIUS_ACCESS_TOKEN");
        return valid(value) ? value : "";
    }

    /** Where the key came from, useful for setup diagnostics. */
    public static String keySource() {
        if (valid(System.getProperty("genius.apiKey"))) {
            return "JVM property genius.apiKey";
        }
        if (valid(EnvConfig.os("GENIUS_API_KEY"))) {
            return "environment variable GENIUS_API_KEY";
        }
        if (valid(EnvConfig.os("GENIUS_ACCESS_TOKEN"))) {
            return "environment variable GENIUS_ACCESS_TOKEN";
        }
        if (valid(EnvConfig.dotenv("GENIUS_API_KEY"))) {
            return ".env (GENIUS_API_KEY)";
        }
        if (valid(EnvConfig.dotenv("GENIUS_ACCESS_TOKEN"))) {
            return ".env (GENIUS_ACCESS_TOKEN)";
        }
        return "";
    }

    /** Rejects blank values and placeholder text. */
    private static boolean valid(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        return !trimmed.equalsIgnoreCase("YOUR_GENIUS_ACCESS_TOKEN")
                && !trimmed.equalsIgnoreCase("YOUR_GENIUS_API_KEY")
                && !trimmed.startsWith("#");
    }
}
