package MainApp.tmdb;

import MainApp.util.EnvConfig;

/**
 * TMDB credentials and options, read from JVM system properties, OS
 * environment variables, or the project-root {@code .env} file.
 */
public final class TmdbConfig {

    private TmdbConfig() {
    }

    /** True once an API key or read access token is available. */
    public static boolean configured() {
        return !apiKey().isBlank();
    }

    public static String apiKey() {
        String value = System.getProperty("tmdb.apiKey");
        if (EnvConfig.present(value)) {
            return value.trim();
        }
        value = EnvConfig.os("TMDB_API_KEY");
        if (EnvConfig.present(value)) {
            return value;
        }
        value = EnvConfig.dotenv("TMDB_API_KEY");
        return EnvConfig.present(value) ? value : "";
    }

    /** Where the key came from, shown in the UI when the key is missing. */
    public static String keySource() {
        String value = System.getProperty("tmdb.apiKey");
        if (EnvConfig.present(value)) {
            return "JVM property tmdb.apiKey";
        }
        value = EnvConfig.os("TMDB_API_KEY");
        if (EnvConfig.present(value)) {
            return "environment variable TMDB_API_KEY";
        }
        value = EnvConfig.dotenv("TMDB_API_KEY");
        return EnvConfig.present(value) ? ".env (TMDB_API_KEY)" : "";
    }

    public static String language() {
        return setting("tmdb.language", "TMDB_LANGUAGE", "en-US");
    }

    public static String region() {
        return setting("tmdb.region", "TMDB_REGION", "");
    }

    public static String posterSize() {
        return setting("tmdb.posterSize", "TMDB_POSTER_SIZE", "w500");
    }

    private static String setting(String propertyKey, String environmentKey, String fallback) {
        String value = System.getProperty(propertyKey);
        if (!EnvConfig.present(value)) {
            value = EnvConfig.os(environmentKey);
        }
        if (!EnvConfig.present(value)) {
            value = EnvConfig.dotenv(environmentKey);
        }
        return EnvConfig.present(value) ? value.trim() : fallback;
    }
}
