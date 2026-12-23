package MainApp.admin.util;

import MainApp.util.Anim;
import javafx.geometry.Insets;
import javafx.scene.CacheHint;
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
    private static boolean previousCache;
    private static CacheHint previousCacheHint;

    private AdminModalHost() {
    }

    public static void attach(StackPane modalOverlay, Parent contentRoot) {
        overlay = modalOverlay;
        ownerRoot = contentRoot;
        overlay.setVisible(false);
        overlay.setPickOnBounds(true);
        backdrop.getStyleClass().setAll("admin-modal-backdrop");
        // A Region's max size defaults to its pref size (0), which would
        // collapse the backdrop inside the StackPane.
        backdrop.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        backdrop.setMouseTransparent(true);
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
            previousCache = ownerRoot.isCache();
            previousCacheHint = ownerRoot.getCacheHint();
            // Blur the page behind the card and let the backdrop do the
            // dimming. A brightness cut on the content would crush the
            // already dark admin page to pure black in the middle of the
            // blur, which made the backdrop look like a hole.
            activeBlur = new GaussianBlur(16);
            ownerRoot.setEffect(activeBlur);
            // Cache the blurred page so scrolling the modal card does not
            // re-blur the whole admin background on every frame.
            ownerRoot.setCache(true);
            ownerRoot.setCacheHint(CacheHint.SPEED);

            // The blur fades out at the window edges, revealing the scene
            // fill behind it. Leaving that fill at the page colour keeps the
            // fade invisible, so the window no longer gets a bright rim.
            // (The backdrop gradient darkens the edges a little more.)
        } else {
            Anim.cancelSlideIn(currentModal);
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
        Anim.slideIn(modal, 26);
    }

    public static void hide() {
        if (overlay == null || currentModal == null) {
            return;
        }
        if (!previousModals.isEmpty()) {
            Anim.cancelSlideIn(currentModal);
            currentModal = previousModals.pop();
            overlay.getChildren().setAll(backdrop, currentModal);
            currentModal.requestFocus();
            Anim.slideIn(currentModal, 0);
            return;
        }

        Anim.cancelSlideIn(currentModal);
        currentModal = null;
        overlay.getChildren().clear();
        overlay.setVisible(false);
        restoreOwnerEffect();
    }

    /** Closes every stacked dialog and clears callbacks held by open modals. */
    public static void hideAll() {
        Anim.cancelSlideIn(currentModal);
        for (Parent modal : previousModals) {
            Anim.cancelSlideIn(modal);
        }
        previousModals.clear();
        currentModal = null;
        if (overlay != null) {
            overlay.getChildren().clear();
            overlay.setVisible(false);
        }
        restoreOwnerEffect();
    }

    /** Detaches the host when the admin shell is evicted so no static references remain. */
    public static void detach() {
        hideAll();
        overlay = null;
        ownerRoot = null;
    }

    private static void restoreOwnerEffect() {
        if (ownerRoot != null && activeBlur != null && ownerRoot.getEffect() == activeBlur) {
            ownerRoot.setEffect(previousEffect);
            ownerRoot.setCache(previousCache);
            ownerRoot.setCacheHint(previousCacheHint);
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
