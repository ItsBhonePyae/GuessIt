package MainApp.admin.util;

import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/** Displays admin dialogs as cards over the current admin scene. */
public final class AdminModalHost {

    private static StackPane overlay;
    private static Parent ownerRoot;
    private static final Deque<Parent> previousModals = new ArrayDeque<>();
    private static final Region backdrop = new Region();
    private static Parent currentModal;
    private static Effect previousEffect;
    private static GaussianBlur activeBlur;

    private AdminModalHost() {
    }

    public static void attach(StackPane modalOverlay, Parent contentRoot) {
        overlay = modalOverlay;
        ownerRoot = contentRoot;
        overlay.setVisible(false);
        overlay.setPickOnBounds(true);
        backdrop.getStyleClass().setAll("admin-modal-backdrop");
    }

    public static boolean isAttached() {
        return overlay != null && ownerRoot != null;
    }

    public static double availableWidth() {
        return overlay == null ? 0 : overlay.getWidth();
    }

    public static double availableHeight() {
        return overlay == null ? 0 : overlay.getHeight();
    }

    public static void show(Parent modal) {
        if (!isAttached()) {
            throw new IllegalStateException("The admin modal overlay is not attached.");
        }
        if (modal == null) {
            throw new IllegalArgumentException("The admin modal content cannot be null.");
        }

        if (currentModal == null) {
            previousEffect = ownerRoot.getEffect();
            activeBlur = new GaussianBlur(9);
            ownerRoot.setEffect(activeBlur);
        } else {
            previousModals.push(currentModal);
        }

        if (modal instanceof Region region) {
            region.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        }
        currentModal = modal;
        StackPane.setMargin(modal, new Insets(24));
        overlay.getChildren().setAll(backdrop, modal);
        overlay.setVisible(true);
        modal.requestFocus();
    }

    public static void hide() {
        if (overlay == null || currentModal == null) {
            return;
        }
        if (!previousModals.isEmpty()) {
            currentModal = previousModals.pop();
            overlay.getChildren().setAll(backdrop, currentModal);
            currentModal.requestFocus();
            return;
        }

        currentModal = null;
        overlay.getChildren().clear();
        overlay.setVisible(false);
        if (ownerRoot.getEffect() == activeBlur) {
            ownerRoot.setEffect(previousEffect);
        }
        previousEffect = null;
        activeBlur = null;
    }

    public static void showMessage(String title, String message) {
        showPrompt(title, message, null);
    }

    public static void showConfirmation(String title, String message,
                                        Consumer<Boolean> onChoice) {
        showPrompt(title, message, onChoice);
    }

    private static void showPrompt(String title, String message, Consumer<Boolean> onChoice) {
        VBox card = new VBox(16);
        card.setPadding(new Insets(24));
        card.setPrefWidth(460);
        card.setMaxWidth(560);
        card.getStyleClass().add("admin-modal-card");

        Label heading = new Label(title);
        heading.getStyleClass().add("page-heading");
        Label body = new Label(message == null ? "" : message);
        body.getStyleClass().add("admin-modal-message");
        body.setWrapText(true);
        body.setTextAlignment(TextAlignment.LEFT);
        body.setMaxWidth(Double.MAX_VALUE);

        Button cancel = null;
        HBox actions = new HBox(10);
        actions.setStyle("-fx-alignment: center-right;");
        if (onChoice != null) {
            cancel = new Button("Cancel");
            cancel.getStyleClass().add("ghost-button");
            cancel.setOnAction(event -> {
                hide();
                onChoice.accept(false);
            });
        }
        Button confirm = new Button(onChoice == null ? "OK" : "Confirm");
        confirm.getStyleClass().add(onChoice == null
                ? "primary-button" : "admin-modal-danger-button");
        confirm.setDefaultButton(true);
        confirm.setOnAction(event -> {
            hide();
            if (onChoice != null) {
                onChoice.accept(true);
            }
        });
        if (cancel != null) {
            actions.getChildren().add(cancel);
        }
        actions.getChildren().add(confirm);
        card.getChildren().setAll(heading, body, actions);
        show(card);
    }
}
