package local_test_files.Admin_Test.util;

import javafx.scene.Scene;

import java.util.prefs.Preferences;

/** Switches the admin console between the light and dark stylesheets. */
public final class ThemeManager {

    private static final Preferences PREFS =
            Preferences.userNodeForPackage(ThemeManager.class);
    private static final String KEY = "adminTheme";
    private static final String LIGHT = "/fxml/admin/admin.css";
    private static final String DARK = "/fxml/admin/admin-dark.css";

    private ThemeManager() {
    }

    public static boolean isDark() {
        return !"light".equals(PREFS.get(KEY, "dark"));
    }

    public static void toggle() {
        PREFS.put(KEY, isDark() ? "light" : "dark");
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // Theme choice is cosmetic; a failed flush must not break the app.
        }
    }

    /** Applies the selected theme to a scene (safe to call repeatedly). */
    public static void apply(Scene scene) {
        if (scene == null) {
            return;
        }
        String url = ThemeManager.class.getResource(isDark() ? DARK : LIGHT).toExternalForm();
        if (!scene.getStylesheets().contains(url)) {
            scene.getStylesheets().setAll(url);
        }
    }

    public static String menuLabel() {
        return isDark() ? "☀  Switch to light theme" : "☾  Switch to dark theme";
    }
}
