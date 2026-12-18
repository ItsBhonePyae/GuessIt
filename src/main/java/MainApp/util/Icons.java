package MainApp.util;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Creates the Feather glyphs used by the admin UI.
 *
 * <p>Icons are wired up in the controllers instead of the FXML so the views
 * stay plain JavaFX and can be opened in Scene Builder.</p>
 */
public final class Icons {

    private Icons() {
    }

    public static FontIcon of(Feather icon, int size) {
        FontIcon glyph = new FontIcon(icon);
        glyph.setIconSize(size);
        return glyph;
    }

    public static void on(Button button, Feather icon, int size) {
        if (button != null) {
            button.setGraphic(of(icon, size));
        }
    }

    public static void on(Label label, Feather icon, int size) {
        if (label != null) {
            label.setGraphic(of(icon, size));
        }
    }
}
