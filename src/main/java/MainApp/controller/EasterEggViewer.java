package MainApp.controller;

import MainApp.dao.EasterEggDao;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.Theme;
import MainApp.util.Toast;
import MainApp.util.TrailerBackground;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/** Opens the Easter Egg video viewer over the current page. */
public final class EasterEggViewer {

    private static Stage openStage;

    private EasterEggViewer() {
    }

    public static void open(EasterEggDao.EasterEgg egg) {
        if (egg == null) {
            return;
        }
        if (openStage != null && openStage.isShowing()) {
            openStage.toFront();
            return;
        }
        Stage owner = Navigator.stage();
        boolean ownerWasFullScreen = owner != null && owner.isFullScreen();
        try {
            FXMLLoader loader = new FXMLLoader(
                    EasterEggViewer.class.getResource("/fxml/MainApp/EasterEggViewer.fxml"));
            Parent root = loader.load();
            EasterEggViewerController controller = loader.getController();

            Stage dialog = new Stage(StageStyle.TRANSPARENT);
            if (owner != null) {
                dialog.initOwner(owner);
            }
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle("Easter Egg");

            Scene scene = new Scene(root, 760, 670, Color.TRANSPARENT);
            Theme.apply(scene);
            String css = EasterEggViewer.class
                    .getResource("/fxml/MainApp/EasterEggViewer.css").toExternalForm();
            if (!scene.getStylesheets().contains(css)) {
                scene.getStylesheets().add(css);
            }
            scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ESCAPE) {
                    if (!controller.exitFullscreenIfActive()) {
                        dialog.close();
                    }
                    event.consume();
                    return;
                }
                if (event.getCode() == KeyCode.SPACE
                        || event.getCode() == KeyCode.LEFT
                        || event.getCode() == KeyCode.RIGHT) {
                    controller.handleShortcut(event.getCode());
                    event.consume();
                }
            });
            ModalPositioning.configureModal(dialog, scene, owner);

            controller.init(egg, dialog, ownerWasFullScreen);
            openStage = dialog;
            // Free the audio output for the clip; the backdrop resumes after.
            TrailerBackground.suspend();
            dialog.showAndWait();
        } catch (Exception e) {
            if (owner != null) {
                Toast.show(owner, "Could not open the Easter egg", Toast.Kind.ERROR);
            }
            e.printStackTrace();
        } finally {
            TrailerBackground.restore();
            openStage = null;
            // Going fullscreen in the viewer can knock the owner window out of
            // fullscreen on Windows; put the app back the way the player left it.
            if (ownerWasFullScreen && owner != null && owner.isShowing()
                    && !owner.isFullScreen()) {
                owner.setFullScreen(true);
                owner.toFront();
            }
        }
    }
}
