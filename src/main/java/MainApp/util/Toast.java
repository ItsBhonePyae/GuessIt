package MainApp.util;

import MainApp.admin.util.ThemeManager;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Transition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Small confirmation toast that slides in from the right edge of the active
 * window, stays for a moment, then slides back out to the right.
 *
 * <p>Admin windows pick up the current admin palette automatically; player
 * windows use the same dark styling as the rest of the player UI.</p>
 */
public final class Toast {

    private static final double WIDTH = 340;
    private static final double MARGIN = 22;
    private static final double TOP = 78;
    private static final Duration SLIDE_IN = Duration.millis(220);
    private static final Duration HOLD = Duration.millis(1000);
    private static final Duration SLIDE_OUT = Duration.millis(220);
    private static final String CSS = "/fxml/MainApp/Toast.css";

    public enum Kind { SUCCESS, ERROR, INFO }

    private static Popup currentPopup;
    private static SequentialTransition currentAnimation;

    private Toast() {
    }

    public static void success(Node anchor, String message) {
        show(anchor, message, Kind.SUCCESS);
    }

    public static void success(Node anchor, String message, Feather glyph) {
        show(anchor, message, Kind.SUCCESS, glyph);
    }

    public static void error(Node anchor, String message) {
        show(anchor, message, Kind.ERROR);
    }

    public static void error(Node anchor, String message, Feather glyph) {
        show(anchor, message, Kind.ERROR, glyph);
    }

    public static void info(Node anchor, String message) {
        show(anchor, message, Kind.INFO);
    }

    public static void success(Window owner, String message) {
        show(owner, message, Kind.SUCCESS);
    }

    public static void error(Window owner, String message) {
        show(owner, message, Kind.ERROR);
    }

    public static void info(Window owner, String message) {
        show(owner, message, Kind.INFO);
    }

    public static void show(Node anchor, String message, Kind kind) {
        show(anchor, message, kind, null);
    }

    public static void show(Node anchor, String message, Kind kind, Feather glyph) {
        Window owner = windowOf(anchor);
        if (owner == null) {
            owner = Navigator.stage();
        }
        show(owner, message, kind, glyph);
    }

    public static void show(Window owner, String message, Kind kind) {
        show(owner, message, kind, null);
    }

    public static void show(Window owner, String message, Kind kind, Feather glyph) {
        if (owner == null || message == null || message.isBlank()) {
            return;
        }
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> show(owner, message, kind, glyph));
            return;
        }

        hideCurrent();

        Label text = new Label(message);
        text.getStyleClass().add("app-toast-message");
        text.setWrapText(true);
        text.setMaxWidth(WIDTH - 58);

        FontIcon icon = Icons.of(glyph != null ? glyph : switch (kind) {
            case SUCCESS -> Feather.CHECK_CIRCLE;
            case ERROR -> Feather.ALERT_CIRCLE;
            case INFO -> Feather.INFO;
        }, 16);
        icon.getStyleClass().add("app-toast-icon");

        HBox toast = new HBox(10, icon, text);
        toast.getStyleClass().addAll("app-toast", switch (kind) {
            case SUCCESS -> "app-toast-success";
            case ERROR -> "app-toast-error";
            case INFO -> "app-toast-info";
        });
        toast.setAlignment(Pos.CENTER_LEFT);
        toast.setPrefWidth(WIDTH);
        toast.setMinWidth(WIDTH);
        toast.setMaxWidth(WIDTH);

        String css = Toast.class.getResource(CSS) == null
                ? null : Toast.class.getResource(CSS).toExternalForm();
        if (css != null) {
            toast.getStylesheets().add(css);
        }
        boolean admin = ThemeManager.isAdminScene(owner.getScene());
        if (admin) {
            toast.getStyleClass().add("app-toast-admin");
            ThemeManager.apply(toast);
        } else {
            // Player toasts follow the active player palette.
            PlayerTheme.apply(toast);
        }

        Popup popup = new Popup();
        popup.setAutoFix(false);
        popup.setAutoHide(false);
        popup.setHideOnEscape(false);
        popup.getContent().setAll(toast);

        double startX = owner.getX() + owner.getWidth() + 12;
        double endX = Math.max(owner.getX() + MARGIN,
                owner.getX() + owner.getWidth() - WIDTH - MARGIN);
        double y = owner.getY() + TOP;
        popup.show(owner, startX, y);
        // The popup scene's fill would show as square corners around the
        // rounded toast, so keep the window and its scene root transparent.
        if (toast.getScene() != null) {
            toast.getScene().setFill(javafx.scene.paint.Color.TRANSPARENT);
            Node popupRoot = toast.getScene().getRoot();
            String style = popupRoot.getStyle() == null ? "" : popupRoot.getStyle();
            if (!style.contains("-fx-background-color: transparent")) {
                popupRoot.setStyle(style + " -fx-background-color: transparent;");
            }
        }
        toast.applyCss();
        toast.autosize();

        currentPopup = popup;

        Transition in = new Transition() {
            {
                setCycleDuration(SLIDE_IN);
                setInterpolator(Interpolator.EASE_OUT);
            }

            @Override
            protected void interpolate(double fraction) {
                popup.setX(startX + (endX - startX) * fraction);
            }
        };
        PauseTransition hold = new PauseTransition(HOLD);
        Transition out = new Transition() {
            {
                setCycleDuration(SLIDE_OUT);
                setInterpolator(Interpolator.EASE_IN);
            }

            @Override
            protected void interpolate(double fraction) {
                popup.setX(endX + (startX - endX) * fraction);
            }
        };

        SequentialTransition animation = new SequentialTransition(in, hold, out);
        animation.setOnFinished(event -> {
            if (currentPopup == popup) {
                popup.hide();
                currentPopup = null;
                currentAnimation = null;
            }
        });
        currentAnimation = animation;
        animation.play();
    }

    private static void hideCurrent() {
        if (currentAnimation != null) {
            currentAnimation.stop();
            currentAnimation = null;
        }
        if (currentPopup != null) {
            currentPopup.hide();
            currentPopup = null;
        }
    }

    private static Window windowOf(Node anchor) {
        if (anchor == null || anchor.getScene() == null) {
            return null;
        }
        return anchor.getScene().getWindow();
    }
}
