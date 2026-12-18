package MainApp.util;

import javafx.scene.CacheHint;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/** Positions modal stages at the center of their owner window. */
public final class ModalPositioning {

    private ModalPositioning() {
    }

    public static void centerOnOwner(Stage dialog, Window owner) {
        dialog.sizeToScene();
        if (owner == null || !owner.isShowing()) {
            dialog.centerOnScreen();
            return;
        }

        dialog.setX(owner.getX() + (owner.getWidth() - dialog.getWidth()) / 2);
        dialog.setY(owner.getY() + (owner.getHeight() - dialog.getHeight()) / 2);
    }

    public static void blurOwnerUntilHidden(Stage dialog, Window owner) {
        Parent ownerRoot = owner == null || owner.getScene() == null
                ? null : owner.getScene().getRoot();
        if (ownerRoot == null) {
            return;
        }

        Effect previousEffect = ownerRoot.getEffect();
        boolean previousCache = ownerRoot.isCache();
        CacheHint previousCacheHint = ownerRoot.getCacheHint();
        GaussianBlur blur = new GaussianBlur(9);
        ownerRoot.setEffect(blur);
        // Cache the blurred page so scrolling inside the modal stays smooth.
        ownerRoot.setCache(true);
        ownerRoot.setCacheHint(CacheHint.SPEED);

        // A blur fades to transparent at the window edges. If the scene fill
        // stays white, that rim glows around the modal, so match the fill to
        // the owner's own background while the dialog is open.
        Scene ownerScene = ownerRoot.getScene();
        Paint previousFill = ownerScene.getFill();
        Paint blurFill = ownerBackground(ownerRoot);
        if (blurFill != null) {
            ownerScene.setFill(blurFill);
        }

        dialog.setOnHidden(event -> {
            if (ownerRoot.getEffect() == blur) {
                ownerRoot.setEffect(previousEffect);
                ownerRoot.setCache(previousCache);
                ownerRoot.setCacheHint(previousCacheHint);
            }
            if (blurFill != null && ownerScene.getFill() == blurFill) {
                ownerScene.setFill(previousFill);
            }
        });
    }

    /** The color behind the owner content, or null when it cannot be read. */
    private static Paint ownerBackground(Parent ownerRoot) {
        if (ownerRoot instanceof Region region) {
            Background background = region.getBackground();
            if (background != null && !background.getFills().isEmpty()) {
                Paint fill = background.getFills().get(0).getFill();
                if (fill instanceof Color color && color.getOpacity() > 0.9) {
                    return color;
                }
            }
        }
        return null;
    }

    /** Applies the transparent centered card and blurred-owner behavior to a modal stage. */
    public static void configureModal(Stage dialog, Scene scene, Window owner) {
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.setResizable(false);
        blurOwnerUntilHidden(dialog, owner);
        dialog.setOnShown(event -> centerOnOwner(dialog, owner));
    }

    /** Applies the shared dark, rounded style and backdrop behavior to a JavaFX dialog. */
    public static void configureDialog(Dialog<?> dialog, Window owner) {
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        dialog.initStyle(StageStyle.TRANSPARENT);

        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("guessit-dialog-pane");
        String theme = Theme.class.getResource(Theme.CSS).toExternalForm();
        if (!pane.getStylesheets().contains(theme)) {
            pane.getStylesheets().add(theme);
        }
        dialog.setOnShown(event -> {
            Window window = pane.getScene() == null ? null : pane.getScene().getWindow();
            if (window instanceof Stage stage) {
                if (stage.getScene() != null) {
                    stage.getScene().setFill(Color.TRANSPARENT);
                }
                blurOwnerUntilHidden(stage, owner);
                centerOnOwner(stage, owner);
            }
        });
    }

    /** Finds the focused application window for alerts opened without an explicit owner. */
    public static Window focusedOwner() {
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && window.isFocused()) {
                return window;
            }
        }
        return null;
    }
}
