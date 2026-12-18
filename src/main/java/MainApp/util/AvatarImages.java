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
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Loads avatar pictures from the app resources or from the user's avatar folder. */
public final class AvatarImages {

    private static final int MAX_EDGE = 1024;
    private static final Map<String, Image> CACHE = new HashMap<>();

    private AvatarImages() {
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
            if (file.startsWith("/")) {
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

    /** Copies a chosen picture into the account's avatar folder and returns its path. */
    public static String saveUpload(int userId, File source) throws IOException {
        BufferedImage image = ImageIO.read(source);
        if (image == null) {
            throw new IOException("That file is not a picture.");
        }
        image = shrink(image);
        Path dir = uploadDir();
        Files.createDirectories(dir);
        String name = "user-" + userId + "-" + System.currentTimeMillis() + ".png";
        Path target = dir.resolve(name);
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        ImageIO.write(out, "png", target.toFile());
        return target.toAbsolutePath().toString();
    }

    public static Path uploadDir() {
        return Path.of(System.getProperty("user.home"), ".guessit", "avatars");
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
