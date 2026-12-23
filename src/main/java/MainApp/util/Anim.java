package MainApp.util;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.util.Duration;

/** Short one-shot transitions only — no repeating timelines, zero idle CPU. */
public final class Anim {
    private static final Duration FAST = Duration.millis(170);
    private static final Duration SLIDE = Duration.millis(230);
    private static final String SLIDE_KEY = Anim.class.getName() + ".slideIn";

    private Anim() {
    }

    /**
     * Slides a node into place with a short fade. Any previous slide on the
     * same node is stopped first so rapid reopen never stacks transitions.
     */
    public static Animation slideIn(Node node, double fromY) {
        if (node == null) {
            return null;
        }
        cancelSlideIn(node);
        node.setOpacity(0);
        node.setTranslateY(fromY);
        FadeTransition fade = new FadeTransition(SLIDE, node);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(Interpolator.EASE_OUT);
        TranslateTransition slide = new TranslateTransition(SLIDE, node);
        slide.setFromY(fromY);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.EASE_OUT);
        ParallelTransition transition = new ParallelTransition(fade, slide);
        transition.setOnFinished(event -> {
            if (node.getProperties().get(SLIDE_KEY) == transition) {
                node.getProperties().remove(SLIDE_KEY);
            }
            node.setOpacity(1);
            node.setTranslateY(0);
        });
        node.getProperties().put(SLIDE_KEY, transition);
        transition.play();
        return transition;
    }

    /** Stops a running slide on the node and restores its resting state. */
    public static void cancelSlideIn(Node node) {
        if (node == null) {
            return;
        }
        Object running = node.getProperties().remove(SLIDE_KEY);
        if (running instanceof Animation animation) {
            animation.stop();
        }
        node.setOpacity(1);
        node.setTranslateY(0);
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
