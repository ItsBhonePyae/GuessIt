package MainApp.controller;

import MainApp.util.Navigator;
import javafx.event.EventHandler;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;

/**
 * Shows the profile viewer as a modal overlay inside the current page.
 *
 * <p>An in-scene overlay instead of a second Stage: it avoids the nested
 * event loop, the owner blur over a live trailer and the popup/event-grab
 * interactions that made the separate modal window freeze.</p>
 */
final class ProfileViewDialog {

    private static StackPane overlay;
    private static PlayerProfileController controller;
    private static EventHandler<KeyEvent> escapeHandler;

    private ProfileViewDialog() {
    }

    static void show() {
        if (overlay != null) {
            if (overlay.getScene() != null) {
                return;
            }
            // The page that hosted it was swapped away.
            Scene oldScene = Navigator.stage() == null ? null : Navigator.stage().getScene();
            if (oldScene != null && escapeHandler != null) {
                oldScene.removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
            }
            escapeHandler = null;
            overlay = null;
            controller = null;
        }
        Scene scene = Navigator.stage() == null ? null : Navigator.stage().getScene();
        if (scene == null || !(scene.getRoot() instanceof Pane root)) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(ProfileViewDialog.class
                    .getResource("/fxml/MainApp/PlayerProfile.fxml"));
            Parent content = loader.load();
            PlayerProfileController view = loader.getController();
            StackPane host = new StackPane(content);
            host.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

            overlay = host;
            controller = view;
            view.setOnClose(ProfileViewDialog::hide);
            content.setOnMouseClicked(event -> {
                if (event.getTarget() == content) {
                    hide();
                }
            });
            escapeHandler = event -> {
                if (event.getCode() == KeyCode.ESCAPE) {
                    hide();
                }
            };
            scene.addEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
            root.getChildren().add(host);
            view.playIntro();
        } catch (Exception e) {
            throw new IllegalStateException("Could not open your profile.", e);
        }
    }

    private static void hide() {
        StackPane host = overlay;
        PlayerProfileController view = controller;
        overlay = null;
        controller = null;
        if (view != null) {
            view.dispose();
        }
        if (host == null) {
            return;
        }
        if (host.getScene() != null && escapeHandler != null) {
            host.getScene().removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
        }
        escapeHandler = null;
        if (host.getParent() instanceof Pane parent) {
            parent.getChildren().remove(host);
        }
    }
}
