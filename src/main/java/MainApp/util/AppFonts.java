package MainApp.util;

import javafx.scene.text.Font;

import java.net.URL;

/**
 * Registers the bundled typefaces used by the sign-in / registration pages.
 *
 * <p>JavaFX CSS cannot load font files on its own, so each family is loaded
 * once from {@code /assets/fonts} before the auth scenes are styled.</p>
 */
public final class AppFonts {

    private static final String[] FILES = {
            "CantataOne-Regular.ttf",
            "Alata-Regular.ttf",
            "SourceCodePro-Regular.ttf",
            "SourceCodePro-SemiBold.ttf"
    };

    private static boolean loaded;

    private AppFonts() {
    }

    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        for (String file : FILES) {
            URL url = AppFonts.class.getResource("/assets/fonts/" + file);
            if (url != null) {
                Font.loadFont(url.toExternalForm(), 12);
            }
        }
    }
}
