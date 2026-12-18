package MainApp.util;

import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import org.kordamp.ikonli.feather.Feather;

/**
 * Adds a show/hide eye toggle to a password field.
 *
 * <p>The FXML holds a masked {@link PasswordField} and a plain
 * {@link TextField} stacked on top of each other; this helper keeps their
 * text in sync and flips which one is visible.</p>
 */
public final class PasswordVisibility {

    private PasswordVisibility() {
    }

    public static void install(PasswordField masked, TextField visible,
                               Button toggle, int iconSize) {
        if (masked == null || visible == null || toggle == null) {
            return;
        }
        visible.textProperty().bindBidirectional(masked.textProperty());
        Icons.on(toggle, Feather.EYE, iconSize);
        toggle.setTooltip(new Tooltip("Show password"));
        toggle.setOnAction(event -> toggle(masked, visible, toggle, iconSize));
    }

    private static void toggle(PasswordField masked, TextField visible,
                               Button toggle, int iconSize) {
        boolean show = !visible.isVisible();
        visible.setVisible(show);
        visible.setManaged(show);
        masked.setVisible(!show);
        masked.setManaged(!show);
        Icons.on(toggle, show ? Feather.EYE_OFF : Feather.EYE, iconSize);
        toggle.setTooltip(new Tooltip(show ? "Hide password" : "Show password"));

        TextField target = show ? visible : masked;
        target.requestFocus();
        target.positionCaret(target.getText() == null ? 0 : target.getText().length());
    }
}
