package MainApp.util;

import javafx.scene.Parent;
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
import javafx.stage.Stage;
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
        GaussianBlur blur = new GaussianBlur(9);
        ownerRoot.setEffect(blur);
        dialog.setOnHidden(event -> {
            if (ownerRoot.getEffect() == blur) {
                ownerRoot.setEffect(previousEffect);
            }
        });
    }
}
