package MainApp.util;

import MainApp.controller.PlayerNotificationsPopupController;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.stage.Popup;

/** Opens the shared player notification popover next to a bell button. */
public final class NotificationPopover {

    private static final double WIDTH = 400;

    private NotificationPopover() {
    }

    public static Popup newPopup() {
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(true);
        return popup;
    }

    /**
     * Shows (or hides) the popover under {@code anchor}.
     *
     * @return null on success, or an error message the caller can display
     */
    public static String show(Popup popup, Button anchor, Runnable onChanged) {
        if (popup == null || anchor == null || anchor.getScene() == null) {
            return null;
        }
        if (popup.isShowing()) {
            popup.hide();
            return null;
        }
        try {
            FXMLLoader loader = new FXMLLoader(NotificationPopover.class
                    .getResource("/fxml/MainApp/PlayerNotificationsPopup.fxml"));
            Parent root = loader.load();
            loader.<PlayerNotificationsPopupController>getController().init(onChanged);
            // The popup is its own window: carry the active palette over.
            PlayerTheme.apply(root);
            popup.getContent().setAll(root);
            Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
            if (bounds == null) {
                return null;
            }
            // The stack pane has 12px padding so the drop shadow around the
            // background layer is not clipped by the popup window.
            popup.show(anchor, bounds.getMaxX() - WIDTH - 12, bounds.getMaxY() + 8 - 12);
            if (root.getScene() != null) {
                root.getScene().setFill(javafx.scene.paint.Color.TRANSPARENT);
                Node popupRoot = root.getScene().getRoot();
                String style = popupRoot.getStyle() == null ? "" : popupRoot.getStyle();
                popupRoot.setStyle(style + " -fx-background-color: transparent;");
            }
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }
}
