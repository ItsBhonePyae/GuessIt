package MainApp.util;

import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.util.Duration;

/** Short one-shot transitions only — no repeating timelines, zero idle CPU. */
public final class Anim {
    private static final Duration FAST = Duration.millis(170);

    private Anim() {
    }

    public static Transition fadeInUp(Node node) {
        node.setOpacity(0);
        node.setTranslateY(10);
        FadeTransition fade = new FadeTransition(FAST, node);
        fade.setFromValue(0);
        fade.setToValue(1);
        TranslateTransition slide = new TranslateTransition(FAST, node);
        slide.setFromY(10);
        slide.setToY(0);
        ParallelTransition p = new ParallelTransition(fade, slide);
        p.setOnFinished(e -> {
            node.setOpacity(1);
            node.setTranslateY(0);
        });
        p.play();
        return p;
    }

    public static void pulse(Node node) {
        ScaleTransition scale = new ScaleTransition(Duration.millis(120), node);
        scale.setFromX(1);
        scale.setFromY(1);
        scale.setToX(1.04);
        scale.setToY(1.04);
        scale.setAutoReverse(true);
        scale.setCycleCount(2);
        scale.play();
    }
}
