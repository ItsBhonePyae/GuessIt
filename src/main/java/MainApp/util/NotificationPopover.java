package MainApp.util;

import MainApp.controller.PlayerNotificationsPopupController;
import javafx.beans.InvalidationListener;
import javafx.event.EventHandler;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * Opens the shared player notification popover next to a bell button.
 *
 * <p>The popover is rendered inside the page's own scene instead of a
 * separate transparent {@code Popup} window, so its labels get the same
 * opaque-surface (ClearType/LCD) text rendering as the rest of the UI and
 * stay crisp on Windows.</p>
 */
public final class NotificationPopover {

    private static final double WIDTH = 400;

    private final Parent ownerRoot;
    private final InvalidationListener resizeListener = obs -> reposition();

    private Pane host;
    private Node content;
    private Button anchor;
    private Scene dismissScene;
    private EventHandler<MouseEvent> pressFilter;
    private EventHandler<KeyEvent> keyFilter;

    public NotificationPopover(Parent ownerRoot) {
        this.ownerRoot = ownerRoot;
    }

    public boolean isShowing() {
        return content != null && content.getParent() != null;
    }

    /** The loaded popover root once shown, or {@code null}. */
    public Node content() {
        return content;
    }

    /**
     * Shows the popover under {@code anchor}.
     *
     * @return null on success, or an error message the caller can display
     */
    public String show(Button anchor, Runnable onChanged) {
        if (anchor == null || anchor.getScene() == null) {
            return null;
        }
        if (isShowing()) {
            return null;
        }
        try {
            FXMLLoader loader = new FXMLLoader(NotificationPopover.class
                    .getResource("/fxml/MainApp/PlayerNotificationsPopup.fxml"));
            Parent root = loader.load();
            loader.<PlayerNotificationsPopupController>getController().init(onChanged, this::hide);
            // Carry the active palette over (the popover is part of the page).
            PlayerTheme.apply(root);

            Pane overlay = overlayHost(anchor.getScene());
            if (overlay == null) {
                return "Notifications are unavailable right now.";
            }
            // Keep the popover at its preferred size inside the root StackPane.
            if (root instanceof Region rootRegion) {
                rootRegion.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
                if (overlay instanceof StackPane) {
                    StackPane.setAlignment(rootRegion, Pos.TOP_LEFT);
                }
                overlay.getChildren().add(rootRegion);
                rootRegion.applyCss();
                rootRegion.autosize();
            } else {
                return "Notifications are unavailable right now.";
            }

            this.host = overlay;
            this.content = root;
            this.anchor = anchor;
            overlay.widthProperty().addListener(resizeListener);
            overlay.heightProperty().addListener(resizeListener);
            installDismissHandlers(anchor.getScene());
            reposition();
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    /** Removes the popover from the page. Safe to call when not showing. */
    public void hide() {
        if (dismissScene != null) {
            if (pressFilter != null) {
                dismissScene.removeEventFilter(MouseEvent.MOUSE_PRESSED, pressFilter);
            }
            if (keyFilter != null) {
                dismissScene.removeEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            }
        }
        if (host != null) {
            host.widthProperty().removeListener(resizeListener);
            host.heightProperty().removeListener(resizeListener);
            if (content != null) {
                host.getChildren().remove(content);
            }
        }
        host = null;
        content = null;
        anchor = null;
        dismissScene = null;
        pressFilter = null;
        keyFilter = null;
    }

    private Pane overlayHost(Scene scene) {
        if (scene != null) {
            Parent sceneRoot = scene.getRoot();
            if (sceneRoot instanceof Pane pane) {
                return pane;
            }
        }
        return ownerRoot instanceof Pane pane ? pane : null;
    }

    private void reposition() {
        if (host == null || content == null || anchor == null) {
            return;
        }
        Bounds anchorScene = anchor.localToScene(anchor.getBoundsInLocal());
        if (anchorScene == null) {
            return;
        }
        Bounds inHost = host.sceneToLocal(anchorScene);
        double width = content.getBoundsInLocal().getWidth();
        double height = content.getBoundsInLocal().getHeight();
        if (width <= 0) {
            width = content.prefWidth(-1);
        }
        if (height <= 0) {
            height = content.prefHeight(width);
        }
        // Root has 12px padding around the 400px card for the drop shadow.
        double x = Math.round(inHost.getMaxX() - WIDTH - 12);
        double y = Math.round(inHost.getMaxY() + 8 - 12);
        double hostWidth = host.getWidth();
        double hostHeight = host.getHeight();
        if (hostWidth > 0 && width > 0) {
            x = Math.max(0, Math.min(x, hostWidth - width));
        }
        if (hostHeight > 0 && height > 0) {
            y = Math.max(0, Math.min(y, hostHeight - height));
        }
        content.setTranslateX(x);
        content.setTranslateY(y);
    }

    private void installDismissHandlers(Scene scene) {
        if (scene == null) {
            return;
        }
        dismissScene = scene;
        pressFilter = event -> {
            if (!isShowing()) {
                return;
            }
            Node target = event.getTarget() instanceof Node node ? node : null;
            if (isInside(content, target) || isInside(anchor, target)) {
                return;
            }
            hide();
        };
        keyFilter = event -> {
            if (event.getCode() == KeyCode.ESCAPE && isShowing()) {
                hide();
                event.consume();
            }
        };
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, pressFilter);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
    }

    private static boolean isInside(Node ancestor, Node node) {
        if (ancestor == null || node == null) {
            return false;
        }
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }
}
