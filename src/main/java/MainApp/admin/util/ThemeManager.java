package MainApp.admin.util;

import javafx.scene.Scene;
import javafx.scene.Parent;

import java.util.prefs.Preferences;

/** Switches the admin console between the light and dark stylesheets. */
public final class ThemeManager {

    private static final Preferences PREFS =
            Preferences.userNodeForPackage(ThemeManager.class);
    private static final String KEY = "adminTheme";
    private static final String LIGHT = "/fxml/MainApp/AdminTheme.css";
    private static final String DARK = "/fxml/MainApp/AdminThemeDark.css";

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
        String url = stylesheetUrl();
        if (!scene.getStylesheets().contains(url)) {
            scene.getStylesheets().setAll(url);
        }
    }

    public static void apply(Parent root) {
        if (root != null) {
            root.getStylesheets().setAll(stylesheetUrl());
        }
    }

    private static String stylesheetUrl() {
        return ThemeManager.class.getResource(isDark() ? DARK : LIGHT).toExternalForm();
    }

    public static String menuLabel() {
        return isDark() ? "☀  Switch to light theme" : "☾  Switch to dark theme";
    }
}
