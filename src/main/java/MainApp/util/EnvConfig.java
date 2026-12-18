package MainApp.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads local secrets from the project-root {@code .env} file (ignored by git).
 * Real OS environment variables and JVM system properties still win over it.
 */
public final class EnvConfig {

    private static final Map<String, String> DOT_ENV = load(findDotEnv());

    private EnvConfig() {
    }

    /** JVM system property, OS environment variable, then .env, or "" if absent. */
    public static String get(String key) {
        String value = System.getProperty(key);
        if (present(value)) {
            return value.trim();
        }
        value = os(key);
        if (present(value)) {
            return value;
        }
        return dotenv(key);
    }

    /** Real OS environment variable only. */
    public static String os(String key) {
        if (key == null) {
            return "";
        }
        String value = System.getenv(key);
        return present(value) ? value.trim() : "";
    }

    /** Value from the project-root .env file only. */
    public static String dotenv(String key) {
        if (key == null) {
            return "";
        }
        String value = DOT_ENV.get(key);
        return present(value) ? value.trim() : "";
    }

    /** Where a key came from, useful for diagnostics (never returns the value). */
    public static String source(String key) {
        if (key == null) {
            return "";
        }
        if (present(System.getProperty(key))) {
            return "JVM property " + key;
        }
        if (present(os(key))) {
            return "environment variable " + key;
        }
        if (present(dotenv(key))) {
            return ".env (" + key + ")";
        }
        return "";
    }

    public static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static Map<String, String> load(Path path) {
        Map<String, String> values = new HashMap<>();
        if (path == null) {
            return values;
        }
        try (InputStream in = Files.newInputStream(path);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                    line = line.substring(1);
                }
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("export ")) {
                    line = line.substring(7).trim();
                }
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = line.substring(0, equals).trim();
                String value = line.substring(equals + 1).trim();
                boolean quoted = value.length() >= 2
                        && ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'")));
                if (quoted) {
                    value = value.substring(1, value.length() - 1);
                } else {
                    int comment = value.indexOf(" #");
                    if (comment >= 0) {
                        value = value.substring(0, comment).trim();
                    }
                }
                values.put(key, value);
            }
        } catch (IOException ignored) {
            // A missing or unreadable .env simply means no local overrides.
        }
        return values;
    }

    private static Path findDotEnv() {
        for (Path start : new Path[]{workingDir(), codeLocation()}) {
            if (start == null) {
                continue;
            }
            Path current = start;
            for (int depth = 0; current != null && depth < 12; depth++) {
                Path candidate = current.resolve(".env");
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
                current = current.getParent();
            }
        }
        return null;
    }

    private static Path workingDir() {
        try {
            return Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Path codeLocation() {
        try {
            var source = EnvConfig.class.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null) {
                return null;
            }
            return Path.of(source.getLocation().toURI()).toAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }
}
