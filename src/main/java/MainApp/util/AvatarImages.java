package MainApp.util;

import javafx.scene.image.Image;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Loads avatar pictures from the app resources or from a legacy local upload path. */
public final class AvatarImages {

    /** Folder, relative to the project, that owns uploaded avatar pictures. */
    public static final String UPLOAD_DIR_RESOURCE = "/assets/Avatar/Users_Uploaded/";
    private static final Path SOURCE_UPLOAD_DIR = projectRoot().resolve(
            "src/main/resources/assets/Avatar/Users_Uploaded");
    private static final Path BUILD_UPLOAD_DIR = projectRoot().resolve(
            "target/classes/assets/Avatar/Users_Uploaded");
    private static final int MAX_EDGE = 1024;
    private static final int CACHE_LIMIT = 128;
    private static final Map<String, Image> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });

    private AvatarImages() {
    }

    /**
     * The project folder, found from the running classes first so uploads stay
     * inside the repository even when the app starts from another directory.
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
            var source = AvatarImages.class.getProtectionDomain().getCodeSource();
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

    private static Path legacyUploadDir() {
        return Path.of(System.getProperty("user.home"), ".guessit", "avatars");
    }

    public static Image load(String file) {
        return load(file, 0);
    }

    /**
     * @param size requested square size, or 0 for the natural size
     */
    public static Image load(String file, double size) {
        if (file == null || file.isBlank()) {
            return null;
        }
        String key = file + "@" + (int) size;
        Image cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Image image = read(file, size);
        if (image != null) {
            CACHE.put(key, image);
        }
        return image;
    }

    private static Image read(String file, double size) {
        try {
            InputStream stream;
            if (file.startsWith(UPLOAD_DIR_RESOURCE)) {
                stream = AvatarImages.class.getResourceAsStream(file);
                if (stream == null) {
                    String name = file.substring(UPLOAD_DIR_RESOURCE.length());
                    Path source = SOURCE_UPLOAD_DIR.resolve(name);
                    if (Files.isReadable(source)) {
                        stream = Files.newInputStream(source);
                    } else {
                        Path build = BUILD_UPLOAD_DIR.resolve(name);
                        if (Files.isReadable(build)) {
                            stream = Files.newInputStream(build);
                        }
                    }
                }
            } else if (file.startsWith("/assets/")) {
                stream = AvatarImages.class.getResourceAsStream(file);
            } else {
                File local = new File(file);
                stream = local.isFile() ? Files.newInputStream(local.toPath()) : null;
            }
            if (stream == null) {
                return null;
            }
            try (InputStream in = stream) {
                return size > 0 ? new Image(in, size, size, true, true)
                        : new Image(in, 0, 0, true, true);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Copies a chosen picture into the project's avatar folder and returns its resource path. */
    public static String saveUpload(int userId, File source) throws IOException {
        BufferedImage image = ImageIO.read(source);
        if (image == null) {
            throw new IOException("That file is not a picture.");
        }
        return saveUpload(userId, image);
    }

    /** Saves an already-cropped picture into the project's avatar folder. */
    public static String saveUpload(int userId, BufferedImage image) throws IOException {
        if (image == null) {
            throw new IOException("That file is not a picture.");
        }
        image = shrink(image);
        String name = "user-" + userId + "-" + System.currentTimeMillis() + ".png";
        Path source = SOURCE_UPLOAD_DIR.resolve(name);
        Path build = BUILD_UPLOAD_DIR.resolve(name);
        Files.createDirectories(source.getParent());
        Files.createDirectories(build.getParent());
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        ImageIO.write(out, "png", source.toFile());
        Files.copy(source, build, StandardCopyOption.REPLACE_EXISTING);
        return UPLOAD_DIR_RESOURCE + name;
    }

    /**
     * Copies a legacy upload from the user's home folder into the project's
     * avatar folder and returns the classpath path stored in the database.
     */
    public static String migrateUpload(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            return null;
        }
        if (storedPath.startsWith(UPLOAD_DIR_RESOURCE)) {
            return storedPath;
        }
        if (storedPath.startsWith("/assets/Avatar/")) {
            return null;
        }
        String name = fileName(storedPath);
        if (name.isEmpty()) {
            return null;
        }
        Path source = SOURCE_UPLOAD_DIR.resolve(name);
        Path build = BUILD_UPLOAD_DIR.resolve(name);
        Path legacy = null;
        try {
            Path candidate = Path.of(storedPath);
            if (Files.isRegularFile(candidate) && Files.isReadable(candidate)) {
                legacy = candidate;
            }
        } catch (InvalidPathException ignored) {
            // Fall through to the known legacy folder below.
        }
        if (legacy == null) {
            Path fallback = legacyUploadDir().resolve(name);
            if (Files.isRegularFile(fallback) && Files.isReadable(fallback)) {
                legacy = fallback;
            }
        }
        if (legacy == null && Files.isReadable(build)) {
            legacy = build;
        }
        if (legacy == null && Files.isReadable(source)) {
            legacy = source;
        }
        if (legacy == null) {
            return null;
        }
        try {
            Files.createDirectories(source.getParent());
            Files.createDirectories(build.getParent());
            if (!legacy.toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize())) {
                Files.copy(legacy, source, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.copy(source, build, StandardCopyOption.REPLACE_EXISTING);
            return UPLOAD_DIR_RESOURCE + name;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String fileName(String storedPath) {
        String normalized = storedPath.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        if (name.isBlank() || name.equals(".") || name.equals("..")) {
            return "";
        }
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Crops a square region out of the source and scales it to a crisp avatar size. */
    public static BufferedImage cropSquare(BufferedImage source, double x, double y,
                                           double size) {
        int sw = source.getWidth();
        int sh = source.getHeight();
        double crop = Math.max(1, Math.min(size, Math.min(sw, sh)));
        double cx = Math.max(0, Math.min(x, sw - crop));
        double cy = Math.max(0, Math.min(y, sh - crop));
        int sx = (int) Math.round(cx);
        int sy = (int) Math.round(cy);
        int sSize = (int) Math.round(crop);
        sSize = Math.max(1, Math.min(sSize, Math.min(sw - sx, sh - sy)));
        int output = 512;
        BufferedImage holder = new BufferedImage(sSize, sSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D hg = holder.createGraphics();
        hg.drawImage(source, 0, 0, sSize, sSize, sx, sy, sx + sSize, sy + sSize, null);
        hg.dispose();
        BufferedImage result = new BufferedImage(output, output, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(holder, 0, 0, output, output, null);
        g.dispose();
        return result;
    }

    /** Removes an uploaded picture from disk and drops its cached previews. */
    public static void deleteUpload(String file) {
        if (file == null || file.isBlank()) {
            return;
        }
        try {
            if (file.startsWith(UPLOAD_DIR_RESOURCE)) {
                String name = file.substring(UPLOAD_DIR_RESOURCE.length());
                if (!name.isBlank() && !name.contains("/") && !name.contains("\\")) {
                    Files.deleteIfExists(SOURCE_UPLOAD_DIR.resolve(name));
                    Files.deleteIfExists(BUILD_UPLOAD_DIR.resolve(name));
                }
            } else if (!file.startsWith("/assets/")) {
                Path path = Path.of(file).toAbsolutePath().normalize();
                Path legacy = legacyUploadDir().toAbsolutePath().normalize();
                if (path.startsWith(legacy)) {
                    Files.deleteIfExists(path);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Removing the database row is what matters; a stale file is harmless.
        }
        synchronized (CACHE) {
            CACHE.keySet().removeIf(key -> key.startsWith(file + "@"));
        }
    }

    private static BufferedImage shrink(BufferedImage image) {
        int max = Math.max(image.getWidth(), image.getHeight());
        if (max <= MAX_EDGE) {
            return image;
        }
        double scale = (double) MAX_EDGE / max;
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(image, 0, 0, width, height, null);
        g.dispose();
        return scaled;
    }
}
