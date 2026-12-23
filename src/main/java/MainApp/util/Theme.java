package MainApp.util;

import javafx.scene.Scene;
import javafx.scene.paint.Color;

/** Applies the reference AppTheme plus a matching scene fill (kills white flashes). */
public final class  Theme {
    public static final String CSS = "/fxml/MainApp/AppTheme.css";
    public static final Color BACKGROUND = Color.web("#0b0e12");

    private Theme() {
    }

    public static void apply(Scene scene) {
        if (scene == null) {
            return;
        }
        java.net.URL css = Theme.class.getResource(CSS);
        if (css != null) {
            String url = css.toExternalForm();
            if (!scene.getStylesheets().contains(url)) {
                scene.getStylesheets().setAll(url);
            }
        }
        PlayerTheme.apply(scene);
    }
}
