package MainApp.admin.util;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ScrollEvent;
import javafx.util.Duration;

/**
 * Fast, smooth mouse-wheel scrolling for admin scroll panes.
 *
 * <p>The wheel moves a short animated glide instead of the default jumpy step.
 * Native scrolling is left alone whenever the pane has nothing to scroll.</p>
 */
public final class SmoothScroll {

    private static final Duration GLIDE = Duration.millis(55);
    private static final double STEP = 2.6;

    private Timeline animation;
    private double target;
    private boolean hasTarget;

    private SmoothScroll() {
    }

    /** Installs the wheel filter on a scroll pane. Safe to call once per pane. */
    public static void install(ScrollPane pane) {
        SmoothScroll scroller = new SmoothScroll();
        pane.addEventFilter(ScrollEvent.SCROLL, event -> scroller.onScroll(pane, event));
    }

    private void onScroll(ScrollPane pane, ScrollEvent event) {
        if (event.getDeltaY() == 0 || event.isShiftDown()) {
            return;
        }
        double content = pane.getContent() == null ? 0 : pane.getContent().getBoundsInLocal().getHeight();
        double viewport = pane.getViewportBounds().getHeight();
        double span = content - viewport;
        if (span <= 1) {
            return;
        }
        event.consume();

        double min = pane.getVmin();
        double max = Math.max(min, pane.getVmax());
        if (!hasTarget || animation == null
                || animation.getStatus() != Animation.Status.RUNNING) {
            target = pane.getVvalue();
            hasTarget = true;
        }
        target = Math.max(min, Math.min(max,
                target - event.getDeltaY() * STEP / span));

        if (animation != null) {
            animation.stop();
        }
        animation = new Timeline(new KeyFrame(GLIDE,
                new KeyValue(pane.vvalueProperty(), target, Interpolator.EASE_OUT)));
        animation.play();
    }
}
