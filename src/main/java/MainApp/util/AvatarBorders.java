package MainApp.util;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;

import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.prefs.Preferences;

/**
 * Avatar borders reserved for level rewards. The remaining artwork in
 * {@code /assets/Avatar Border} stays untouched for the future coin shop.
 */
public final class AvatarBorders {

    /**
     * {@code overlayScale} is the border-art diameter relative to the avatar
     * diameter, calibrated per artwork so the ring's inner opening hugs the
     * avatar edge on every display size.
     */
    public record Border(String id, String name, String resource, int unlockLevel,
                         double overlayScale) {
    }

    public static final String NONE_ID = "none";

    public static final List<Border> LEVEL_REWARDS = List.of(
            new Border("cinema-gold", "Cinema Gold",
                    "/assets/Avatar Border/Gemini_Generated_Image_f08346f1706343f4.png", 50, 1.48),
            new Border("royal-crown", "Royal Crown",
                    "/assets/Avatar Border/Gemini_Generated_Image_ab95121abb325e91.png", 100, 1.80),
            new Border("crowned-cat", "Crowned Cat",
                    "/assets/Avatar Border/Gemini_Generated_Image_b480ca898a6e1cf5(2).png", 150, 1.80)
    );

    private static final String KEY = "profileAvatarBorder.";
    private static final String CLAIM_KEY = "profileAvatarBorderClaimed.";
    private static final Preferences PREFS =
            Preferences.userNodeForPackage(AvatarBorders.class);
    private static final Map<String, Image> IMAGE_CACHE = new ConcurrentHashMap<>();

    private AvatarBorders() {
    }

    public static List<Border> owned(int level) {
        return LEVEL_REWARDS.stream()
                .filter(border -> level >= border.unlockLevel())
                .toList();
    }

    public static Border find(String id) {
        if (id == null) {
            return null;
        }
        for (Border border : LEVEL_REWARDS) {
            if (border.id().equals(id)) {
                return border;
            }
        }
        return null;
    }

    public static boolean isOwned(Border border, int level) {
        return border != null && level >= border.unlockLevel();
    }

    /** The border currently worn by this account, or null for none/locked. */
    public static Border selected(int userId, int level) {
        Border border = find(savedId(userId));
        return isOwned(border, level) ? border : null;
    }

    /** Raw saved selection id, including {@link #NONE_ID}. */
    public static String selectedId(int userId) {
        return savedId(userId);
    }

    /** True once this account has claimed the reward border. */
    public static boolean isClaimed(int userId, Border border) {
        return userId > 0 && border != null
                && PREFS.getBoolean(CLAIM_KEY + userId + "." + border.id(), false);
    }

    /** Marks the reward border as claimed for this account (claim is one-time). */
    public static void markClaimed(int userId, Border border) {
        if (userId <= 0 || border == null) {
            return;
        }
        PREFS.putBoolean(CLAIM_KEY + userId + "." + border.id(), true);
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // The in-memory claim still holds for this session.
        }
    }

    public static void select(int userId, String id) {
        String value = find(id) == null ? NONE_ID : id;
        PREFS.put(KEY + userId, value);
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // The in-memory choice still applies for this run.
        }
    }

    private static String savedId(int userId) {
        return PREFS.get(KEY + userId, NONE_ID);
    }

    /** Decoded border art scaled to the requested display size, or null if missing. */
    public static Image image(Border border, double size) {
        if (border == null) {
            return null;
        }
        int target = (int) Math.max(1, Math.round(size * 2));
        String key = border.id() + "@" + target;
        Image cached = IMAGE_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        URL url = AvatarBorders.class.getResource(border.resource());
        if (url == null) {
            return null;
        }
        Image image = new Image(url.toExternalForm(), target, target, true, true);
        if (image.getWidth() <= 0) {
            return null;
        }
        Image previous = IMAGE_CACHE.putIfAbsent(key, image);
        return previous != null ? previous : image;
    }

    /**
     * Draws (or clears) the border overlay on an avatar StackPane. The regular
     * photo/initial stays underneath; the border is mouse-transparent.
     */
    public static void applyToAvatar(StackPane avatar, Border border, double avatarSize) {
        if (avatar == null) {
            return;
        }
        avatar.getChildren().removeIf(AvatarBorders::isOverlay);
        if (border == null) {
            return;
        }
        double edge = avatarSize * border.overlayScale();
        Image image = image(border, edge);
        if (image == null) {
            return;
        }
        ImageView view = new ImageView(image);
        view.setFitWidth(edge);
        view.setFitHeight(edge);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setMouseTransparent(true);
        view.getStyleClass().add("avatar-border-overlay");
        StackPane.setAlignment(view, Pos.CENTER);
        avatar.getChildren().add(view);
    }

    private static boolean isOverlay(Node node) {
        return node instanceof ImageView
                && node.getStyleClass().contains("avatar-border-overlay");
    }
}
