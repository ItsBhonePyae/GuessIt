package MainApp.controller;

import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;
import javafx.util.Duration;

import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A reusable elliptical ring of content posters (movie / song / celebrity).
 * Posters orbit around the middle of the stage with the front card biggest,
 * fade out while leaving the visible arc, and hover with a small lift.
 *
 * <p>The ring has no background of its own; it sits over the shared lobby
 * video backdrop and leaves room at the bottom for the game-mode pill.</p>
 */
final class LobbyPosterRing {

    /** One poster on the ring: a readable title and its classpath resource path. */
    record Item(String title, String resourcePath) {
    }

    // Poster geometry: 3:4 portrait (width : height).
    private static final double ASPECT_RATIO = 3.0 / 4.0;
    private static final double SIZE_RATIO = 0.56;

    // Elliptical ring: all posters sit on one ellipse and cycle through the front.
    private static final double RING_SPEED = 0.15;          // radians per second
    private static final double RING_A_RATIO = 0.50;        // horizontal radius / stage width
    private static final double RING_SIDE_SHRINK = 0.18;    // scale lost at the sides
    private static final double RING_VISIBLE_SPAN = 3.0;
    private static final double RING_FADE_SPAN = 1.0;

    /** Space kept clear at the bottom for the long game-mode pill. */
    private static final double BOTTOM_RESERVE = 148.0;

    private final Pane wall;
    private final List<Item> items;
    private final List<StackPane> cards = new ArrayList<>();
    private final Map<String, Image> imageCache = new HashMap<>();

    private AnimationTimer timer;
    private long lastNanos;
    private double phase;
    private boolean paused;
    private boolean introPlayed;
    private boolean disposed;
    private double posterWidth = 180;
    private double posterHeight = 240;

    LobbyPosterRing(Pane wall, List<Item> items) {
        this.wall = wall;
        this.items = items == null ? List.of() : List.copyOf(items);
        if (wall != null) {
            wall.setMinSize(0, 0);
            wall.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        }
    }

    void onShown() {
        if (disposed) {
            return;
        }
        if (cards.isEmpty()) {
            rebuild();
        } else {
            start();
        }
    }

    void onHidden() {
        stop();
        if (wall != null) {
            wall.getChildren().clear();
        }
        cards.clear();
    }

    void dispose() {
        onHidden();
        imageCache.clear();
        disposed = true;
    }

    void pause() {
        paused = true;
    }

    void resume() {
        paused = false;
        lastNanos = 0;
    }

    /** Rebuilds the ring for the current wall size. */
    void rebuild() {
        if (disposed || wall == null) {
            return;
        }
        double width = wall.getWidth();
        double height = wall.getHeight();
        if (width <= 1 || height <= 1 || items.isEmpty()) {
            return;
        }

        stop();
        wall.getChildren().clear();
        cards.clear();

        double usableHeight = Math.max(220, height - BOTTOM_RESERVE);
        posterHeight = Math.min(height * SIZE_RATIO, usableHeight * 0.68);
        posterWidth = posterHeight * ASPECT_RATIO;

        for (int i = 0; i < items.size(); i++) {
            StackPane card = createPoster(i);
            wall.getChildren().add(card);
            cards.add(card);
        }

        if (introPlayed) {
            layoutRing();
        } else {
            introPlayed = true;
            wall.setOpacity(0);
            FadeTransition fade = new FadeTransition(Duration.millis(600), wall);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            fade.play();
        }
        start();
    }

    private void start() {
        if (disposed || cards.isEmpty()) {
            return;
        }
        if (timer == null) {
            timer = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    if (lastNanos == 0) {
                        lastNanos = now;
                        return;
                    }
                    double dt = Math.min(0.05, (now - lastNanos) / 1e9);
                    lastNanos = now;
                    if (!paused) {
                        phase += RING_SPEED * dt;
                        layoutRing();
                    }
                }
            };
            timer.start();
        }
        lastNanos = 0;
        layoutRing();
    }

    private void stop() {
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        lastNanos = 0;
        paused = false;
    }

    private void layoutRing() {
        double width = wall.getWidth();
        double height = wall.getHeight();
        if (width <= 1 || height <= 1 || cards.isEmpty()) {
            return;
        }

        double usableHeight = Math.max(220, height - BOTTOM_RESERVE);
        double centerX = width / 2;
        double topY = usableHeight / 2 - posterHeight / 2;
        double radiusX = width * RING_A_RATIO;
        double step = 2 * Math.PI / cards.size();

        for (int i = 0; i < cards.size(); i++) {
            StackPane card = cards.get(i);
            double angle = phase + i * step;
            double sin = Math.sin(angle);
            double depth = Math.cos(angle);

            double wrapped = Math.abs(wrapAngle(angle));
            double t = clamp((RING_VISIBLE_SPAN * step - wrapped) / (RING_FADE_SPAN * step), 0, 1);
            double opacity = t * t * (3 - 2 * t);

            if (opacity <= 0.02) {
                if (card.isVisible()) {
                    card.setVisible(false);
                }
                continue;
            }
            if (!card.isVisible()) {
                card.setVisible(true);
            }

            card.setTranslateX(centerX + radiusX * sin - posterWidth / 2);
            card.setTranslateY(topY);

            double scale = 1 - RING_SIDE_SHRINK * Math.abs(sin);
            card.setScaleX(scale);
            card.setScaleY(scale);
            card.setViewOrder(-depth);

            if (card.getOpacity() != opacity) {
                card.setOpacity(opacity);
            }
        }
    }

    private static double wrapAngle(double angle) {
        double wrapped = angle % (2 * Math.PI);
        if (wrapped > Math.PI) {
            wrapped -= 2 * Math.PI;
        } else if (wrapped < -Math.PI) {
            wrapped += 2 * Math.PI;
        }
        return wrapped;
    }

    private StackPane createPoster(int index) {
        Item item = items.get(index % items.size());

        StackPane card = new StackPane();
        card.getStyleClass().add("ring-poster");
        card.setCache(true);
        card.setCacheHint(javafx.scene.CacheHint.SPEED);
        card.setMinSize(posterWidth, posterHeight);
        card.setPrefSize(posterWidth, posterHeight);
        card.setMaxSize(posterWidth, posterHeight);

        double radius = Math.max(12, posterWidth * 0.045);
        Rectangle clip = new Rectangle(posterWidth, posterHeight);
        clip.setArcWidth(radius * 2);
        clip.setArcHeight(radius * 2);
        card.setClip(clip);

        ImageView image = posterImage(item.resourcePath());
        if (image != null) {
            card.getChildren().add(image);
        } else {
            card.getStyleClass().add("ring-poster-missing");
        }
        installHover(card);
        return card;
    }

    private ImageView posterImage(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            return null;
        }
        String cacheKey = resourcePath + "@" + Math.round(posterWidth);
        Image image = imageCache.computeIfAbsent(cacheKey, key -> {
            URL url = LobbyPosterRing.class.getResource(resourcePath);
            if (url == null) {
                System.err.println("[GuessIt] Missing lobby poster: " + resourcePath);
                return null;
            }
            return new Image(url.toExternalForm(), posterWidth * 2, posterHeight * 2,
                    true, true, true);
        });
        if (image == null) {
            return null;
        }

        ImageView view = new ImageView(image);
        view.setManaged(false);
        view.setMouseTransparent(true);
        view.setSmooth(true);
        view.setPreserveRatio(false);
        Runnable fit = () -> coverFit(view, image, posterWidth, posterHeight);
        image.widthProperty().addListener((observable, oldValue, newValue) -> fit.run());
        image.heightProperty().addListener((observable, oldValue, newValue) -> fit.run());
        fit.run();
        return view;
    }

    private static void coverFit(ImageView view, Image image, double width, double height) {
        double imageWidth = image.getWidth();
        double imageHeight = image.getHeight();
        if (imageWidth <= 0 || imageHeight <= 0 || width <= 0 || height <= 0) {
            return;
        }
        double scale = Math.max(width / imageWidth, height / imageHeight);
        double viewportWidth = width / scale;
        double viewportHeight = height / scale;
        view.setViewport(new Rectangle2D((imageWidth - viewportWidth) / 2,
                (imageHeight - viewportHeight) / 2, viewportWidth, viewportHeight));
        view.setFitWidth(width);
        view.setFitHeight(height);
    }

    private void installHover(StackPane card) {
        Scale grow = new Scale(1, 1, posterWidth / 2, posterHeight / 2);
        Translate lift = new Translate(0, 0);
        card.getTransforms().addAll(grow, lift);

        Timeline enter = new Timeline(new KeyFrame(Duration.millis(190),
                new KeyValue(grow.xProperty(), 1.045, Interpolator.EASE_OUT),
                new KeyValue(grow.yProperty(), 1.045, Interpolator.EASE_OUT),
                new KeyValue(lift.yProperty(), -8, Interpolator.EASE_OUT)));
        Timeline exit = new Timeline(new KeyFrame(Duration.millis(190),
                new KeyValue(grow.xProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(grow.yProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(lift.yProperty(), 0, Interpolator.EASE_OUT)));

        card.setOnMouseEntered((MouseEvent event) -> {
            exit.stop();
            enter.playFromStart();
        });
        card.setOnMouseExited((MouseEvent event) -> {
            enter.stop();
            exit.playFromStart();
        });
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
