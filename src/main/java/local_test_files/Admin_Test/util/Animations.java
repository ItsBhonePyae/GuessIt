package local_test_files.Admin_Test.util;

import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.util.Duration;

/** Short, one-shot transitions. No repeating timelines, so idle CPU stays at zero. */
public final class Animations {
    private static final Duration DURATION = Duration.millis(190);

    private Animations() {
    }

    public static Transition fadeInUp(Node node) {
        node.setOpacity(0);
        node.setTranslateY(10);
        FadeTransition fade = new FadeTransition(DURATION, node);
        fade.setFromValue(0);
        fade.setToValue(1);
        TranslateTransition slide = new TranslateTransition(DURATION, node);
        slide.setFromY(10);
        slide.setToY(0);
        ParallelTransition transition = new ParallelTransition(fade, slide);
        transition.setOnFinished(e -> {
            node.setOpacity(1);
            node.setTranslateY(0);
        });
        transition.play();
        return transition;
    }
}
