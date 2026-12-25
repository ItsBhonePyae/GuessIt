package MainApp.tmdb;

import javafx.scene.image.Image;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Stores TMDB posters in the project resource folder so the app keeps showing
 * them offline: {@code src/main/resources/assets/TMDB movie posters} plus the
 * matching {@code target/classes} copy used while the app runs.
 */
public final class PosterStore {

    public static final String RESOURCE_DIR = "/assets/TMDB movie posters/";
    /** Saved posters are split by content type. */
    public static final String MOVIE_DIR = RESOURCE_DIR + "movies/";
    public static final String SONG_DIR = RESOURCE_DIR + "songs/";
    public static final String CELEBRITY_DIR = RESOURCE_DIR + "celebrities/";
    /** Admin-uploaded movie/song posters; these outrank TMDB artwork. */
    public static final String UPLOADS_DIR = RESOURCE_DIR + "uploads/";
    private static final Path SOURCE = projectRoot().resolve(
            "src/main/resources/assets/TMDB movie posters");
    private static final Path BUILD = projectRoot().resolve(
            "target/classes/assets/TMDB movie posters");
    private static final int UPLOAD_MAX_WIDTH = 600;
    private static final int UPLOAD_MAX_HEIGHT = 900;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final int CACHE_LIMIT = 160;
    private static final Map<String, Image> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(96, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });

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
        Path build = BUILD.resolve("movies").resolve(name);
        if (Files.isReadable(build)) {
            return MOVIE_DIR + name;
        }
        Path source = SOURCE.resolve("movies").resolve(name);
        if (Files.isReadable(source)) {
            copy(source, build);
            return MOVIE_DIR + name;
        }
        byte[] bytes = TmdbClient.poster(movie.posterPath());
        Files.createDirectories(source.getParent());
        Files.write(source, bytes);
        copy(source, build);
        CACHE.remove(MOVIE_DIR + name);
        return MOVIE_DIR + name;
    }

    /**
     * Downloads song artwork from an image URL (once) and returns its resource
     * path, using the same folder and cache as the movie posters.
     */
    public static String downloadArt(String imageUrl, String title, long songId)
            throws IOException {
        if (imageUrl == null || imageUrl.isBlank()) {
            return null;
        }
        String name = artFileName(title, songId, imageUrl);
        Path build = BUILD.resolve("songs").resolve(name);
        if (Files.isReadable(build)) {
            return SONG_DIR + name;
        }
        Path source = SOURCE.resolve("songs").resolve(name);
        if (Files.isReadable(source)) {
            copy(source, build);
            return SONG_DIR + name;
        }
        byte[] bytes = fetch(imageUrl);
        Files.createDirectories(source.getParent());
        Files.write(source, bytes);
        copy(source, build);
        CACHE.remove(SONG_DIR + name);
        return SONG_DIR + name;
    }

    /**
     * Downloads a celebrity's Wikidata/Wikimedia poster (once) into the same
     * {@code celebrities/} folder used by manually uploaded posters.
     */
    public static String downloadCelebrity(String imageUrl, String title, String wikidataId)
            throws IOException {
        if (imageUrl == null || imageUrl.isBlank()) {
            return null;
        }
        String name = celebrityFileName(title, wikidataId, imageUrl);
        String reused = reuseCelebrityFile(name);
        if (reused != null) {
            return reused;
        }
        return writeCelebrityFile(name, fetch(imageUrl));
    }

    /**
     * Saves already-fetched celebrity poster bytes (usually the thumbnail the
     * dialog preview loaded) without hitting Wikimedia Commons a second time.
     */
    public static String saveCelebrityBytes(byte[] bytes, String imageUrl, String title,
                                             String wikidataId) throws IOException {
        if (imageUrl == null || imageUrl.isBlank()) {
            return null;
        }
        String name = celebrityFileName(title, wikidataId, imageUrl);
        String reused = reuseCelebrityFile(name);
        if (reused != null) {
            return reused;
        }
        if (bytes == null || bytes.length == 0) {
            throw new IOException("Poster download failed.");
        }
        return writeCelebrityFile(name, bytes);
    }

    private static String reuseCelebrityFile(String name) throws IOException {
        Path build = BUILD.resolve("celebrities").resolve(name);
        if (Files.isReadable(build)) {
            return CELEBRITY_DIR + name;
        }
        Path source = SOURCE.resolve("celebrities").resolve(name);
        if (Files.isReadable(source)) {
            copy(source, build);
            return CELEBRITY_DIR + name;
        }
        return null;
    }

    private static String writeCelebrityFile(String name, byte[] bytes) throws IOException {
        Path source = SOURCE.resolve("celebrities").resolve(name);
        Path build = BUILD.resolve("celebrities").resolve(name);
        Files.createDirectories(source.getParent());
        Files.write(source, bytes);
        copy(source, build);
        CACHE.remove(CELEBRITY_DIR + name);
        return CELEBRITY_DIR + name;
    }

    /** "Tom Hanks" -> "tom-hanks-Q2263.jpg" */
    static String celebrityFileName(String title, String wikidataId, String imageUrl) {
        String slug = slug(title);
        if (slug.isBlank()) {
            slug = "celebrity";
        }
        String id = wikidataId == null ? "" : wikidataId.replaceAll("[^A-Za-z0-9_-]", "");
        if (id.isBlank()) {
            id = Integer.toHexString(String.valueOf(imageUrl).hashCode());
        }
        return slug + "-" + id + "." + imageExtension(imageUrl);
    }

    /** Copies a manually chosen celebrity poster into the project's poster folder as PNG. */
    public static String saveUpload(File source, String title) throws IOException {
        return saveUpload(source, title, "celebrity");
    }

    /**
     * Copies an admin-chosen poster as PNG, grouped by content type. Movie and
     * song uploads live in {@code uploads/} so they can be recognized as manual
     * artwork and always take priority over TMDB posters.
     */
    public static String saveUpload(File source, String title, String contentType)
            throws IOException {
        if (source == null || !source.isFile()) {
            throw new IOException("Choose a poster image.");
        }
        BufferedImage image = ImageIO.read(source);
        if (image == null) {
            throw new IOException("That file is not a supported image.");
        }
        // Posters are only shown in the small admin cards / profile artwork.
        // Shrinking a huge camera image before PNG encoding keeps saving fast
        // and avoids holding a full-resolution bitmap plus its PNG buffer.
        image = fitPosterSize(image);
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        String relativeFolder;
        String resourcePrefix;
        String fallbackSlug;
        switch (type) {
            case "movie" -> {
                relativeFolder = "uploads/movies";
                resourcePrefix = UPLOADS_DIR + "movies/";
                fallbackSlug = "movie";
            }
            case "song" -> {
                relativeFolder = "uploads/songs";
                resourcePrefix = UPLOADS_DIR + "songs/";
                fallbackSlug = "song";
            }
            case "celebrity" -> {
                relativeFolder = "celebrities";
                resourcePrefix = CELEBRITY_DIR;
                fallbackSlug = "celebrity";
            }
            case "ester_egg", "easter_egg", "ester egg", "easter egg" -> {
                relativeFolder = "uploads/easter_eggs";
                resourcePrefix = UPLOADS_DIR + "easter_eggs/";
                fallbackSlug = "easter-egg";
            }
            default -> throw new IOException("Poster upload is not supported for this asset type.");
        }
        String slug = slug(title);
        if (slug.isBlank()) {
            slug = fallbackSlug;
        }
        String base = slug + "-" + System.currentTimeMillis();
        String name = base + ".png";
        Path sourceDir = SOURCE.resolve(relativeFolder);
        int suffix = 2;
        while (Files.exists(sourceDir.resolve(name))) {
            name = base + "-" + (suffix++) + ".png";
        }
        Path sourcePath = sourceDir.resolve(name);
        Path buildPath = BUILD.resolve(relativeFolder).resolve(name);
        Files.createDirectories(sourcePath.getParent());
        if (!ImageIO.write(image, "png", sourcePath.toFile())) {
            throw new IOException("Could not save the poster image.");
        }
        copy(sourcePath, buildPath);
        CACHE.remove(resourcePrefix + name);
        return resourcePrefix + name;
    }

    /** True when the poster was uploaded by an admin rather than fetched from TMDB. */
    public static boolean isAdminUploaded(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            return false;
        }
        return resourcePath.startsWith(UPLOADS_DIR)
                || resourcePath.startsWith(CELEBRITY_DIR);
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
        String name = resourcePath.startsWith(RESOURCE_DIR)
                ? resourcePath.substring(RESOURCE_DIR.length())
                : resourcePath;
        File build = BUILD.resolve(name).toFile();
        if (build.isFile()) {
            return build;
        }
        File source = SOURCE.resolve(name).toFile();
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
        String slug = slug(title);
        if (slug.isBlank()) {
            slug = "movie";
        }
        return slug + "-" + movie.id() + ".jpg";
    }

    /** "Blinding Lights" -> "blinding-lights-song-1234.jpg" */
    static String artFileName(String title, long songId, String imageUrl) {
        String slug = slug(title);
        if (slug.isBlank()) {
            slug = "song";
        }
        return slug + "-song-" + songId + "." + imageExtension(imageUrl);
    }

    private static String slug(String title) {
        String slug = title == null ? "" : title.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.length() > 70) {
            slug = slug.substring(0, 70).replaceAll("-+$", "");
        }
        return slug;
    }

    private static String imageExtension(String imageUrl) {
        String path = imageUrl;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        int dot = path.lastIndexOf('.');
        if (dot >= 0) {
            String extension = path.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (extension.matches("jpe?g|png|gif")) {
                return extension.equals("jpeg") ? "jpg" : extension;
            }
        }
        return "jpg";
    }

    private static BufferedImage fitPosterSize(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return image;
        }
        double scale = Math.min(1.0, Math.min(
                UPLOAD_MAX_WIDTH / (double) width,
                UPLOAD_MAX_HEIGHT / (double) height));
        if (scale >= 1.0) {
            return image;
        }
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        int type = image.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage scaled = new BufferedImage(targetWidth, targetHeight, type);
        java.awt.Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING,
                    java.awt.RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, targetWidth, targetHeight, null);
        } finally {
            g.dispose();
        }
        return scaled;
    }

    private static byte[] fetch(String imageUrl) throws IOException {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(imageUrl))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "GuessIt/1.0")
                    .GET()
                    .build();
            HttpResponse<byte[]> response = HTTP.send(request,
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("Artwork download failed (HTTP "
                        + response.statusCode() + ").");
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Artwork download was interrupted.", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("The artwork address is not valid.", e);
        }
    }
}
