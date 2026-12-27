package MainApp.util;

import MainApp.controller.Confetti;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;

/**
 * Reusable congrats celebration shown when rewards are claimed: falling
 * confetti, the claimed reward artwork (no card/background) and labels
 * underneath. Fades itself out, or dismisses early on click.
 */
public final class RewardClaimAnimation {

    private static final String CSS = "/fxml/MainApp/RewardClaim.css";
    private static final String OVERLAY_CLASS = "reward-claim-overlay";

    private RewardClaimAnimation() {
    }

    /** Shows a single claimed reward plus the congrats labels below it. */
    public static void play(StackPane host, Image rewardImage, String title, String message) {
        play(host, rewardImage, title, message, 0);
    }

    /** One reward artwork at an explicit size (0 keeps the default 176px). */
    public static void play(StackPane host, Image rewardImage, String title,
                            String message, double imageSize) {
        List<Image> rewards = rewardImage == null ? List.of() : List.of(rewardImage);
        play(host, rewards, "CONGRATULATIONS", title, message, imageSize);
    }

    /** Shows one or more claimed reward images side by side with labels below. */
    public static void play(StackPane host, List<Image> rewardImages, String title, String message) {
        play(host, rewardImages, "CONGRATULATIONS", title, message, 0);
    }

    public static void play(StackPane host, List<Image> rewardImages, String kickerText,
                            String title, String message) {
        play(host, rewardImages, kickerText, title, message, 0);
    }

    public static void play(StackPane host, List<Image> rewardImages, String kickerText,
                            String title, String message, double imageSize) {
        if (host == null) {
            return;
        }
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> play(host, rewardImages, kickerText, title, message, imageSize));
            return;
        }
        host.getChildren().removeIf(node -> node.getStyleClass().contains(OVERLAY_CLASS));

        StackPane overlay = new StackPane();
        overlay.getStyleClass().add(OVERLAY_CLASS);
        overlay.setPickOnBounds(true);
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        if (RewardClaimAnimation.class.getResource(CSS) != null) {
            overlay.getStylesheets().add(RewardClaimAnimation.class.getResource(CSS).toExternalForm());
        }

        Region backdrop = new Region();
        backdrop.getStyleClass().add("reward-claim-backdrop");
        backdrop.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        HBox rewardRow = new HBox(14);
        rewardRow.setAlignment(Pos.CENTER);
        rewardRow.getStyleClass().add("reward-claim-rewards");
        if (rewardImages != null) {
            long count = rewardImages.stream().filter(java.util.Objects::nonNull).count();
            double size = imageSize > 0
                    ? imageSize : (count <= 1 ? 176 : Math.min(150, 430.0 / count));
            for (Image image : rewardImages) {
                if (image == null) {
                    continue;
                }
                ImageView view = new ImageView(image);
                view.setFitWidth(size);
                view.setFitHeight(size);
                view.setPreserveRatio(true);
                view.setSmooth(true);
                view.getStyleClass().add("reward-claim-reward");
                rewardRow.getChildren().add(view);
            }
        }
        rewardRow.setVisible(!rewardRow.getChildren().isEmpty());
        rewardRow.setManaged(!rewardRow.getChildren().isEmpty());

        Label kicker = new Label(kickerText == null || kickerText.isBlank()
                ? "CONGRATULATIONS" : kickerText);
        kicker.getStyleClass().add("reward-claim-kicker");

        Label heading = new Label(title == null || title.isBlank() ? "Rewards Claimed!" : title);
        heading.getStyleClass().add("reward-claim-title");
        heading.setWrapText(true);
        heading.setAlignment(Pos.CENTER);

        String detailText = message == null ? "" : message.trim();
        Label detail = new Label(detailText);
        detail.getStyleClass().add("reward-claim-message");
        detail.setWrapText(true);
        detail.setAlignment(Pos.CENTER);
        detail.setMaxWidth(430);
        detail.setVisible(!detailText.isEmpty());
        detail.setManaged(!detailText.isEmpty());

        VBox showcase = new VBox(6, rewardRow, kicker, heading, detail);
        showcase.setAlignment(Pos.CENTER);
        showcase.getStyleClass().add("reward-claim-showcase");

        Pane confettiLayer = new Pane();
        confettiLayer.getStyleClass().add("reward-claim-confetti");
        confettiLayer.setMouseTransparent(true);
        confettiLayer.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        confettiLayer.prefWidthProperty().bind(overlay.widthProperty());
        confettiLayer.prefHeightProperty().bind(overlay.heightProperty());

        overlay.getChildren().addAll(backdrop, showcase, confettiLayer);

        backdrop.setOpacity(0);
        showcase.setOpacity(0);
        showcase.setTranslateY(16);
        rewardRow.setScaleX(0.62);
        rewardRow.setScaleY(0.62);

        FadeTransition backdropIn = new FadeTransition(Duration.millis(160), backdrop);
        backdropIn.setFromValue(0);
        backdropIn.setToValue(1);

        Timeline intro = new Timeline(
                new KeyFrame(Duration.millis(300),
                        new KeyValue(showcase.opacityProperty(), 1, Interpolator.EASE_OUT),
                        new KeyValue(showcase.translateYProperty(), 0, Interpolator.EASE_OUT),
                        new KeyValue(rewardRow.scaleXProperty(), 1.04,
                                Interpolator.SPLINE(0.16, 0.84, 0.3, 1)),
                        new KeyValue(rewardRow.scaleYProperty(), 1.04,
                                Interpolator.SPLINE(0.16, 0.84, 0.3, 1))),
                new KeyFrame(Duration.millis(440),
                        new KeyValue(rewardRow.scaleXProperty(), 1.0, Interpolator.EASE_BOTH),
                        new KeyValue(rewardRow.scaleYProperty(), 1.0, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(820),
                        new KeyValue(rewardRow.scaleXProperty(), 1.03, Interpolator.EASE_BOTH),
                        new KeyValue(rewardRow.scaleYProperty(), 1.03, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(1160),
                        new KeyValue(rewardRow.scaleXProperty(), 1.0, Interpolator.EASE_BOTH),
                        new KeyValue(rewardRow.scaleYProperty(), 1.0, Interpolator.EASE_BOTH)));

        PauseTransition hold = new PauseTransition(Duration.millis(1750));
        final boolean[] closing = {false};
        final Animation[] running = {backdropIn, intro, hold};
        Runnable dismiss = () -> {
            if (closing[0]) {
                return;
            }
            closing[0] = true;
            for (Animation animation : running) {
                if (animation != null) {
                    animation.stop();
                }
            }
            FadeTransition fadeOut = new FadeTransition(Duration.millis(220), overlay);
            fadeOut.setToValue(0);
            fadeOut.setOnFinished(event -> host.getChildren().remove(overlay));
            fadeOut.play();
        };

        overlay.setOnMouseClicked(event -> {
            event.consume();
            dismiss.run();
        });
        hold.setOnFinished(event -> dismiss.run());

        host.getChildren().add(overlay);
        host.applyCss();
        host.layout();
        backdropIn.play();
        intro.play();
        hold.play();
        Platform.runLater(() -> {
            if (!closing[0]) {
                Confetti.play(confettiLayer, 110);
            }
        });
    }
}
