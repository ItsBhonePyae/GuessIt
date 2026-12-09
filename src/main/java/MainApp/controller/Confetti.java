package MainApp.controller;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.RotateTransition;
import javafx.animation.TranslateTransition;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.util.Random;

/** Small, dependency-free confetti burst used for perfect rounds. */
public final class Confetti {

    private static final Color[] PALETTE = {
            Color.web("#f5c26b"), Color.web("#5fd0b3"), Color.web("#e0685c"),
            Color.web("#7ab8ff"), Color.web("#ffffff"), Color.web("#b17b30")
    };

    private Confetti() {
    }

    public static void play(Pane layer, int count) {
        if (layer == null) return;
        layer.getChildren().clear();
        double width = Math.max(320, layer.getWidth());
        double height = Math.max(240, layer.getHeight());
        Random random = new Random();

        for (int i = 0; i < count; i++) {
            double w = 5 + random.nextInt(7);
            double h = 8 + random.nextInt(11);
            Rectangle piece = new Rectangle(w, h);
            piece.setFill(PALETTE[random.nextInt(PALETTE.length)]);
            piece.setLayoutX(random.nextDouble() * width);
            piece.setLayoutY(-30 - random.nextDouble() * height * 0.6);
            piece.setRotate(random.nextDouble() * 360);

            Duration fall = Duration.millis(900 + random.nextInt(1100));
            TranslateTransition drop = new TranslateTransition(fall, piece);
            drop.setByY(height + 120);
            drop.setByX(-60 + random.nextDouble() * 120);
            drop.setInterpolator(Interpolator.EASE_IN);

            RotateTransition spin = new RotateTransition(fall, piece);
            spin.setByAngle(360 + random.nextInt(720));

            FadeTransition fade = new FadeTransition(Duration.millis(280), piece);
            fade.setDelay(fall.subtract(Duration.millis(260)));
            fade.setToValue(0);

            ParallelTransition animation = new ParallelTransition(drop, spin, fade);
            animation.setOnFinished(e -> layer.getChildren().remove(piece));
            layer.getChildren().add(piece);
            animation.play();
        }
    }
}
