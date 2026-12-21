package MainApp.util;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;

import java.net.URL;

/** Loads the shared GuessIt flower logo for icons, window chrome and headers. */
public final class Branding {

    private static final String LOGO_PATH = "/assets/Logo/Forget-Me-Not.png";
    private static Image logo;

    private Branding() {
    }

    /** Shared logo image, decoded once at a size that stays sharp on HiDPI screens. */
    public static Image logo() {
        if (logo == null) {
            URL url = Branding.class.getResource(LOGO_PATH);
            if (url != null) {
                logo = new Image(url.toExternalForm(), 256, 256, true, true);
            }
        }
        return logo;
    }

    /** Assigns the shared logo to an FXML ImageView sized by its fitWidth/fitHeight. */
    public static void install(ImageView view) {
        if (view == null) {
            return;
        }
        Image image = logo();
        if (image != null) {
            view.setImage(image);
        }
    }

    /** Sets the OS window and taskbar icon(s) for the application stage. */
    public static void applyStageIcon(Stage stage) {
        if (stage == null) {
            return;
        }
        URL url = Branding.class.getResource(LOGO_PATH);
        if (url == null) {
            return;
        }
        String external = url.toExternalForm();
        stage.getIcons().setAll(
                new Image(external, 32, 32, true, true),
                new Image(external, 64, 64, true, true),
                new Image(external, 128, 128, true, true),
                new Image(external, 256, 256, true, true));
    }
}
