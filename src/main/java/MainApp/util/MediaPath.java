package MainApp.util;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

/** Converts the DB's /assets/... paths into real files on disk or the classpath. */
public final class MediaPath {
    private MediaPath() {
    }

    public static Path resolve(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return Path.of("");
        }
        Path direct = Path.of(filePath);
        if (Files.exists(direct)) {
            return direct;
        }
        String resource = filePath.startsWith("/") ? filePath : "/" + filePath;
        URL url = MediaPath.class.getResource(resource);
        if (url != null) {
            try {
                return Path.of(url.toURI());
            } catch (Exception ignored) {
                // fall through to source tree
            }
        }
        return Path.of("src/main/resources", resource.substring(1));
    }
}
