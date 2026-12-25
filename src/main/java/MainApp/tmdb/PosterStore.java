package MainApp.tmdb;

import javafx.scene.image.Image;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Stores TMDB posters in the project resource folder so the app keeps showing
 * them offline: {@code src/main/resources/assets/TMDB movie posters} plus the
 * matching {@code target/classes} copy used while the app runs.
 */
public final class PosterStore {

    public static final String RESOURCE_DIR = "/assets/TMDB movie posters/";
    private static final Path SOURCE = projectRoot().resolve(
            "src/main/resources/assets/TMDB movie posters");
    private static final Path BUILD = projectRoot().resolve(
            "target/classes/assets/TMDB movie posters");

    // Same storage for celebrity photos (TMDB person images).
    public static final String CELEB_RESOURCE_DIR = "/assets/TMDB celebrity photos/";
    private static final Path CELEB_SOURCE = projectRoot().resolve(
            "src/main/resources/assets/TMDB celebrity photos");
    private static final Path CELEB_BUILD = projectRoot().resolve(
            "target/classes/assets/TMDB celebrity photos");

    private static final Map<String, Image> CACHE = new HashMap<>();

    private PosterStore() {
    }

    /**
     * The project folder. Found from the running classes (target/classes)
     * first, so downloads stay inside the repository even when the JVM starts
     * in another directory; falls back to walking up from the working dir.
     */
    private static Path projectRoot() {
        Path code = codeLocation();
        for (Path candidate : new Path[]{code, workingDir()}) {
            Path found = walkUp(candidate);
            if (found != null) {
                return found;
            }
        }
        return code != null && code.getParent() != null && code.getParent().getParent() != null
                ? code.getParent().getParent()
                : workingDir();
    }

    private static Path codeLocation() {
        try {
            var source = PosterStore.class.getProtectionDomain().getCodeSource();
            if (source == null) {
                return null;
            }
            return Path.of(source.getLocation().toURI()).toAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    private static Path workingDir() {
        try {
            return Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        } catch (RuntimeException e) {
            return Path.of(".").toAbsolutePath();
        }
    }

    /** Nearest folder that holds src/main/resources/assets. */
    private static Path walkUp(Path start) {
        if (start == null) {
            return null;
        }
        for (Path current = start; current != null; current = current.getParent()) {
            if (Files.isDirectory(current.resolve("src/main/resources/assets"))) {
                return current;
            }
        }
        return null;
    }

    /**
     * Downloads the poster of a TMDB movie (once) and returns its resource
     * path, e.g. {@code /assets/TMDB movie posters/the-batman-414906.jpg}.
     */
    public static String download(TmdbMovie movie) throws IOException {
        String name = fileName(movie);
        Path build = BUILD.resolve(name);
        if (Files.isReadable(build)) {
            return RESOURCE_DIR + name;
        }
        Path source = SOURCE.resolve(name);
        if (Files.isReadable(source)) {
            copy(source, build);
            return RESOURCE_DIR + name;
        }
        byte[] bytes = TmdbClient.poster(movie.posterPath());
        Files.createDirectories(SOURCE);
        Files.write(source, bytes);
        copy(source, build);
        CACHE.remove(RESOURCE_DIR + name);
        return RESOURCE_DIR + name;
    }

    /**
     * Downloads the profile photo of a TMDB celebrity (once) and returns its
     * resource path, e.g. {@code /assets/TMDB celebrity photos/zendaya-505710.jpg}.
     */
    public static String download(TmdbCelebrity celebrity) throws IOException {
        String name = fileName(celebrity);
        Path build = CELEB_BUILD.resolve(name);
        if (Files.isReadable(build)) {
            return CELEB_RESOURCE_DIR + name;
        }
        Path source = CELEB_SOURCE.resolve(name);
        if (Files.isReadable(source)) {
            copy(source, build);
            return CELEB_RESOURCE_DIR + name;
        }
        byte[] bytes = TmdbClient.imageBytes(TmdbConfig.posterSize(), celebrity.posterPath());
        Files.createDirectories(CELEB_SOURCE);
        Files.write(source, bytes);
        copy(source, build);
        CACHE.remove(CELEB_RESOURCE_DIR + name);
        return CELEB_RESOURCE_DIR + name;
    }

    /** True when the poster for this movie is already downloaded. */
    public static boolean exists(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            return false;
        }
        return localFile(resourcePath) != null;
    }

    /** Poster image scaled to {@code width} (keeps the 2:3 ratio), or null. */
    public static Image load(String resourcePath, double width) {
        if (resourcePath == null || resourcePath.isBlank()) {
            return null;
        }
        String key = resourcePath + "@" + (int) width;
        Image cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Image image = null;
        try (InputStream in = open(resourcePath)) {
            if (in != null) {
                image = width > 0
                        ? new Image(in, width, 0, true, true)
                        : new Image(in, 0, 0, true, true);
            }
        } catch (IOException | RuntimeException ignored) {
            image = null;
        }
        if (image != null) {
            CACHE.put(key, image);
        }
        return image;
    }

    /** Poster as a local file, useful for tooltips and error messages. */
    public static File localFile(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            return null;
        }
        // Celebrity photos live in their own folder, so they need their own
        // base directories; otherwise the path was resolved as if it were a
        // movie poster and never found (history showed no celebrity image).
        String name = resourcePath;
        Path buildDir = BUILD;
        Path sourceDir = SOURCE;
        if (resourcePath.startsWith(RESOURCE_DIR)) {
            name = resourcePath.substring(RESOURCE_DIR.length());
        } else if (resourcePath.startsWith(CELEB_RESOURCE_DIR)) {
            name = resourcePath.substring(CELEB_RESOURCE_DIR.length());
            buildDir = CELEB_BUILD;
            sourceDir = CELEB_SOURCE;
        }
        File build = buildDir.resolve(name).toFile();
        if (build.isFile()) {
            return build;
        }
        File source = sourceDir.resolve(name).toFile();
        return source.isFile() ? source : null;
    }

    public static Path sourceDir() {
        return SOURCE;
    }

    private static InputStream open(String resourcePath) throws IOException {
        InputStream stream = PosterStore.class.getResourceAsStream(resourcePath);
        if (stream != null) {
            return stream;
        }
        File file = localFile(resourcePath);
        return file == null ? null : Files.newInputStream(file.toPath());
    }

    private static void copy(Path from, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        Files.copy(from, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** "The Batman" -> "the-batman-414906.jpg" */
    static String fileName(TmdbMovie movie) {
        String title = movie.title() == null || movie.title().isBlank()
                ? (movie.originalTitle() == null ? "movie" : movie.originalTitle())
                : movie.title();
        String slug = title.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isBlank()) {
            slug = "movie";
        }
        if (slug.length() > 70) {
            slug = slug.substring(0, 70).replaceAll("-+$", "");
        }
        return slug + "-" + movie.id() + ".jpg";
    }

    /** "Zendaya" -> "zendaya-505710.jpg" */
    static String fileName(TmdbCelebrity celebrity) {
        String name = celebrity.name() == null || celebrity.name().isBlank()
                ? "celebrity" : celebrity.name();
        String slug = name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isBlank()) {
            slug = "celebrity";
        }
        if (slug.length() > 70) {
            slug = slug.substring(0, 70).replaceAll("-+$", "");
        }
        return slug + "-" + celebrity.id() + ".jpg";
    }
}
