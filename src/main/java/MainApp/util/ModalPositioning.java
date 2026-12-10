package MainApp.util;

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
}
