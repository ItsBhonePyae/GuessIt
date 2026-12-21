package MainApp.util;

import MainApp.admin.util.ThemeManager;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.util.List;
import java.util.prefs.Preferences;

/**
 * The four player colour themes (Calm, Energetic, Simple, Dark) and the one
 * saved in the user's preferences.
 *
 * <p>A theme is applied as looked-up colour variables on the scene root, so
 * every control whose CSS uses {@code -pt-*} follows it immediately.</p>
 */
public final class PlayerTheme {

    /**
     * One selectable palette. Colours are CSS hex strings; the semantic
     * success/error colours are part of the theme so feedback keeps its
     * meaning on light and dark backgrounds.
     */
    public record Option(String id, String name, String description,
                         String background, String backgroundAlt,
                         String surface, String surfaceAlt,
                         String primary, String primaryHover,
                         String secondary, String secondaryHover,
                         String text, String muted, String border,
                         String onPrimary, String highlight,
                         String success, String error,
                         String disabledBackground, String disabledText) {
    }

    private static final String KEY = "playerTheme";
    private static final Preferences PREFS =
            Preferences.userNodeForPackage(PlayerTheme.class);

    private static final List<Option> OPTIONS = List.of(
            // Light / Black & White
            new Option("light", "Light", "Crisp black and white",
                    "#FFFFFF", "#F4F4F4", "#FFFFFF", "#F2F2F2",
                    "#111111", "#2E2E2E", "#000000", "#262626",
                    "#111111", "#5E5E5E", "#D6D6D6", "#FFFFFF", "#111111",
                    "#1B7A3D", "#B3261E", "#E6E6E6", "#8C8C8C"),
            // Dark / Charcoal / Violet
            new Option("dark", "Dark", "Modern, elegant, focused",
                    "#212121", "#2C2C2C", "#2C2C2C", "#353535",
                    "#A3E635", "#8CCB22", "#A78BFA", "#9274E8",
                    "#E5E5E5", "#A3A3A3", "#424242", "#16210A", "#F4C96B",
                    "#7ED957", "#F08080", "#424242", "#777777")
    );

    /** The sign-in page keeps a fixed cinematic palette, independent of the player themes. */
    private static final Option LOGIN = new Option("login", "Login", "Cinema dark",
            "#212121", "#2C2C2C", "#2C2C2C", "#353535",
            "#E8E2D6", "#F4F1EA", "#9E968C", "#B0A89E",
            "#F3EFE8", "#A9A29A", "#4A4A4A", "#1A1409", "#D9B9A8",
            "#67D5C2", "#F08080", "#424242", "#777777");

    private PlayerTheme() {
    }

    public static List<Option> options() {
        return OPTIONS;
    }

    public static Option current() {
        String id = PREFS.get(KEY, "dark");
        // Old three-theme installs keep their closest match.
        if ("calm".equals(id) || "energetic".equals(id) || "simple".equals(id)) {
            id = "light";
        }
        for (Option option : OPTIONS) {
            if (option.id().equals(id)) {
                return option;
            }
        }
        return OPTIONS.get(OPTIONS.size() - 1);
    }

    /** Saves the choice and repaints the main player window. */
    public static void select(String id) {
        PREFS.put(KEY, id);
        preview(id);
    }

    /** Repaints every open player window without saving (live preview). */
    public static void preview(String id) {
        Option option = option(id);
        if (option == null) {
            return;
        }
        for (Window window : Window.getWindows()) {
            Scene scene = window.getScene();
            if (scene == null || ThemeManager.isAdminScene(scene)) {
                continue;
            }
            applyOption(scene, option);
        }
    }

    private static Option option(String id) {
        for (Option option : OPTIONS) {
            if (option.id().equals(id)) {
                return option;
            }
        }
        return null;
    }

    /** Applies the saved palette to a scene (used by every player page). */
    public static void apply(Scene scene) {
        applyOption(scene, current());
    }

    /** Modal windows keep the dark palette even while a light theme is active. */
    public static void applyDark(Scene scene) {
        applyOption(scene, darkOption());
    }

    /** Fixed palette for the sign-in page; it never follows the theme choice. */
    public static void applyLogin(Scene scene) {
        applyOption(scene, LOGIN);
    }

    /** Modal content loaded without a scene yet. */
    public static void applyDark(Parent root) {
        applyOption(root, darkOption());
    }

    private static void applyOption(Scene scene, Option option) {
        if (scene == null) {
            return;
        }
        // Transparent modal windows must keep their transparent fill, or the
        // square scene shows behind the rounded card.
        if (!(scene.getFill() instanceof Color fill) || fill.getOpacity() > 0) {
            scene.setFill(Color.web(option.background()));
        }
        applyOption(scene.getRoot(), option);
        markTheme(scene.getRoot(), option);
    }

    /**
     * Tags the scene root with the active palette so CSS can pick
     * theme-specific artwork (the "Choose a game" backdrop).
     */
    private static void markTheme(Parent root, Option option) {
        if (root == null) {
            return;
        }
        List<String> classes = root.getStyleClass();
        classes.removeAll(List.of("player-light", "player-dark"));
        classes.add("light".equals(option.id()) ? "player-light" : "player-dark");
    }

    public static void apply(Parent root) {
        Option option = current();
        applyOption(root, option);
        markTheme(root, option);
    }

    private static void applyOption(Parent root, Option option) {
        if (root == null) {
            return;
        }
        String existing = root.getStyle() == null ? "" : root.getStyle();
        if (existing.contains("-pt-bg:")) {
            existing = existing.replaceAll("-pt-[a-z0-9-]+:[^;]*;?", "").trim();
        }
        String css = css(option);
        root.setStyle(existing.isBlank() ? css : existing + " " + css);
    }

    private static Option darkOption() {
        for (Option option : OPTIONS) {
            if ("dark".equals(option.id())) {
                return option;
            }
        }
        return OPTIONS.get(OPTIONS.size() - 1);
    }

    /** The looked-up colours consumed by the player CSS. */
    public static String css(Option option) {
        return "-pt-bg: " + option.background() + ";"
                + " -pt-bg-2: " + option.backgroundAlt() + ";"
                + " -pt-menu-bg: " + ("light".equals(option.id()) ? "#FFFFFF" : option.background()) + ";"
                // The light theme's top bars are black; dark keeps its surface.
                + " -pt-topbar: " + ("light".equals(option.id()) ? "#111111" : option.surface()) + ";"
                + " -pt-surface: " + option.surface() + ";"
                + " -pt-surface-2: " + option.surfaceAlt() + ";"
                + " -pt-primary: " + option.primary() + ";"
                + " -pt-primary-hover: " + option.primaryHover() + ";"
                + " -pt-secondary: " + option.secondary() + ";"
                + " -pt-secondary-hover: " + option.secondaryHover() + ";"
                + " -pt-highlight: " + option.highlight() + ";"
                // Icon hover accent stays violet in both themes.
                + " -pt-icon-hover: " + ("light".equals(option.id()) ? "#7C3AED" : "#A78BFA") + ";"
                + " -pt-text: " + option.text() + ";"
                + " -pt-muted: " + option.muted() + ";"
                + " -pt-border: " + option.border() + ";"
                + " -pt-on-primary: " + option.onPrimary() + ";"
                + " -pt-success: " + option.success() + ";"
                + " -pt-error: " + option.error() + ";"
                + " -pt-disabled-bg: " + option.disabledBackground() + ";"
                + " -pt-disabled-text: " + option.disabledText() + ";";
    }

    /** Blends two hex colours; {@code amount} 0 keeps the first, 1 the second. */
    private static String mix(String first, String second, double amount) {        try {
            Color a = Color.web(first);
            Color b = Color.web(second);
            double t = Math.max(0, Math.min(1, amount));
            return String.format(java.util.Locale.ROOT, "#%02x%02x%02x",
                    Math.round((a.getRed() + (b.getRed() - a.getRed()) * t) * 255),
                    Math.round((a.getGreen() + (b.getGreen() - a.getGreen()) * t) * 255),
                    Math.round((a.getBlue() + (b.getBlue() - a.getBlue()) * t) * 255));
        } catch (RuntimeException e) {
            return first;
        }
    }
}
