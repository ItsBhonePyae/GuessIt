package MainApp.util;

import javafx.geometry.Pos;
import javafx.scene.CacheHint;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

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

        // A blur fades to transparent at the window edges, revealing the scene
        // fill underneath. Keep the active theme's own background there so no
        // contrasting rim appears around the blurred page in Light mode.
        // Transparent scenes must stay transparent: a transparent modal stage
        // (for example the Easter Egg viewer's rounded card) would otherwise
        // turn into a dark rectangle while a child dialog is open.
        Scene ownerScene = ownerRoot.getScene();
        Paint previousFill = ownerScene.getFill();
        Paint blurFill = previousFill == null ? Color.web("#212121") : previousFill;
        if (previousFill == null) {
            ownerScene.setFill(blurFill);
        }

        dialog.setOnHidden(event -> {
            if (ownerRoot.getEffect() == blur) {
                ownerRoot.setEffect(previousEffect);
                ownerRoot.setCache(previousCache);
                ownerRoot.setCacheHint(previousCacheHint);
            }
            if (ownerScene.getFill() == blurFill) {
                ownerScene.setFill(previousFill);
            }
        });
    }

    /**
     * Lightweight alternative to blurring the owner: adds a translucent scrim
     * over the owner root while the dialog is open. This avoids the expensive
     * live Gaussian blur + full-root cache on every modal open.
     */
    private static void dimOwnerUntilHidden(Dialog<?> dialog, Window owner) {
        Parent ownerRoot = owner == null || owner.getScene() == null
                ? null : owner.getScene().getRoot();
        if (!(ownerRoot instanceof Pane pane)) {
            blurOwnerUntilHidden(owner == null ? null : (Stage) dialog.getDialogPane().getScene().getWindow(), owner);
            return;
        }
        Region scrim = new Region();
        scrim.getStyleClass().add("modal-owner-scrim");
        scrim.setMouseTransparent(true);
        scrim.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        pane.getChildren().add(scrim);
        dialog.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> pane.getChildren().remove(scrim));
    }

    /**
     * Transparent modal stages wrap their card in a root container; slide the
     * inner card so stage clipping never cuts it off during the animation.
     */
    public static Node slideTarget(Parent root) {
        if (root instanceof StackPane pane && pane.getChildren().size() == 1) {
            Node child = pane.getChildren().get(0);
            if (child instanceof Region) {
                return child;
            }
        }
        return root;
    }

    /** Applies the transparent centered card and blurred-owner behavior to a modal stage. */
    public static void configureModal(Stage dialog, Scene scene, Window owner) {
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.setResizable(false);
        blurOwnerUntilHidden(dialog, owner);
        Node target = slideTarget(scene.getRoot());
        Anim.prepareModal(target);
        dialog.setOnShown(event -> {
            centerOnOwner(dialog, owner);
            Anim.modalIn(target);
        });
        dialog.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> Anim.cancelSlideIn(target));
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
        if (dialog instanceof Alert) {
            pane.getStyleClass().add("guessit-alert-pane");
        }
        styleAlertContent(dialog, pane);
        String theme = Theme.class.getResource(Theme.CSS).toExternalForm();
        if (!pane.getStylesheets().contains(theme)) {
            pane.getStylesheets().add(theme);
        }
        Anim.prepareModal(pane);
        dialog.setOnShown(event -> {
            Window window = pane.getScene() == null ? null : pane.getScene().getWindow();
            if (window instanceof Stage stage) {
                if (stage.getScene() != null) {
                    stage.getScene().setFill(Color.TRANSPARENT);
                }
                // Player dialogs follow the active player palette; admin
                // windows keep their admin tokens instead.
                boolean adminOwner = owner != null && owner.getScene() != null
                        && MainApp.admin.util.ThemeManager.isAdminScene(owner.getScene());
                if (!adminOwner && pane.getScene() != null) {
                    PlayerTheme.apply(pane.getScene());
                }
                // PlayerTheme may paint an opaque background for normal
                // windows; this stage is transparent, so keep the fill clear
                // or the square window shows behind the rounded card.
                if (pane.getScene() != null) {
                    pane.getScene().setFill(Color.TRANSPARENT);
                }
                dimOwnerUntilHidden(dialog, owner);
                centerOnOwner(stage, owner);
                Anim.modalIn(pane);
            }
        });
        dialog.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> Anim.cancelSlideIn(pane));
    }

    /** Replaces the stock Modena alert icon and unstyled content with a themed message row. */
    private static void styleAlertContent(Dialog<?> dialog, DialogPane pane) {
        // Hide the stock bitmap graphic; alerts use the themed inline badge below.
        String style = pane.getStyle() == null ? "" : pane.getStyle();
        if (!style.contains("-fx-graphic: null")) {
            pane.setStyle(style + " -fx-graphic: null;");
        }
        if (!(dialog instanceof Alert alert)) {
            return;
        }
        String text = alert.getContentText();
        if (text == null || text.isBlank()) {
            return;
        }
        Label message = new Label(text);
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.setPrefWidth(390);
        message.setMaxWidth(390);
        message.getStyleClass().add("guessit-dialog-message");

        HBox row = new HBox(14);
        StackPane icon = alertIcon(alert.getAlertType());
        if (icon != null) {
            row.getChildren().add(icon);
        }
        row.getChildren().add(message);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("guessit-dialog-message-row");
        pane.setContent(row);
    }

    private static StackPane alertIcon(Alert.AlertType type) {
        if (type == null || type == Alert.AlertType.NONE) {
            return null;
        }
        Feather glyph;
        String kind;
        switch (type) {
            case WARNING -> {
                glyph = Feather.ALERT_TRIANGLE;
                kind = "warning";
            }
            case ERROR -> {
                glyph = Feather.ALERT_CIRCLE;
                kind = "error";
            }
            case CONFIRMATION -> {
                glyph = Feather.CHECK_CIRCLE;
                kind = "confirm";
            }
            default -> {
                glyph = Feather.INFO;
                kind = "info";
            }
        }
        FontIcon icon = Icons.of(glyph, 18);
        StackPane badge = new StackPane(icon);
        badge.getStyleClass().addAll("guessit-dialog-icon", "guessit-dialog-icon-" + kind);
        return badge;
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
