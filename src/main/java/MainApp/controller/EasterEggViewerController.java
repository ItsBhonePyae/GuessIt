package MainApp.controller;

import MainApp.dao.EasterEggDao;
import MainApp.util.Icons;
import MainApp.util.MediaPath;
import MainApp.util.ModalPositioning;
import MainApp.util.Theme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.TextAlignment;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;
import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer;
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface;
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/** Video player and title reveal dialog for the hidden Easter Egg asset. */
public final class EasterEggViewerController {

    private static final long SKIP_MS = 10_000;

    @FXML private VBox card;
    @FXML private HBox headerRow;
    @FXML private HBox revealRow;
    @FXML private StackPane videoFrame;
    @FXML private ImageView videoView;
    @FXML private Label videoStatus;
    @FXML private Button closeButton;
    @FXML private Button skipBackButton;
    @FXML private Button playPauseButton;
    @FXML private Button skipForwardButton;
    @FXML private Button fullscreenButton;
    @FXML private Button revealButton;
    @FXML private Slider timelineSlider;
    @FXML private Label currentTimeLabel;
    @FXML private Label durationTimeLabel;

    private EasterEggDao.EasterEgg egg;
    private Stage stage;

    private MediaPlayerFactory factory;
    private EmbeddedMediaPlayer mediaPlayer;
    private PixelBuffer<ByteBuffer> pixelBuffer;
    private WritableImage frameImage;
    private Rectangle videoClip;
    private int bufferWidth;
    private int bufferHeight;
    private Timeline statusPoll;

    private volatile boolean disposed;
    private boolean hasMedia;
    private boolean ended;
    private boolean updatingSlider;
    private long durationMs;
    private long currentMs;
    private boolean started;

    @FXML
    private void initialize() {
        Icons.on(closeButton, Feather.X, 18);
        Icons.on(skipBackButton, Feather.REWIND, 16);
        Icons.on(playPauseButton, Feather.PLAY, 20);
        Icons.on(skipForwardButton, Feather.FAST_FORWARD, 16);
        Icons.on(fullscreenButton, Feather.MAXIMIZE, 16);
        Icons.on(revealButton, Feather.EYE, 16);

        timelineSlider.setMin(0);
        timelineSlider.setMax(1);
        timelineSlider.setValue(0);
        timelineSlider.setDisable(true);
        timelineSlider.valueProperty().addListener((obs, old, value) -> {
            if (updatingSlider || !hasMedia || durationMs <= 0) {
                return;
            }
            long target = Math.round(value.doubleValue() * durationMs);
            seekTo(target);
        });

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(videoFrame.widthProperty());
        clip.heightProperty().bind(videoFrame.heightProperty());
        clip.setArcWidth(32);
        clip.setArcHeight(32);
        videoClip = clip;
        videoFrame.setClip(clip);
        videoView.fitWidthProperty().bind(videoFrame.widthProperty());
        videoView.fitHeightProperty().bind(videoFrame.heightProperty());
    }

    void init(EasterEggDao.EasterEgg egg, Stage stage) {
        this.egg = egg;
        this.stage = stage;
        stage.setFullScreenExitKeyCombination(KeyCombination.NO_MATCH);
        stage.fullScreenProperty().addListener((obs, was, is) -> updateFullscreenUi(is));
        stage.showingProperty().addListener((obs, was, showing) -> {
            if (showing) {
                startPlayback();
            } else {
                dispose();
            }
        });
    }

    private void startPlayback() {
        if (started || egg == null) {
            return;
        }
        started = true;
        Path video = MediaPath.resolve(egg.filePath());
        if (!Files.isRegularFile(video)) {
            playbackError("Video file not found.");
            return;
        }
        try {
            factory = new MediaPlayerFactory("--no-video-title-show");
            mediaPlayer = factory.mediaPlayers().newEmbeddedMediaPlayer();
            mediaPlayer.videoSurface().set(new CallbackVideoSurface(
                    new FxBufferFormat(), new FxRender(), true,
                    VideoSurfaceAdapters.getVideoSurfaceAdapter()));
            mediaPlayer.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {
                @Override
                public void playing(MediaPlayer mp) {
                    Platform.runLater(() -> setPlayingState(true));
                }

                @Override
                public void paused(MediaPlayer mp) {
                    Platform.runLater(() -> setPlayingState(false));
                }

                @Override
                public void finished(MediaPlayer mp) {
                    Platform.runLater(() -> onFinished());
                }

                @Override
                public void lengthChanged(MediaPlayer mp, long len) {
                    Platform.runLater(() -> updateDuration(len));
                }

                @Override
                public void error(MediaPlayer mp) {
                    Platform.runLater(() -> playbackError("Could not play this video."));
                }
            });
            hasMedia = true;
            videoStatus.setText("Loading video\u2026");
            videoStatus.setVisible(true);
            mediaPlayer.media().play(video.toAbsolutePath().toString());
            statusPoll = new Timeline(new KeyFrame(Duration.millis(100), e -> pollStatus()));
            statusPoll.setCycleCount(Animation.INDEFINITE);
            statusPoll.play();
        } catch (Throwable t) {
            disposeVlc();
            playbackError("Video player is unavailable.");
        }
    }

    private void playbackError(String message) {
        hasMedia = false;
        videoStatus.setText(message);
        videoStatus.setVisible(true);
        if (statusPoll != null) {
            statusPoll.stop();
        }
        skipBackButton.setDisable(true);
        playPauseButton.setDisable(true);
        skipForwardButton.setDisable(true);
        timelineSlider.setDisable(true);
    }

    private void setPlayingState(boolean playing) {
        FontIcon icon = iconOf(playPauseButton);
        if (icon != null) {
            icon.setIconCode(playing ? Feather.PAUSE : Feather.PLAY);
        }
        if (playing) {
            videoStatus.setVisible(false);
        }
    }

    private static FontIcon iconOf(Button button) {
        return button != null && button.getGraphic() instanceof FontIcon icon ? icon : null;
    }

    private void onFinished() {
        ended = true;
        setPlayingState(false);
        if (durationMs > 0) {
            currentMs = durationMs;
            updateTimeUi(durationMs);
        }
    }

    private void updateDuration(long len) {
        if (len <= 0) {
            return;
        }
        durationMs = len;
        durationTimeLabel.setText(formatTime(durationMs));
        timelineSlider.setDisable(false);
    }

    private void pollStatus() {
        if (disposed || mediaPlayer == null) {
            return;
        }
        try {
            long len = mediaPlayer.status().length();
            if (len > 0) {
                updateDuration(len);
            }
            long time = mediaPlayer.status().time();
            if (time < 0) {
                return;
            }
            if (timelineSlider.isValueChanging() || timelineSlider.isPressed()) {
                return;
            }
            currentMs = time;
            updateTimeUi(time);
        } catch (RuntimeException ignored) {
            // VLC can briefly report unavailable state while stopping.
        }
    }

    private void updateTimeUi(long time) {
        currentTimeLabel.setText(formatTime(time));
        if (durationMs <= 0) {
            return;
        }
        double value = Math.max(0, Math.min(1, (double) time / durationMs));
        updatingSlider = true;
        try {
            timelineSlider.setValue(value);
        } finally {
            updatingSlider = false;
        }
    }

    private static String formatTime(long millis) {
        long total = Math.max(0, millis) / 1000;
        return String.format("%d:%02d", total / 60, total % 60);
    }

    private void seekTo(long targetMs) {
        if (!hasMedia || mediaPlayer == null || durationMs <= 0) {
            return;
        }
        long target = Math.max(0, Math.min(targetMs, durationMs));
        ended = false;
        currentMs = target;
        try {
            mediaPlayer.controls().setTime(target);
        } catch (RuntimeException ignored) {
            return;
        }
        updateTimeUi(target);
    }

    @FXML
    private void togglePlay() {
        if (!hasMedia || mediaPlayer == null) {
            return;
        }
        try {
            if (mediaPlayer.status().isPlaying()) {
                mediaPlayer.controls().setPause(true);
                setPlayingState(false);
            } else {
                if (ended) {
                    ended = false;
                    currentMs = 0;
                    updateTimeUi(0);
                    mediaPlayer.controls().setTime(0);
                }
                mediaPlayer.controls().play();
                setPlayingState(true);
            }
        } catch (RuntimeException ignored) {
        }
    }

    @FXML
    private void skipBack() {
        skipBy(-SKIP_MS);
    }

    @FXML
    private void skipForward() {
        skipBy(SKIP_MS);
    }

    @FXML
    private void toggleFullscreen() {
        if (stage == null) {
            return;
        }
        stage.setFullScreen(!stage.isFullScreen());
    }

    /** Exits fullscreen on Escape; returns false when the viewer is windowed. */
    boolean exitFullscreenIfActive() {
        if (stage != null && stage.isFullScreen()) {
            stage.setFullScreen(false);
            return true;
        }
        return false;
    }

    private void updateFullscreenUi(boolean fullscreen) {
        if (card == null) {
            return;
        }
        if (fullscreen) {
            if (!card.getStyleClass().contains("fullscreen")) {
                card.getStyleClass().add("fullscreen");
            }
        } else {
            card.getStyleClass().remove("fullscreen");
        }
        card.setMaxWidth(fullscreen ? Double.MAX_VALUE : 720);
        card.setMaxHeight(fullscreen ? Double.MAX_VALUE : 630);
        if (headerRow != null) {
            headerRow.setVisible(!fullscreen);
            headerRow.setManaged(!fullscreen);
        }
        if (revealRow != null) {
            revealRow.setVisible(!fullscreen);
            revealRow.setManaged(!fullscreen);
        }
        if (videoClip != null) {
            int arc = fullscreen ? 0 : 32;
            videoClip.setArcWidth(arc);
            videoClip.setArcHeight(arc);
        }
        FontIcon icon = iconOf(fullscreenButton);
        if (icon != null) {
            icon.setIconCode(fullscreen ? Feather.MINIMIZE : Feather.MAXIMIZE);
        }
    }

    /** Keyboard shortcuts while the video viewer is focused. */
    void handleShortcut(KeyCode code) {
        switch (code) {
            case SPACE -> togglePlay();
            case LEFT -> skipBack();
            case RIGHT -> skipForward();
            default -> {
            }
        }
    }

    private void skipBy(long deltaMs) {
        if (!hasMedia || mediaPlayer == null || durationMs <= 0) {
            return;
        }
        try {
            long reported = mediaPlayer.status().time();
            if (reported >= 0) {
                currentMs = reported;
            }
        } catch (RuntimeException ignored) {
        }
        seekTo(currentMs + deltaMs);
    }

    @FXML
    private void revealTitle() {
        if (egg == null || stage == null) {
            return;
        }
        String title = egg.title() == null || egg.title().isBlank()
                ? "Untitled" : egg.title();

        Stage dialog = new Stage(StageStyle.TRANSPARENT);
        dialog.initOwner(stage);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("Easter Egg Title");

        Label kicker = new Label("EASTER EGG REVEALED");
        kicker.getStyleClass().add("easter-reveal-kicker");
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("easter-reveal-title");
        titleLabel.setWrapText(true);
        titleLabel.setTextAlignment(TextAlignment.CENTER);
        titleLabel.setAlignment(Pos.CENTER);
        titleLabel.setMaxWidth(380);
        Label hint = new Label("You found the hidden title.");
        hint.getStyleClass().add("easter-reveal-hint");

        Button close = new Button("Close");
        close.getStyleClass().add("easter-reveal-close");
        close.setDefaultButton(true);
        close.setOnAction(event -> dialog.close());

        VBox card = new VBox(12, kicker, titleLabel, hint, close);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("easter-reveal-card");
        card.setMaxWidth(430);

        StackPane root = new StackPane(card);
        root.getStyleClass().add("easter-reveal-root");

        Scene scene = new Scene(root, 520, 330, Color.TRANSPARENT);
        Theme.apply(scene);
        String css = EasterEggViewerController.class
                .getResource("/fxml/MainApp/EasterEggViewer.css").toExternalForm();
        if (!scene.getStylesheets().contains(css)) {
            scene.getStylesheets().add(css);
        }
        scene.setOnKeyPressed(event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                dialog.close();
            }
        });
        ModalPositioning.configureModal(dialog, scene, stage);
        dialog.showAndWait();
    }

    @FXML
    private void closeViewer() {
        if (stage != null) {
            stage.close();
        }
    }

    private void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        if (statusPoll != null) {
            statusPoll.stop();
        }
        pixelBuffer = null;
        frameImage = null;
        disposeVlc();
    }

    private void disposeVlc() {
        EmbeddedMediaPlayer mp = mediaPlayer;
        MediaPlayerFactory f = factory;
        mediaPlayer = null;
        factory = null;
        hasMedia = false;
        if (mp == null && f == null) {
            return;
        }
        new Thread(() -> {
            try {
                if (mp != null) {
                    mp.controls().stop();
                    mp.release();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (f != null) {
                    f.release();
                }
            } catch (Throwable ignored) {
            }
        }, "easter-egg-vlc-release").start();
    }

    /** Buffer format matching the CPU-rendered JavaFX ImageView. */
    private final class FxBufferFormat implements BufferFormatCallback {
        @Override
        public BufferFormat getBufferFormat(int sourceWidth, int sourceHeight) {
            bufferWidth = Math.max(2, sourceWidth & ~1);
            bufferHeight = Math.max(2, sourceHeight & ~1);
            return new RV32BufferFormat(bufferWidth, bufferHeight);
        }

        @Override
        public void allocatedBuffers(ByteBuffer[] buffers) {
            pixelBuffer = new PixelBuffer<>(bufferWidth, bufferHeight, buffers[0],
                    PixelFormat.getByteBgraPreInstance());
            frameImage = new WritableImage(pixelBuffer);
            WritableImage image = frameImage;
            Platform.runLater(() -> {
                if (videoView != null && !disposed) {
                    videoView.setImage(image);
                }
            });
        }
    }

    /** Pushes each decoded VLC frame into the JavaFX pixel buffer. */
    private final class FxRender implements RenderCallback {
        @Override
        public void display(MediaPlayer mp, ByteBuffer[] nativeBuffers,
                            BufferFormat bufferFormat) {
            PixelBuffer<ByteBuffer> buffer = pixelBuffer;
            if (buffer != null && !disposed) {
                Platform.runLater(() -> buffer.updateBuffer(b -> null));
            }
        }
    }
}
