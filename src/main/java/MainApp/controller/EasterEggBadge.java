package MainApp.controller;

import MainApp.dao.EasterEggDao;
import MainApp.util.Session;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.net.URL;

/**
 * Small Easter Egg badge overlaid on the page loader.
 *
 * <p>It wobbles while the active egg has not been opened yet, stays still once
 * the player opens it, and opens the player when clicked.</p>
 */
public final class EasterEggBadge {

    private static final String IMAGE_RESOURCE = "/assets/Ester-egg/easter-egg.png";
    private static final double SIZE = 88;

    private final StackPane node;
    private final Timeline shake;

    private EasterEggBadge(StackPane node, Timeline shake) {
        this.node = node;
        this.shake = shake;
    }

    /** Builds the badge for the current player, or {@code null} without an active egg. */
    public static EasterEggBadge createForLoadingPage() {
        EasterEggDao.EasterEgg egg = EasterEggDao.current(Session.userId());
        if (egg == null) {
            return null;
        }
        Image image;
        try {
            URL url = EasterEggBadge.class.getResource(IMAGE_RESOURCE);
            if (url == null) {
                return null;
            }
            image = new Image(url.toExternalForm(), SIZE, SIZE, true, true);
        } catch (RuntimeException e) {
            return null;
        }
        if (image.isError()) {
            return null;
        }

        ImageView view = new ImageView(image);
        view.setFitWidth(SIZE);
        view.setFitHeight(SIZE);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setMouseTransparent(true);

        StackPane badge = new StackPane(view);
        badge.getStyleClass().add("page-loader-egg");
        badge.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        badge.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        badge.setPickOnBounds(true);
        badge.setCursor(Cursor.HAND);

        Timeline shake = null;
        if (!egg.opened()) {
            shake = buildShake(badge);
            shake.play();
        }
        EasterEggBadge holder = new EasterEggBadge(badge, shake);
        badge.setOnMouseClicked(event -> {
            event.consume();
            holder.stop();
            EasterEggDao.markOpened(Session.userId(), egg.contentId());
            EasterEggViewer.open(egg);
        });
        return holder;
    }

    public Node node() {
        return node;
    }

    public void stop() {
        if (shake != null) {
            shake.stop();
            node.setRotate(0);
        }
    }

    private static Timeline buildShake(Node node) {
        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(node.rotateProperty(), 0)),
                new KeyFrame(Duration.millis(70),
                        new KeyValue(node.rotateProperty(), -12, Interpolator.EASE_OUT)),
                new KeyFrame(Duration.millis(150),
                        new KeyValue(node.rotateProperty(), 11, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(230),
                        new KeyValue(node.rotateProperty(), -9, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(310),
                        new KeyValue(node.rotateProperty(), 8, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(390),
                        new KeyValue(node.rotateProperty(), -5, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(460),
                        new KeyValue(node.rotateProperty(), 0, Interpolator.EASE_OUT)),
                new KeyFrame(Duration.millis(1750),
                        new KeyValue(node.rotateProperty(), 0))
        );
        timeline.setCycleCount(Timeline.INDEFINITE);
        return timeline;
    }
}
