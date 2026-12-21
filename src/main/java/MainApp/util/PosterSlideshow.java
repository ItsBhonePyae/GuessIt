package MainApp.util;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.value.ChangeListener;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Slow right-to-left poster slideshow used as a full-page background.
 *
 * <p>Every ten seconds the next picture slides in from the right while the
 * current one leaves to the left. The animation pauses while the page is hidden
 * or not in a scene, and {@link #dispose()} releases every resource.</p>
 */
public final class PosterSlideshow {

    private static final Duration HOLD = Duration.seconds(10);
    private static final Duration SLIDE = Duration.millis(1800);

    private final StackPane stage;
    private final List<String> posters;
    private final ChangeListener<Scene> sceneListener = (o, before, scene) -> updateAnimation();

    private Region front;
    private Region back;
    private int index;
    private Timeline timer;
    private ParallelTransition slide;
    private boolean pageVisible = true;
    private boolean disposed;

    public PosterSlideshow(StackPane stage, String resourceDir) {
        this.stage = stage;
        this.posters = posterUrls(resourceDir);
    }

    public void start() {
        if (stage == null || posters.isEmpty() || disposed) {
            return;
        }
        front = new Region();
        back = new Region();
        front.setStyle(style(posters.get(0)));
        back.setOpacity(0);
        stage.getChildren().setAll(front, back);

        timer = new Timeline(new KeyFrame(HOLD, event -> next()));
        timer.setCycleCount(Timeline.INDEFINITE);
        stage.sceneProperty().addListener(sceneListener);
        timer.play();
        updateAnimation();
    }

    /** Page lifecycle hook: pauses without forgetting the current slide. */
    public void pause() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        updateAnimation();
    }

    /** Page lifecycle hook: resumes when the page is attached to a scene again. */
    public void resume() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        updateAnimation();
    }

    private void updateAnimation() {
        boolean active = !disposed && pageVisible && stage != null && stage.getScene() != null;
        if (timer != null) {
            if (active) {
                if (timer.getStatus() != javafx.animation.Animation.Status.RUNNING) {
                    timer.play();
                }
            } else if (timer.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                timer.pause();
            }
        }
        if (slide != null) {
            if (active) {
                if (slide.getStatus() == javafx.animation.Animation.Status.PAUSED) {
                    slide.play();
                }
            } else if (slide.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                slide.pause();
            }
        }
    }

    private void next() {
        if (disposed || !pageVisible || stage == null || stage.getScene() == null
                || front == null || back == null) {
            return;
        }
        index = (index + 1) % posters.size();
        Region incoming = back;
        Region outgoing = front;
        double width = stage.getWidth() > 0 ? stage.getWidth() : 1400;

        incoming.setStyle(style(posters.get(index)));
        incoming.setTranslateX(width);
        incoming.setOpacity(1);

        TranslateTransition slideIn = new TranslateTransition(SLIDE, incoming);
        slideIn.setToX(0);
        slideIn.setInterpolator(Interpolator.EASE_BOTH);
        TranslateTransition slideOut = new TranslateTransition(SLIDE, outgoing);
        slideOut.setToX(-width);
        slideOut.setInterpolator(Interpolator.EASE_BOTH);

        if (slide != null) {
            slide.stop();
        }
        ParallelTransition animation = new ParallelTransition(slideIn, slideOut);
        slide = animation;
        animation.setOnFinished(event -> {
            if (slide == animation) {
                slide = null;
            }
            outgoing.setTranslateX(0);
            outgoing.setOpacity(0);
            front = incoming;
            back = outgoing;
        });
        animation.play();
    }

    /** Stops the timer and removes the slide nodes, scenes and listeners. */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        pageVisible = false;
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        if (slide != null) {
            slide.stop();
            slide = null;
        }
        if (stage != null) {
            stage.sceneProperty().removeListener(sceneListener);
            if (front != null) {
                stage.getChildren().remove(front);
            }
            if (back != null) {
                stage.getChildren().remove(back);
            }
            if (stage.getChildren().isEmpty()) {
                stage.getChildren().clear();
            }
        }
        front = null;
        back = null;
        posters.clear();
    }

    private static String style(String url) {
        return "-fx-background-image: url(\"" + url + "\");"
                + "-fx-background-size: cover;"
                + "-fx-background-position: center center;"
                + "-fx-background-repeat: no-repeat;";
    }

    /** Every picture in the resource folder, in stable order. */
    private static List<String> posterUrls(String resourceDir) {
        String dir = resourceDir.endsWith("/") ? resourceDir : resourceDir + "/";
        List<String> urls = new ArrayList<>();
        URL directory = PosterSlideshow.class.getResource(dir);
        if (directory != null && "file".equalsIgnoreCase(directory.getProtocol())) {
            try (Stream<Path> files = Files.list(Path.of(directory.toURI()))) {
                files.filter(Files::isRegularFile)
                        .map(path -> path.getFileName().toString())
                        .filter(PosterSlideshow::isPicture)
                        .sorted()
                        .forEach(name -> {
                            URL url = PosterSlideshow.class.getResource(dir + name);
                            if (url != null) {
                                urls.add(url.toExternalForm());
                            }
                        });
                if (!urls.isEmpty()) {
                    return urls;
                }
            } catch (Exception ignored) {
                // Fall through to the source-tree lookup.
            }
        }
        Path source = Path.of("src/main/resources" + dir);
        if (Files.isDirectory(source)) {
            try (Stream<Path> files = Files.list(source)) {
                files.filter(Files::isRegularFile)
                        .map(path -> path.getFileName().toString())
                        .filter(PosterSlideshow::isPicture)
                        .sorted()
                        .forEach(name -> urls.add(source.resolve(name).toUri().toString()));
            } catch (Exception ignored) {
                // No posters: the dark background stays empty.
            }
        }
        return urls;
    }

    private static boolean isPicture(String name) {
        return name != null && name.toLowerCase(Locale.ROOT)
                .matches(".*\\.(png|jpe?g|gif)$");
    }
}
