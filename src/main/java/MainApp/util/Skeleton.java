package MainApp.util;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

/**
 * Shared skeleton-screen loading placeholders (blocks + moving shine).
 * Every shine that is started must be stopped by its owner when loading
 * finishes, the page/modal hides, or the page/controller is disposed.
 */
public final class Skeleton {

    private static final double SHINE_WIDTH = 180;

    private Skeleton() {
    }

    /** A block that fills the available space of its parent. */
    public static Region fill() {
        Region r = new Region();
        r.getStyleClass().add("skeleton-block");
        r.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        return r;
    }

    /** Fixed-size rounded loading block; pass 0 for a flexible dimension. */
    public static Region block(double width, double height, double radius) {
        Region r = new Region();
        r.getStyleClass().add("skeleton-block");
        if (radius > 0) {
            r.setStyle("-fx-background-radius: " + radius + ";");
        }
        if (width > 0) {
            r.setMinWidth(width);
            r.setPrefWidth(width);
            r.setMaxWidth(Region.USE_PREF_SIZE);
        }
        if (height > 0) {
            r.setMinHeight(height);
            r.setPrefHeight(height);
            r.setMaxHeight(Region.USE_PREF_SIZE);
        }
        return r;
    }

    public static Region block(double width, double height) {
        return block(width, height, 8);
    }

    /** A text-line placeholder (12 px tall, pill corners). */
    public static Region line(double width) {
        return block(width, 12, 6);
    }

    public static Region circle(double diameter) {
        return block(diameter, diameter, 999);
    }

    /** Adds a sweeping shine overlay to a skeleton container. */
    public static Shine shine(Region container) {
        return new Shine(container);
    }

    /**
     * Places a skeleton placeholder under {@code imageNode} in {@code host}
     * and removes it as soon as the background-loaded image is ready.
     * The host should still be empty when this is called.
     */
    public static Shine attachImage(StackPane host, Node imageNode, Image image) {
        StackPane placeholder = new StackPane(fill());
        placeholder.getStyleClass().add("skeleton-image-placeholder");
        placeholder.setMouseTransparent(true);
        placeholder.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        // Keep the artwork at the bottom of the stack so labels/scrims that
        // already live in the host stay on top of it.
        host.getChildren().add(0, placeholder);
        if (imageNode != null) {
            host.getChildren().add(1, imageNode);
        }
        Shine shine = shine(placeholder);
        if (image == null) {
            shine.dispose();
            return shine;
        }
        boolean ready = image.isError() || image.getProgress() >= 1.0 || image.getWidth() > 0;
        if (ready) {
            finishImage(placeholder, imageNode, image, shine);
            return shine;
        }
        if (imageNode != null) {
            imageNode.setVisible(false);
        }
        ChangeListener<Object> listener = new ChangeListener<>() {
            @Override
            public void changed(javafx.beans.value.ObservableValue<?> obs, Object oldValue, Object newValue) {
                if (image.isError() || image.getProgress() >= 1.0 || image.getWidth() > 0) {
                    detachImageListener(image, this);
                    finishImage(placeholder, imageNode, image, shine);
                }
            }
        };
        image.progressProperty().addListener(listener);
        image.errorProperty().addListener(listener);
        image.widthProperty().addListener(listener);
        // If the owner disposes the shine before the image finishes, detach
        // the listeners so the pending Image does not retain the nodes.
        shine.setOnDispose(() -> detachImageListener(image, listener));
        return shine;
    }

    private static void detachImageListener(Image image, ChangeListener<Object> listener) {
        image.progressProperty().removeListener(listener);
        image.errorProperty().removeListener(listener);
        image.widthProperty().removeListener(listener);
    }

    private static void finishImage(StackPane placeholder, Node imageNode, Image image, Shine shine) {
        shine.dispose();
        if (image.isError()) {
            // Leave a static placeholder in place instead of a broken frame.
            return;
        }
        placeholder.setVisible(false);
        if (imageNode != null) {
            imageNode.setVisible(true);
        }
    }

    /** Running shine sweep; call {@link #stop()} / {@link #dispose()} when done. */
    public static final class Shine {
        private final Region sweep;
        private final TranslateTransition animation;
        private Region container;
        private final ChangeListener<Number> heightListener;
        private Runnable onDispose;
        private boolean disposed;

        private Shine(Region container) {
            this.container = container;
            sweep = new Region();
            heightListener = (obs, oldValue, newValue) ->
                    sweep.resize(SHINE_WIDTH, Math.max(0, newValue.doubleValue()));
            sweep.getStyleClass().add("skeleton-shine");
            sweep.setManaged(false);
            sweep.setMouseTransparent(true);
            sweep.setPrefWidth(SHINE_WIDTH);
            sweep.setMinWidth(SHINE_WIDTH);
            sweep.setMaxWidth(SHINE_WIDTH);
            sweep.setTranslateY(0);
            if (container instanceof javafx.scene.layout.Pane pane) {
                pane.getChildren().add(sweep);
            }
            sweep.resize(SHINE_WIDTH, Math.max(0, container.getHeight()));
            container.heightProperty().addListener(heightListener);
            // Keep the sweep inside the container; the gradient is transparent
            // at both ends so unclipped movement outside looks clean.
            animation = new TranslateTransition(Duration.millis(1250), sweep);
            animation.setInterpolator(Interpolator.LINEAR);
            animation.setCycleCount(Animation.INDEFINITE);
            animation.fromXProperty().bind(container.widthProperty().multiply(-1).subtract(SHINE_WIDTH));
            animation.toXProperty().bind(container.widthProperty().add(SHINE_WIDTH));
            if (!disposed) {
                animation.play();
            }
        }

        /** Stops the animation, leaving the placeholder in place. */
        public void pause() {
            animation.stop();
        }

        /** Resumes the animation after {@link #pause()}. */
        public void play() {
            if (!disposed && animation.getStatus() != Animation.Status.RUNNING) {
                animation.play();
            }
        }

        /** Registers one cleanup action run exactly once from {@link #dispose()}. */
        private void setOnDispose(Runnable action) {
            if (disposed) {
                action.run();
                return;
            }
            onDispose = action;
        }

        /** Stops the animation and removes the shine overlay. */
        public void dispose() {
            if (disposed) {
                return;
            }
            disposed = true;
            Runnable cleanup = onDispose;
            onDispose = null;
            if (cleanup != null) {
                cleanup.run();
            }
            animation.stop();
            if (container != null) {
                container.heightProperty().removeListener(heightListener);
            }
            animation.fromXProperty().unbind();
            animation.toXProperty().unbind();
            if (sweep.getParent() instanceof javafx.scene.layout.Pane pane) {
                pane.getChildren().remove(sweep);
            }
        }

        /** Alias used by some callers for cleanup paths. */
        public void stop() {
            dispose();
        }
    }
}
