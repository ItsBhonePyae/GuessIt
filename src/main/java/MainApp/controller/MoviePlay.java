package MainApp.controller;

import atlantafx.base.controls.Popover;
import MainApp.dao.GCoinDao;
import MainApp.model.QuestionOption;
import MainApp.util.AudioWaveform;
import MainApp.util.PageLifecycle;
import MainApp.util.PlayerTheme;
import MainApp.util.Skeleton;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.scene.input.KeyEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.CacheHint;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GuessIt - movie round screen (MoviePlay.fxml).
 *
 * Needs: JavaFX 17+, vlcj 4.8.x (VLC installed), AtlantaFX base 2.x (Popover).
 *
 * Usage from your game flow:
 * <pre>
 *   controller.setListener(new MoviePlayController.RoundListener() { ... });
 *   controller.startRound(1, 5, List.of(Path.of("videos/m1_s1.mp4"),
 *                                       Path.of("videos/m1_s2.mp4"),
 *                                       Path.of("videos/m1_s3.mp4")));
 * </pre>
 */
public class MoviePlay implements PageLifecycle {

    // ------------------------------------------------------------------
    //  Game rules - change these numbers to tune the points system
    // ------------------------------------------------------------------
    private static final int  BASE_POINTS        = 10_000;
    private static final int  DEFAULT_ROUND_SECONDS = 60;
    private static final int[] TIMELINE_COST     = {1_000, 1_500};   // 3s -> 5s, 5s -> full clip
    private static final long[] TIMELINE_STEP_MS = {3000, 5000}; // the 3s and 5s marks
    private static final int  SCENE_CHANGE_COST  = 1_500;
    /** G-Coins charged from the player's wallet for each hint. */
    private static final int  HINT_COIN_COST     = 5;
    private static final int  MAX_CHOICES        = 6;   // 2 columns x 3 rows
    /** true: every new scene starts again at the 3s mark. false: keeps the unlocked length. */
    private static final boolean RESET_TIMELINE_ON_NEW_SCENE = true;
    private static final long SEEK_STEP_MS       = 3000;

    private static final String MODE_CHOICE = "multiple_choice";
    private static final String MODE_SEARCH = "search";

    private static final String PLAY_PATH  = "M8 5v14l11-7z";
    private static final String PAUSE_PATH = "M6 4h4v16H6zM14 4h4v16h-4z";

    private static final double TRACK_X = 12, SEG_Y = 15, SEG_H = 12;

    /** Quality = the resolution the video is rendered at (lower = softer picture, lighter on the CPU). */
    private enum Quality {
        ORIGINAL("Original", 0), P1080("1080p", 1080), P720("720p", 720), P480("480p", 480), P360("360p", 360);
        final String label; final int maxHeight;
        Quality(String label, int maxHeight) { this.label = label; this.maxHeight = maxHeight; }
        static Quality fromLabel(String s) {
            for (Quality q : values()) if (q.label.equals(s)) return q;
            return ORIGINAL;
        }
    }

    /** A scene the round will show, together with its database id. */
    public record SceneEntry(int sceneId, Path path) {
    }

    /** Everything the game host passes in before a round starts. */
    public record RoundConfig(
            long roundId,
            int roundNumber,
            int totalRounds,
            String mode,
            List<SceneEntry> scenes,
            List<String> hints,
            List<QuestionOption> options,
            List<String> suggestions,
            int contentId,
            long cacheId,
            int seconds,
            int currentStreak,
            String contentType,
            String posterFile,
            AnswerValidator validator,
            int userId) {

        /** Keeps non-account callers (e.g. the tutorial) on a guest wallet. */
        public RoundConfig(long roundId, int roundNumber, int totalRounds, String mode,
                           List<SceneEntry> scenes, List<String> hints,
                           List<QuestionOption> options, List<String> suggestions,
                           int contentId, long cacheId, int seconds, int currentStreak,
                           String contentType, String posterFile, AnswerValidator validator) {
            this(roundId, roundNumber, totalRounds, mode, scenes, hints, options,
                    suggestions, contentId, cacheId, seconds, currentStreak, contentType,
                    posterFile, validator, 0);
        }

        public boolean isSong() {
            return "song".equalsIgnoreCase(contentType);
        }
    }

    /** The game flow implements this to react to what the player does. All methods are optional. */
    public interface RoundListener {
        default void onLeave() {}
        default void onChooseAnswer(int pointsAvailable, int sceneNumber, int secondsLeft) {}
        default void onSkip() {}
        default void onTimeUp() {}
        /** Called when the player presses "Next round" after seeing the answer. */
        default void onRoundComplete(GameRoundResult result) {}
    }

    // ------------------------------------------------------------------
    //  FXML
    // ------------------------------------------------------------------
    @FXML private BorderPane rootPane, topBar, controlsBar;
    @FXML private VBox mediaBorder, settingsContent, qualitySection;
    @FXML private HBox songHeaderBox;
    @FXML private Button leaveButton, moreTimelineButton, changeSceneButton, backButton, playButton,
            forwardButton, chooseAnswerButton, skipTextButton, settingsButton, hintButton,
            submitSearchButton, nextRoundButton, closeAnswerButton;
    @FXML private Label lblRound, lblGameContent, lblTimer, lblPointPerRound, lblSceneCount, lblPreviewNote,
            lblPenaltyToast, lblLimitHint, lblDuration, lbl3s, lbl5s, lblFull, lblStreak, lblHint,
            lblAnswerPrompt, lblAnswerSub, lblAnswerFeedback, lblPerfect;
    @FXML private Pane clapperBar, timelinePane, confettiLayer;
    @FXML private javafx.scene.canvas.Canvas waveCanvas;
    @FXML private Region clapperBase, clapperShade, clapperFlash, filmTrack, filmProgress,
            seg3s, seg5s, segFull, playheadOuter, playheadInner;
    @FXML private SVGPath clapperStripes, sprocketHoles, playIcon;
    @FXML private Line clapperTopline, sep3s, sep5s;
    @FXML private StackPane mediaStack, loadingBox, answerOverlay;
    @FXML private GridPane choiceGrid;
    @FXML private VBox answerCard;
    @FXML private HBox searchBox;
    @FXML private TextField searchField;
    @FXML private ListView<String> suggestionList;
    @FXML private ImageView videoView;
    @FXML private StackPane countdownOverlay;
    @FXML private Label countdownLabel;    @FXML private Slider volumeSlider;
    @FXML private ToggleButton loopToggle;
    @FXML private ToggleGroup speedGroup, qualityGroup;

    // ------------------------------------------------------------------
    //  State
    // ------------------------------------------------------------------
    private MediaPlayerFactory factory;
    private EmbeddedMediaPlayer mediaPlayer;
    private PixelBuffer<ByteBuffer> pixelBuffer;
    private WritableImage frameImage;
    private int bufW, bufH;

    private RoundListener listener = new RoundListener() {};
    private RoundConfig config;
    private List<SceneEntry> scenes = List.of();
    private List<String> hints = List.of();
    private int hintIndex;
    private String mode = MODE_SEARCH;
    private int userId;
    private String revealedAnswerTitle = "";
    private AnswerValidator answerValidator;
    private boolean song;
    private HBox songStage;
    private ImageView albumView;
    private RotateTransition vinylSpin;
    private Skeleton.Shine videoShine;
    private Circle songThumb;
    private double[] wavePeaks;
    private long waveToken;
    private final java.util.Map<String, double[]> waveCache = new java.util.HashMap<>();
    /** Multiple-choice options for this round, in the server-provided order. */
    private final List<QuestionOption> roundOptions = new ArrayList<>();
    private int sceneIndex;
    private int timelineLevel;           // 0 = 3s, 1 = 5s, 2 = full clip
    private int pointsAvailable = BASE_POINTS;
    private int secondsLeft = DEFAULT_ROUND_SECONDS;
    private int secondsPerRound = DEFAULT_ROUND_SECONDS;
    private int currentStreak;
    private boolean roundLocked = true;  // true = nothing can be pressed (no round / time up / answering)
    private boolean answered;
    private GameRoundResult lastResult;
    private long roundStartNanos;
    private List<String> suggestions = List.of();
    private boolean fillingFromSuggestion;
    private Integer selectedPosition;
    private String selectedGuess;

    private boolean hasMedia, ended, atLimit, loop, pendingPause;
    private volatile boolean disposed;
    private final AtomicBoolean frameQueued = new AtomicBoolean();
    private long durationMs, currentMs;
    private float speed = 1f;
    private Quality quality = Quality.ORIGINAL;
    private double lastSprocketWidth = -1;
    private double lastClapperWidth = -1;
    private double lastTimelineWidth = -1;
    private String lastTimeText = "";

    private final IntegerProperty displayedPoints = new SimpleIntegerProperty(BASE_POINTS);
    private Timeline roundTimer, pointsTween;
    private ParallelTransition toastAnim;
    private Popover settingsPopover;

    // 3-2-1 countdown that holds the clip before a round starts.
    private final GaussianBlur countdownBlur = new GaussianBlur(26);
    private Timeline countdownTimeline;
    private boolean countdownActive;
    private boolean countdownHold;
    /** In the how-to-play tour the clock loops instead of ending the demo round. */
    private boolean tutorialTimer;
    private final List<Animation> transientAnimations = new ArrayList<>();
    private EventHandler<KeyEvent> escapeFilter;
    private EventHandler<KeyEvent> spaceFilter;
    private javafx.scene.Scene keyFilterScene;

    /** Throttled to ~30 fps so the playhead glides instead of stepping. */
    private final Timeline frameLoop = new Timeline(new KeyFrame(Duration.millis(33), e -> onFrame()));
    { frameLoop.setCycleCount(Animation.INDEFINITE); }

    // ==================================================================
    //  Init
    // ==================================================================
    @FXML
    private void initialize() {
        buildClapper();
        buildSongStage();
        songThumb = new Circle(7);
        songThumb.getStyleClass().add("song-thumb");
        songThumb.setVisible(false);
        songThumb.setMouseTransparent(true);
        timelinePane.getChildren().add(songThumb);
        buildTimelineHandlers();
        buildPlayer();
        buildSettings();
        buildTimers();

        displayedPoints.addListener((o, a, v) ->
                lblPointPerRound.setText(String.format(Locale.US, "%,d points available", v.intValue())));
        lblPointPerRound.setText(String.format(Locale.US, "%,d points available", BASE_POINTS));
        lblStreak.setText("Streak 0");
        updateHintButton();
        answerOverlay.setVisible(false);
        answerOverlay.setManaged(false);
        lblPerfect.setVisible(false);
        lblHint.setVisible(false);

        volumeSlider.valueProperty().addListener((o, a, v) -> {
            if (mediaPlayer != null) {
                mediaPlayer.audio().setVolume(v.intValue());
            }
        });
        mediaPlayer.audio().setVolume((int) volumeSlider.getValue());

        suggestionList.setItems(FXCollections.observableArrayList());
        suggestionList.getSelectionModel().selectedItemProperty().addListener((o, old, selected) -> {
            if (selected == null || fillingFromSuggestion) return;
            String title = titleOf(selected);
            fillingFromSuggestion = true;
            searchField.setText(title);
            searchField.positionCaret(title.length());
            hideSuggestions();
            fillingFromSuggestion = false;
        });
        suggestionList.setOnMouseClicked(event -> {
            String typed = searchField.getText();
            if (typed != null && !typed.isBlank() && answerOverlay.isVisible()) {
                submitAnswer(typed);
            }
        });
        searchField.textProperty().addListener((o, old, typed) -> {
            if (!fillingFromSuggestion) updateSuggestions(typed);
        });
        searchField.setOnKeyPressed(event -> {
            switch (event.getCode()) {
                case DOWN -> {
                    if (!suggestionList.isVisible() || suggestionList.getItems().isEmpty()) return;
                    suggestionList.getSelectionModel().selectNext();
                    event.consume();
                }
                case UP -> {
                    if (!suggestionList.isVisible() || suggestionList.getItems().isEmpty()) return;
                    suggestionList.getSelectionModel().selectPrevious();
                    event.consume();
                }
                case ESCAPE -> hideSuggestions();
                case ENTER -> {
                    String selected = suggestionList.getSelectionModel().getSelectedItem();
                    if (suggestionList.isVisible() && selected != null) {
                        chooseSuggestion(selected);
                        event.consume();
                    }
                }
                default -> { }
            }
        });

        videoView.fitWidthProperty().bind(mediaStack.widthProperty().subtract(20));
        videoView.fitHeightProperty().bind(mediaStack.heightProperty().subtract(20));
        videoView.setOpacity(0);

        StackPane loadingFill = new StackPane(Skeleton.fill());
        loadingFill.setMouseTransparent(true);
        loadingFill.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        loadingBox.getChildren().setAll(loadingFill);
        videoShine = Skeleton.shine(loadingFill);

        lblLimitHint.setOpacity(0);
        setPlayIcon(false);
        refreshButtons();
        layoutTimeline();
        // Don't start frameLoop until media is actually playing (saves CPU)

        Platform.runLater(() -> {
            if (!disposed) {
                playIntro();
            }
        });
        escapeFilter = event -> {
            if (event.getCode() != javafx.scene.input.KeyCode.ESCAPE
                    || !answerOverlay.isVisible()) {
                return;
            }
            if (suggestionList.isVisible()) {
                hideSuggestions();
            } else {
                clickCloseAnswer();
            }
            event.consume();
        };
        rootPane.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, escapeFilter);

        // Space toggles play/pause while the round is live. The filter sits on
        // the Scene so it works even when nothing (or a button such as Leave)
        // holds focus, and it stops Space from activating that button.
        rootPane.setFocusTraversable(true);
        spaceFilter = event -> {
            if (event.getCode() != javafx.scene.input.KeyCode.SPACE) {
                return;
            }
            if (isTypingTarget()) {
                return;
            }
            if (answerOverlay.isVisible()) {
                if (isInsideAnswerOverlay()) {
                    // Let the answer card's own buttons / fields handle Space.
                    return;
                }
                // Never let Space reach a control behind the answer card.
                event.consume();
                return;
            }
            event.consume();
            if (event.getEventType() == javafx.scene.input.KeyEvent.KEY_PRESSED
                    && !countdownActive
                    && hasMedia
                    && !roundLocked) {
                clickPlayPause();
            }
        };
        rootPane.sceneProperty().addListener((obs, oldScene, scene) -> {
            if (oldScene != null) {
                detachKeyFilters(oldScene);
            }
            if (scene != null) {
                keyFilterScene = scene;
                scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, spaceFilter);
                scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, spaceFilter);
                Platform.runLater(this::focusGameSurface);
            }
        });
    }

    /** Removes the scene-level Space filter when this screen leaves the stage. */
    private void detachKeyFilters(javafx.scene.Scene scene) {
        if (scene == null) {
            return;
        }
        if (spaceFilter != null) {
            scene.removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, spaceFilter);
            scene.removeEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, spaceFilter);
        }
        if (keyFilterScene == scene) {
            keyFilterScene = null;
        }
    }

    /** True when the focused control is a text field (Space must type a space there). */
    private boolean isTypingTarget() {
        if (rootPane == null || rootPane.getScene() == null) {
            return false;
        }
        return rootPane.getScene().getFocusOwner() instanceof TextInputControl;
    }

    /** True when keyboard focus is inside the answer overlay (its controls stay usable). */
    private boolean isInsideAnswerOverlay() {
        if (rootPane == null || rootPane.getScene() == null || answerOverlay == null) {
            return false;
        }
        Node focus = rootPane.getScene().getFocusOwner();
        for (Node node = focus; node != null; node = node.getParent()) {
            if (node == answerOverlay) {
                return true;
            }
        }
        return false;
    }

    /** Keeps initial focus off Leave so accidental Space/Enter cannot abandon the match. */
    private void focusGameSurface() {
        if (disposed || rootPane == null || rootPane.getScene() == null
                || answerOverlay.isVisible()) {
            return;
        }
        rootPane.requestFocus();
    }

    private void buildClapper() {
        Rectangle clip = new Rectangle(0, 30);
        clip.widthProperty().bind(clapperBar.widthProperty());
        clapperBar.setClip(clip);
        clapperBase.prefWidthProperty().bind(clapperBar.widthProperty());
        clapperShade.prefWidthProperty().bind(clapperBar.widthProperty());
        clapperFlash.prefWidthProperty().bind(clapperBar.widthProperty());
        clapperTopline.endXProperty().bind(clapperBar.widthProperty());
        clapperBar.widthProperty().addListener((o, a, w) -> {
            double nw = w.doubleValue();
            if (Math.abs(nw - lastClapperWidth) < 2) return; // skip tiny changes
            lastClapperWidth = nw;
            clapperStripes.setContent(stripePath(nw));
        });
    }

    /**
     * Song rounds show a spinning record next to the album cover instead of a
     * movie frame, so this stage is built once and toggled per round.
     */
    private void buildSongStage() {
        StackPane vinyl = new StackPane();
        vinyl.setMinSize(200, 200);
        vinyl.setPrefSize(200, 200);
        vinyl.setMaxSize(200, 200);
        Circle disc = new Circle(100);
        disc.getStyleClass().add("song-vinyl-disc");
        Circle grooveOuter = new Circle(78);
        grooveOuter.getStyleClass().add("song-vinyl-groove");
        Circle grooveInner = new Circle(56);
        grooveInner.getStyleClass().add("song-vinyl-groove");
        Circle label = new Circle(26);
        label.getStyleClass().add("song-vinyl-label");
        Circle hole = new Circle(4);
        hole.getStyleClass().add("song-vinyl-hole");
        vinyl.getChildren().addAll(disc, grooveOuter, grooveInner, label, hole);

        StackPane vinylHalf = new StackPane(vinyl);
        vinylHalf.getStyleClass().add("song-vinyl-half");
        vinylHalf.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(vinylHalf, Priority.ALWAYS);

        albumView = new ImageView();
        albumView.setPreserveRatio(true);
        albumView.setSmooth(true);
        albumView.setMouseTransparent(true);

        Label placeholder = new Label("\u266a");
        placeholder.getStyleClass().add("song-album-placeholder");

        StackPane albumHalf = new StackPane(placeholder, albumView);
        albumHalf.getStyleClass().add("song-album-half");
        albumHalf.setPadding(new Insets(26));
        albumHalf.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(albumHalf, Priority.ALWAYS);
        Rectangle albumClip = new Rectangle();
        albumClip.setArcWidth(24);
        albumClip.setArcHeight(24);
        albumClip.widthProperty().bind(albumHalf.widthProperty());
        albumClip.heightProperty().bind(albumHalf.heightProperty());
        albumHalf.setClip(albumClip);
        albumView.fitWidthProperty().bind(albumHalf.widthProperty().subtract(52));
        albumView.fitHeightProperty().bind(albumHalf.heightProperty().subtract(52));

        songStage = new HBox(10, vinylHalf, albumHalf);
        songStage.getStyleClass().add("song-stage");
        songStage.setAlignment(Pos.CENTER);
        songStage.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        songStage.setVisible(false);
        songStage.setManaged(false);
        mediaStack.getChildren().add(0, songStage);

        vinylSpin = new RotateTransition(Duration.seconds(5), vinyl);
        vinylSpin.setByAngle(360);
        vinylSpin.setCycleCount(Animation.INDEFINITE);
        vinylSpin.setInterpolator(Interpolator.LINEAR);
    }

    /** Applies the movie or song chrome for the round that is about to start. */
    private void applyContentTypeUi() {
        lblGameContent.setText(song ? "Song Guessing" : "Movie Guessing");
        clapperBar.setVisible(!song);
        clapperBar.setManaged(!song);
        songHeaderBox.setVisible(song);
        songHeaderBox.setManaged(song);
        changeSceneButton.setVisible(!song);
        changeSceneButton.setManaged(!song);
        qualitySection.setVisible(!song);
        qualitySection.setManaged(!song);
        lblSceneCount.setVisible(!song);
        videoView.setVisible(!song);
        songStage.setVisible(song);
        songStage.setManaged(song);
        waveCanvas.setVisible(song);
        timelinePane.getStyleClass().remove("timeline-song");
        if (song) {
            timelinePane.getStyleClass().add("timeline-song");
        }
        searchField.setPromptText(song
                ? "Type the song title\u2026" : "Type the movie title\u2026");
        if (!song && vinylSpin != null) {
            vinylSpin.stop();
        }
    }

    /** Reads the waveform in the background so a long track never freezes the round. */
    private void loadWaveform(Path clip) {
        String key = clip.toAbsolutePath().toString();
        double[] cached = waveCache.get(key);
        if (cached != null) {
            wavePeaks = cached;
            layoutTimeline();
            return;
        }
        long token = ++waveToken;
        wavePeaks = null;
        Task<double[]> task = new Task<>() {
            @Override protected double[] call() {
                return AudioWaveform.peaks(clip.toFile(), 240);
            }
        };
        task.setOnSucceeded(event -> {
            if (disposed || token != waveToken) return;
            wavePeaks = task.getValue();
            if (wavePeaks != null) {
                waveCache.put(key, wavePeaks);
            }
            layoutTimeline();
        });
        Thread thread = new Thread(task, "audio-waveform");
        thread.setDaemon(true);
        thread.start();
    }

    /** Draws the audio wave inside the film track: short bars around the middle. */
    private void drawWaveform(double width) {
        waveCanvas.setWidth(Math.max(1, width));
        waveCanvas.setHeight(56);
        GraphicsContext g = waveCanvas.getGraphicsContext2D();
        g.clearRect(0, 0, width, 56);
        if (!song) return;
        double left = trackLeft();
        double track = trackWidth();
        double centerY = 21;
        double unlockedX = durationMs > 0 ? xAt(allowedMs()) : left;
        // Dark palette only; the old black & white theme was retired.
        Color bright = Color.web("#e0bb72", 0.85);
        Color dim = Color.web("#6f6042", 0.3);
        // Unlocked part of the line is bright, the rest stays dim.
        g.setLineWidth(2);
        g.setStroke(bright);
        g.strokeLine(left, centerY, unlockedX, centerY);
        g.setStroke(dim);
        g.strokeLine(unlockedX, centerY, left + track, centerY);
        if (wavePeaks == null || wavePeaks.length == 0) return;
        int count = wavePeaks.length;
        double step = track / count;
        double bar = Math.max(1.5, step * 0.55);
        for (int i = 0; i < count; i++) {
            boolean unlocked = durationMs <= 0
                    || (i + 0.5) / count * durationMs <= allowedMs();
            g.setFill(unlocked ? bright : dim);
            double height = 4 + Math.min(1, Math.max(0, wavePeaks[i])) * 22;
            g.fillRoundRect(left + i * step, centerY - height / 2, bar, height, bar, bar);
        }
    }

    /** Slanted clapper stripes, same pattern as the old hard-coded SVG, but for any width. */    private static String stripePath(double width) {
        StringBuilder sb = new StringBuilder();
        for (double x = -39; x < width + 54; x += 54) {
            sb.append("M ").append(x).append(" 0 L ").append(x + 28.08).append(" 0 L ")
                    .append(x + 13.08).append(" 28 L ").append(x - 15).append(" 28 Z ");
        }
        return sb.toString();
    }

    private void buildTimelineHandlers() {
        timelinePane.widthProperty().addListener((o, a, b) -> {
            double nw = b.doubleValue();
            if (Math.abs(nw - lastTimelineWidth) < 2) return;
            lastTimelineWidth = nw;
            layoutTimeline();
        });
        timelinePane.setOnMousePressed(this::seekFromMouse);
        timelinePane.setOnMouseDragged(this::seekFromMouse);
    }

    // ------------------------------------------------------------------
    //  Video player (vlcj) - frames are drawn into the ImageView
    // ------------------------------------------------------------------
    private void buildPlayer() {
        factory = new MediaPlayerFactory("--no-video-title-show");
        mediaPlayer = factory.mediaPlayers().newEmbeddedMediaPlayer();
        mediaPlayer.videoSurface().set(new CallbackVideoSurface(
                new FxBufferFormat(), new FxRender(), true, VideoSurfaceAdapters.getVideoSurfaceAdapter()));

        mediaPlayer.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {
            @Override public void playing(MediaPlayer mp)  { Platform.runLater(() -> { if (!disposed) onPlaying(); }); }
            @Override public void paused(MediaPlayer mp)   { Platform.runLater(() -> {
                if (disposed) return;
                setPlayIcon(false);
                if (vinylSpin != null) vinylSpin.pause();
            }); }
            @Override public void finished(MediaPlayer mp) { Platform.runLater(() -> { if (!disposed) onFinished(); }); }
            @Override public void lengthChanged(MediaPlayer mp, long len) { Platform.runLater(() -> { if (!disposed) setDuration(len); }); }
            @Override public void error(MediaPlayer mp) {
                Platform.runLater(() -> {
                    if (disposed) return;
                    showLoading(false);
                    showNote("Could not play this clip");
                });
            }
        });
    }

    /** Picks the buffer size, so "Quality" really lowers the render resolution. */
    private final class FxBufferFormat implements BufferFormatCallback {
        @Override public BufferFormat getBufferFormat(int sourceWidth, int sourceHeight) {
            int w = sourceWidth, h = sourceHeight;
            int cap = quality.maxHeight;
            if (cap > 0 && sourceHeight > cap) {
                double s = (double) cap / sourceHeight;
                w = (int) Math.round(sourceWidth * s);
                h = cap;
            }
            bufW = Math.max(2, w & ~1);
            bufH = Math.max(2, h & ~1);
            return new RV32BufferFormat(bufW, bufH);
        }

        @Override public void allocatedBuffers(ByteBuffer[] buffers) {
            if (disposed) {
                return;
            }
            pixelBuffer = new PixelBuffer<>(bufW, bufH, buffers[0], PixelFormat.getByteBgraPreInstance());
            frameImage = new WritableImage(pixelBuffer);
            WritableImage img = frameImage;
            Platform.runLater(() -> {
                if (!disposed && videoView != null) {
                    videoView.setImage(img);
                }
            });
        }
    }

    private final class FxRender implements RenderCallback {
        @Override
        public void display(MediaPlayer mediaPlayer, ByteBuffer[] nativeBuffers, BufferFormat bufferFormat) {
            if (disposed || pixelBuffer == null) {
                return;
            }
            // Coalesce: one queued FX update at a time, so decoded frames are
            // dropped instead of piling up runnables faster than FX drains them.
            if (!frameQueued.compareAndSet(false, true)) {
                return;
            }
            Platform.runLater(() -> {
                frameQueued.set(false);
                if (disposed) {
                    return;
                }
                // Only update buffer if the ImageView is actually showing
                // (opacity is a JavaFX property and must be read on the FX thread).
                if (videoView == null || videoView.getOpacity() <= 0) {
                    return;
                }
                PixelBuffer<ByteBuffer> current = pixelBuffer;
                if (current == null) {
                    return;
                }
                try {
                    current.updateBuffer(b -> null);
                } catch (RuntimeException ignored) {
                    // The buffer was replaced mid-update; the next frame fixes it.
                }
            });
        }
    }

    // ------------------------------------------------------------------
    //  Settings popover (loop / speed / quality)
    // ------------------------------------------------------------------
    private void buildSettings() {
        loopToggle.selectedProperty().addListener((o, a, on) -> {
            loop = on;
            loopToggle.setText(on ? "On" : "Off");
        });

        speedGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) { old.setSelected(true); return; }   // always keep one selected
            String t = ((ToggleButton) now).getText().replace("x", "");
            speed = Float.parseFloat(t);
            if (hasMedia && mediaPlayer != null) mediaPlayer.controls().setRate(speed);
        });

        qualityGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) { old.setSelected(true); return; }
            Quality q = Quality.fromLabel(((ToggleButton) now).getText());
            if (q == quality) return;
            quality = q;
            if (hasMedia && mediaPlayer != null) { // format is picked when playback starts -> restart at same spot
                pendingPause = !mediaPlayer.status().isPlaying();
                showLoading(true);
                restartAt(currentMs);
            }
        });
    }

    @FXML
    private void clickSettings() {
        if (settingsPopover == null) {
            Parent pageRoot = rootPane.getScene() == null ? rootPane : rootPane.getScene().getRoot();
            settingsPopover = new Popover(settingsContent);
            settingsPopover.getStyleClass().add("settings-popover");
            settingsPopover.setArrowLocation(Popover.ArrowLocation.BOTTOM_CENTER);
            settingsPopover.setHeaderAlwaysVisible(false);
            settingsPopover.setDetachable(false);
            // The popover is its own window: it needs the page stylesheet on
            // its root (the bubble Path is a sibling of the content, not a
            // child of it), plus the active palette tokens. Otherwise the
            // default black border shows around the rounded card.
            settingsPopover.getRoot().getStylesheets().setAll(pageRoot.getStylesheets());
            PlayerTheme.apply(settingsPopover.getRoot());
        }
        if (settingsPopover.isShowing()) settingsPopover.hide();
        else settingsPopover.show(settingsButton);
    }

    // ------------------------------------------------------------------
    //  Round / scene flow  (public API)
    // ------------------------------------------------------------------
    public void setListener(RoundListener l) { this.listener = (l == null) ? new RoundListener() {} : l; }

    public int getPointsAvailable() { return pointsAvailable; }
    public int getSceneNumber()     { return sceneIndex + 1; }

    /** Starts a round: resets points + timer, plays the clapper animation and loads scene 1. */
    public void startRound(RoundConfig cfg) {
        config = cfg;
        scenes = List.copyOf(cfg.scenes());
        hints = List.copyOf(cfg.hints());
        hintIndex = 0;
        userId = cfg.userId();
        mode = MODE_CHOICE.equals(cfg.mode()) ? MODE_CHOICE : MODE_SEARCH;
        revealedAnswerTitle = "";
        answerValidator = cfg.validator();
        selectedPosition = null;
        selectedGuess = null;
        suggestions = cfg.suggestions() == null ? List.of() : List.copyOf(cfg.suggestions());
        song = cfg.isSong();
        applyContentTypeUi();
        currentStreak = cfg.currentStreak();
        secondsPerRound = cfg.seconds() > 0 ? cfg.seconds() : DEFAULT_ROUND_SECONDS;
        secondsLeft = secondsPerRound;
        sceneIndex = 0;
        pointsAvailable = BASE_POINTS;
        roundLocked = scenes.isEmpty();
        answered = false;
        lastResult = null;
        roundStartNanos = System.nanoTime();

        swapText(lblRound, "Round " + cfg.roundNumber() + " of " + cfg.totalRounds());
        lblStreak.setText("Streak " + currentStreak);
        if (pointsTween != null) pointsTween.stop();
        displayedPoints.set(BASE_POINTS);
        lblPointPerRound.getStyleClass().remove("points-hit");
        updateTimerLabel();
        lblTimer.getStyleClass().remove("timer-urgent");
        lblHint.setVisible(false);
        lblPerfect.setVisible(false);
        hideAnswerOverlay();
        hideSuggestions();
        buildChoices(cfg.options());
        updateHintButton();
        nextRoundButton.setText(cfg.roundNumber() >= cfg.totalRounds() ? "See results" : "Next round");

        if (!song) {
            playClap();
        }
        if (scenes.isEmpty()) {
            hasMedia = false;
            showNote("The video clips are being cut by the group members");
            refreshButtons();
            return;
        }
        if (cfg.roundNumber() <= 1) {
            // Only the first round of a match gets the countdown; the clip
            // loads (held) underneath while 3-2-1 plays.
            countdownHold = true;
            startCountdown();
            loadScene(0);
        } else {
            loadScene(0);
            roundTimer.playFromStart();
        }
    }

    /**
     * Compatibility overload used by the old standalone demo: no hints, no
     * choices and a typed answer, with the default round length.
     */
    @Deprecated
    public void startRound(int round, int totalRounds, List<Path> sceneClips) {
        List<SceneEntry> entries = new ArrayList<>();
        for (Path path : sceneClips) entries.add(new SceneEntry(0, path));
        startRound(new RoundConfig(0, round, totalRounds, MODE_SEARCH, entries,
                List.of(), List.of(), List.of(), 0, 0L, DEFAULT_ROUND_SECONDS, 0,
                "movie", null, new AnswerValidator() {
                    @Override
                    public Result verify(Integer selectedPosition, String typedGuess) {
                        return new Result(false, "");
                    }

                    @Override
                    public String correctAnswerTitle() {
                        return "";
                    }
                }));
    }

    /** Freezes the video + timer (e.g. while the answer picker is open). */
    public void pauseRound() {
        roundLocked = true;
        roundTimer.pause();
        if (hasMedia && mediaPlayer.status().isPlaying()) mediaPlayer.controls().setPause(true);
        frameLoop.stop(); // Stop frame updates when paused
        refreshButtons();
    }

    public void resumeRound() {
        roundLocked = false;
        roundTimer.play();
        refreshButtons();
    }

    /** Ends the 3-2-1 intro immediately (used by the how-to-play tour). */
    public void skipCountdown() {
        if (countdownActive) {
            finishCountdown();
        }
    }

    /** Lets the how-to-play timer tick from 1:00 and loop instead of ending the demo. */
    public void setTutorialTimer(boolean tutorial) {
        this.tutorialTimer = tutorial;
    }

    /** Pauses playback without locking the round (used by the how-to-play tour). */
    public void pauseVideo() {
        if (disposed) return;
        if (hasMedia && mediaPlayer != null && mediaPlayer.status().isPlaying()) {
            mediaPlayer.controls().setPause(true);
        }
        frameLoop.stop();
    }

    @Override
    public void onPageHidden() {
        dispose();
    }

    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        waveToken++;
        if (escapeFilter != null && rootPane != null) {
            rootPane.removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, escapeFilter);
            escapeFilter = null;
        }
        if (keyFilterScene != null) {
            detachKeyFilters(keyFilterScene);
        }
        spaceFilter = null;
        frameLoop.stop();
        if (roundTimer != null) roundTimer.stop();
        if (countdownTimeline != null) countdownTimeline.stop();
        if (pointsTween != null) pointsTween.stop();
        if (vinylSpin != null) vinylSpin.stop();
        if (videoShine != null) videoShine.dispose();
        if (toastAnim != null) toastAnim.stop();
        for (Animation animation : transientAnimations) {
            animation.stop();
        }
        transientAnimations.clear();
        if (settingsPopover != null) {
            settingsPopover.hide();
            settingsPopover = null;
        }
        if (suggestionList != null) {
            hideSuggestions();
            suggestionList.getItems().clear();
        }
        if (rootPane != null) {
            rootPane.setEffect(null);
            rootPane.setCache(false);
            rootPane.setCacheHint(CacheHint.DEFAULT);
        }
        if (countdownOverlay != null) {
            countdownOverlay.setVisible(false);
            countdownOverlay.setManaged(false);
        }
        if (loadingBox != null) {
            loadingBox.setVisible(false);
        }
        if (videoView != null) {
            videoView.setImage(null);
            videoView.setOpacity(0);
        }
        waveCache.clear();
        wavePeaks = null;
        suggestions = List.of();
        roundOptions.clear();
        hints = List.of();
        scenes = List.of();
        config = null;
        answerValidator = null;
        listener = new RoundListener() {};
        // Release the pixel buffer and callback image to free RAM.
        frameQueued.set(false);
        pixelBuffer = null;
        frameImage = null;
        EmbeddedMediaPlayer mp = mediaPlayer;
        MediaPlayerFactory f = factory;
        mediaPlayer = null;
        factory = null;
        hasMedia = false;
        if (mp != null || f != null) {
            Thread release = new Thread(() -> {
                try {
                    if (mp != null) {
                        mp.controls().stop();
                        mp.release();
                    }
                } catch (Throwable ignored) {
                    // VLC may already be shutting down.
                }
                try {
                    if (f != null) {
                        f.release();
                    }
                } catch (Throwable ignored) {
                    // Best effort.
                }
            }, "vlc-release");
            release.setDaemon(true);
            release.start();
        }
    }

    private <T extends Animation> T track(T animation) {
        if (animation != null) {
            transientAnimations.add(animation);
        }
        return animation;
    }

    private void loadScene(int index) {
        sceneIndex = index;
        if (RESET_TIMELINE_ON_NEW_SCENE || index == 0) timelineLevel = 0;
        durationMs = 0; currentMs = 0;
        ended = false; atLimit = false;
        Path clip = scenes.get(index).path();

        if (!song) {
            lblSceneCount.setText("SCENE " + (index + 1) + " OF " + scenes.size());
            popNode(lblSceneCount);
        } else {
            loadWaveform(clip);
        }
        hideLimitHint();
        videoView.setOpacity(0);
        layoutTimeline();

        if (Files.notExists(clip)) {
            hasMedia = false;
            frameLoop.stop(); // Stop frame updates when no media
            showLoading(false);
            showNote("Clip not found: " + clip.getFileName());
            refreshButtons();
            return;
        }
        hasMedia = true;
        lblPreviewNote.setVisible(false);
        showLoading(true);
        refreshButtons();
        mediaPlayer.media().play(clip.toAbsolutePath().toString());
    }

    private void restartAt(long ms) {
        ended = false; atLimit = false;
        hideLimitHint();
        mediaPlayer.media().play(scenes.get(sceneIndex).path().toAbsolutePath().toString(),
                ":start-time=" + String.format(Locale.ROOT, "%.3f", ms / 1000.0));
    }

    // ------------------------------------------------------------------
    //  3-2-1 countdown
    // ------------------------------------------------------------------

    /** Shows the countdown while the clip is loaded (and held) underneath. */
    private void startCountdown() {
        if (disposed) return;
        countdownActive = true;
        roundLocked = true;
        refreshButtons();

        countdownOverlay.setVisible(true);
        countdownOverlay.setManaged(true);
        rootPane.setCache(true);
        rootPane.setCacheHint(CacheHint.SPEED);
        rootPane.setEffect(countdownBlur);

        if (countdownTimeline != null) countdownTimeline.stop();
        countdownTimeline = new Timeline(
                new KeyFrame(Duration.ZERO, e -> showCountdownNumber("3")),
                new KeyFrame(Duration.seconds(1), e -> showCountdownNumber("2")),
                new KeyFrame(Duration.seconds(2), e -> showCountdownNumber("1")),
                new KeyFrame(Duration.seconds(3), e -> finishCountdown()));
        countdownTimeline.playFromStart();
    }

    private void showCountdownNumber(String text) {
        countdownLabel.setText(text);
        countdownLabel.setOpacity(1);
        countdownLabel.setScaleX(0.55);
        countdownLabel.setScaleY(0.55);

        ScaleTransition pop = new ScaleTransition(Duration.millis(260), countdownLabel);
        pop.setFromX(0.55);
        pop.setFromY(0.55);
        pop.setToX(1);
        pop.setToY(1);
        pop.setInterpolator(Interpolator.EASE_OUT);

        FadeTransition fade = new FadeTransition(Duration.millis(420), countdownLabel);
        fade.setFromValue(1);
        fade.setToValue(0);
        fade.setDelay(Duration.millis(480));

        track(new ParallelTransition(pop, fade)).play();
    }

    /** Lifts the blur, starts the clock and lets the held clip play. */
    private void finishCountdown() {
        if (!countdownActive) return;
        countdownActive = false;
        countdownHold = false;
        countdownOverlay.setVisible(false);
        countdownOverlay.setManaged(false);
        rootPane.setEffect(null);
        rootPane.setCache(false);

        roundLocked = scenes.isEmpty();
        refreshButtons();
        if (roundLocked) return;

        roundStartNanos = System.nanoTime();
        roundTimer.playFromStart();
        if (hasMedia) {
            mediaPlayer.controls().setTime(0);
            mediaPlayer.controls().play();
            frameLoop.play();
        }
    }

    // ------------------------------------------------------------------
    //  Player events
    // ------------------------------------------------------------------
    private void onPlaying() {
        if (disposed || mediaPlayer == null) return;
        showLoading(false);
        if (song) {
            if (vinylSpin != null) vinylSpin.play();
        } else if (videoView.getOpacity() < 1) {
            fadeTo(videoView, 1, 350, null);
        }
        mediaPlayer.controls().setRate(speed);
        setPlayIcon(true);
        frameLoop.play(); // Start frame updates only when playing
        if (pendingPause) { pendingPause = false; mediaPlayer.controls().setPause(true); }
        // The countdown wants the clip loaded and showing its first frame,
        // not advancing, so pause the moment playback begins.
        if (countdownHold) mediaPlayer.controls().setPause(true);
    }

    private void onFinished() {
        if (disposed || mediaPlayer == null) return;
        ended = true;
        currentMs = durationMs;
        updatePlayhead(durationMs);
        setPlayIcon(false);
        frameLoop.stop(); // Stop frame updates when finished
        if (loop && !roundLocked) restartAt(0);
    }

    private void setDuration(long len) {
        if (disposed || len <= 0 || len == durationMs) return;
        durationMs = len;
        layoutTimeline();
        refreshButtons();
    }

    /** Runs ~4x/sec: playhead, time label and the "clip is locked" limit. */
    private void onFrame() {
        if (disposed || !hasMedia || mediaPlayer == null) return;
        // Skip expensive VLC status calls when paused or ended
        if (ended) return;
        boolean playing = mediaPlayer.status().isPlaying();
        if (!playing) return;

        long len = mediaPlayer.status().length();
        if (len > 0 && len != durationMs) setDuration(len);

        long t = mediaPlayer.status().time();
        if (t < 0) return;
        if (!ended) currentMs = t;

        long allowed = allowedMs();
        updatePlayhead(Math.min(currentMs, allowed));
        String txt = fmt(currentMs) + " / " + fmt(durationMs);
        if (!txt.equals(lastTimeText)) { lastTimeText = txt; lblDuration.setText(txt); }

        boolean limited = durationMs > 0 && timelineLevel < maxLevel();
        if (limited && !ended && !atLimit && mediaPlayer.status().isPlaying() && t >= allowed - 30) {
            if (loop) {
                mediaPlayer.controls().setTime(0);
            } else {
                atLimit = true;
                mediaPlayer.controls().setPause(true);
                showLimitHint(allowed);
            }
        }
    }

    // ------------------------------------------------------------------
    //  Timeline levels
    // ------------------------------------------------------------------
    /** How many extra unlock steps this clip really has (a 4s clip has only the 5s -> full step). */
    private int maxLevel() {
        if (durationMs <= 0) return 0;
        if (durationMs > TIMELINE_STEP_MS[1]) return 2;
        if (durationMs > TIMELINE_STEP_MS[0]) return 1;
        return 0;
    }

    private long allowedMs() {
        if (durationMs <= 0) return 0;
        return timelineLevel >= maxLevel() ? durationMs : TIMELINE_STEP_MS[timelineLevel];
    }

    private void layoutTimeline() {
        double w = timelinePane.getWidth();
        if (w <= 0) return;

        filmTrack.setPrefWidth(w - 2 * TRACK_X);
        if (w != lastSprocketWidth) { lastSprocketWidth = w; sprocketHoles.setContent(sprocketPath(w)); }

        boolean known = durationMs > 0;
        long m3 = Math.min(TIMELINE_STEP_MS[0], durationMs);
        long m5 = Math.min(TIMELINE_STEP_MS[1], durationMs);
        place(seg3s,   xAt(0),  known ? xAt(m3) : xAt(0));
        place(seg5s,   xAt(m3), known ? xAt(m5) : xAt(0));
        place(segFull, xAt(m5), known ? xAt(durationMs) : xAt(0));

        sep3s.setStartX(xAt(m3)); sep3s.setEndX(xAt(m3));
        sep5s.setStartX(xAt(m5)); sep5s.setEndX(xAt(m5));
        sep3s.setVisible(known && durationMs > m3);
        sep5s.setVisible(known && durationMs > m5);

        lbl3s.setLayoutX(xAt(m3) - 10);   lbl3s.setVisible(known && durationMs > m3);
        lbl5s.setLayoutX(xAt(m5) - 10);   lbl5s.setVisible(known && durationMs > m5);
        lblFull.setLayoutX(xAt(durationMs) - 56); lblFull.setVisible(known);

        refreshTimelineStyles();
        updatePlayhead(Math.min(currentMs, allowedMs()));
        playheadInner.setVisible(known);
        playheadOuter.setVisible(known);
        filmProgress.setVisible(known);
        drawWaveform(w);
        if (song) {
            // The song timeline is the line, the wave and the round thumb; the
            // 3s/5s markers stay visible above it.
            filmTrack.setVisible(false);
            sprocketHoles.setVisible(false);
            seg3s.setVisible(false);
            seg5s.setVisible(false);
            segFull.setVisible(false);
            lblFull.setVisible(false);
            filmProgress.setVisible(false);
            playheadOuter.setVisible(false);
            playheadInner.setVisible(false);
        }
        if (songThumb != null) {
            songThumb.setVisible(song && known);
        }
    }

    private static void place(Region r, double x1, double x2) {
        r.setLayoutX(x1);
        r.setPrefWidth(Math.max(0, x2 - x1));
    }

    private double trackLeft()  { return TRACK_X + 1; }
    private double trackWidth() { return Math.max(0, timelinePane.getWidth() - 2 * TRACK_X - 2); }
    private double xAt(long ms) {
        if (durationMs <= 0) return trackLeft();
        return trackLeft() + trackWidth() * Math.min(1.0, (double) ms / durationMs);
    }

    private void updatePlayhead(long ms) {
        double x = xAt(ms);
        playheadOuter.setLayoutX(x - 4);
        playheadInner.setLayoutX(x - 2);
        filmProgress.setLayoutX(trackLeft());
        filmProgress.setPrefWidth(Math.max(0, x - trackLeft()));
        if (songThumb != null) {
            songThumb.setCenterX(x);
            songThumb.setCenterY(21);
        }
    }

    private void refreshTimelineStyles() {
        setUnlocked(seg3s, true);
        setUnlocked(seg5s, timelineLevel >= 1);
        setUnlocked(segFull, timelineLevel >= 2);
        setLit(lbl3s, true);
        setLit(lbl5s, timelineLevel >= 1);
        setLit(lblFull, timelineLevel >= 2);
    }

    private static void setUnlocked(Region r, boolean open) {
        String cls = open ? "film-seg-open" : "film-seg-locked";
        String other = open ? "film-seg-locked" : "film-seg-open";
        if (r.getStyleClass().contains(cls)) return;
        r.getStyleClass().remove(other);
        r.getStyleClass().add(cls);
    }

    private static void setLit(Label l, boolean lit) {
        String cls = lit ? "timeline-label-lit" : "timeline-label-locked";
        String other = lit ? "timeline-label-locked" : "timeline-label-lit";
        if (l.getStyleClass().contains(cls)) return;
        l.getStyleClass().remove(other);
        l.getStyleClass().add(cls);
    }

    private static String sprocketPath(double w) {
        StringBuilder sb = new StringBuilder();
        for (double x = TRACK_X + 8; x + 6 < w - TRACK_X - 8; x += 12) {
            sb.append("M ").append(x).append(" 9 h6 v4 h-6 Z M ").append(x).append(" 29 h6 v4 h-6 Z ");
        }
        return sb.toString();
    }

    private void seekFromMouse(MouseEvent e) {
        if (!hasMedia || durationMs <= 0 || roundLocked) return;
        double frac = Math.max(0, Math.min(1, (e.getX() - trackLeft()) / trackWidth()));
        long target = (long) (frac * durationMs);
        if (target > allowedMs()) { shake(timelinePane); }
        seekTo(target);
    }

    private void seekTo(long ms) {
        long allowed = allowedMs();
        ms = Math.max(0, Math.min(ms, Math.max(0, allowed - 60)));
        currentMs = ms;
        atLimit = false;
        hideLimitHint();
        if (ended) restartAt(ms);
        else mediaPlayer.controls().setTime(ms);
    }

    // ------------------------------------------------------------------
    //  Buttons
    // ------------------------------------------------------------------
    @FXML
    private void clickPlayPause() {
        if (!hasMedia || roundLocked) return;
        pulse(playButton, 0.88);
        if (ended)        { restartAt(0); return; }
        if (atLimit)      { atLimit = false; hideLimitHint(); mediaPlayer.controls().setTime(0); mediaPlayer.controls().play(); frameLoop.play(); return; }
        if (mediaPlayer.status().isPlaying()) { mediaPlayer.controls().setPause(true); frameLoop.stop(); }
        else { mediaPlayer.controls().play(); frameLoop.play(); }
    }

    @FXML private void clickBack()    { if (hasMedia && !roundLocked) seekTo(currentMs - SEEK_STEP_MS); }
    @FXML private void clickForward() { if (hasMedia && !roundLocked) seekTo(currentMs + SEEK_STEP_MS); }

    @FXML
    private void clickMoreTimeline() {
        if (roundLocked || !hasMedia || timelineLevel >= maxLevel()) return;
        int cost = TIMELINE_COST[timelineLevel];
        timelineLevel++;
        layoutTimeline();
        flash(timelineLevel == 1 ? seg5s : segFull);
        flash(playheadOuter);
        applyPenalty(cost);
        hideLimitHint();
        if (atLimit) { atLimit = false; mediaPlayer.controls().play(); }   // keep going where it stopped
        refreshButtons();
    }

    @FXML
    private void clickChangeScene() {
        if (song || roundLocked || sceneIndex >= scenes.size() - 1) return;
        applyPenalty(SCENE_CHANGE_COST);
        loadScene(sceneIndex + 1);
    }

    @FXML
    private void clickChooseAnswer() {
        if (roundLocked || answered) return;
        listener.onChooseAnswer(pointsAvailable, sceneIndex + 1, secondsLeft);
        // Keep the clock and clip running while the answer picker is open;
        // only lock the background controls so the round can't be skipped
        // or seeked behind the overlay.
        roundLocked = true;
        refreshButtons();
        openAnswerOverlay();
    }

    /** Closes the answer card without answering and lets the round continue. */
    @FXML
    private void clickCloseAnswer() {
        if (answered) return;
        hideAnswerOverlay();
        roundLocked = scenes.isEmpty();
        refreshButtons();
        Platform.runLater(this::focusGameSurface);
    }

    @FXML
    private void clickHint() {
        if (roundLocked || answered || hintIndex >= hints.size()) return;
        if (!payHintCost()) return;
        String hint = hints.get(hintIndex++);
        lblHint.setText("Hint " + hintIndex + ": " + hint);
        lblHint.setVisible(true);
        lblHint.setOpacity(0);
        fadeTo(lblHint, 1, 200, null);
        updateHintButton();
    }

    /**
     * Charges one hint from the player's existing G-Coin wallet. Round points
     * and any match reward are deliberately untouched; if payment fails the
     * hint is not revealed or consumed.
     */
    private boolean payHintCost() {
        boolean paid;
        try {
            paid = GCoinDao.spendCoins(userId, HINT_COIN_COST);
        } catch (Exception e) {
            showToast("Could not use hint. Try again.");
            return false;
        }
        if (!paid) {
            showToast("Not enough G-Coins");
            return false;
        }
        showToast("-" + HINT_COIN_COST + " G-Coin");
        return true;
    }

    @FXML
    private void clickSubmitSearch() {
        if (roundLocked && !answerOverlay.isVisible()) return;
        if (answered) return;
        String guess = searchField.getText();
        if (guess == null || guess.isBlank()) {
            shake(searchField);
            return;
        }
        submitAnswer(guess.trim());
    }

    @FXML
    private void clickNextRound() {
        if (lastResult == null) return;
        GameRoundResult result = lastResult;
        lastResult = null;
        listener.onRoundComplete(result);
    }

    @FXML
    private void clickSkip() {
        if (roundLocked || answered) return;
        listener.onSkip();
        finishRound(false, true, false, null);
    }

    @FXML
    private void clickLeave() {
        // dispose() clears the listener reference, so notify the host with the
        // active listener captured beforehand; otherwise Leave would only stop
        // the media/timers and leave the player stuck on a dead round screen.
        RoundListener active = listener;
        dispose();
        active.onLeave();
    }

    @FXML
    private void clickHistory() {
        // Navigation to history screen - placeholder
    }

    @FXML
    private void clickHowtoPlay() {
        // Navigation to how-to-play screen - placeholder
    }

    // ------------------------------------------------------------------
    //  Answer overlay (multiple choice / typed answer)
    // ------------------------------------------------------------------
    private void openAnswerOverlay() {
        boolean mc = MODE_CHOICE.equals(mode);
        choiceGrid.setVisible(mc);
        choiceGrid.setManaged(mc);
        searchBox.setVisible(!mc);
        searchBox.setManaged(!mc);

        for (Node node : choiceGrid.getChildren()) {
            node.getStyleClass().removeAll("choice-correct", "choice-wrong");
            node.setDisable(false);
        }
        searchField.setDisable(false);
        submitSearchButton.setDisable(false);
        closeAnswerButton.setDisable(false);

        lblAnswerFeedback.setText("");
        lblAnswerFeedback.getStyleClass().removeAll("feedback-good", "feedback-bad");
        lblAnswerPrompt.setText(song ? "Which song is this?" : "Which movie is this?");
        lblAnswerSub.setText(mc ? "Pick one answer" : "Type the title and press Enter");
        nextRoundButton.setVisible(false);
        nextRoundButton.setManaged(false);

        answerOverlay.setVisible(true);
        answerOverlay.setManaged(true);
        answerOverlay.setOpacity(0);
        fadeTo(answerOverlay, 1, 160, null);
        if (mc) {
            Platform.runLater(() -> {
                equalizeChoiceSizes();
                if (disposed || !answerOverlay.isVisible() || nextRoundButton.isVisible()) {
                    return;
                }
                for (Node node : choiceGrid.getChildren()) {
                    if (node instanceof Button button && !button.isDisabled()) {
                        button.requestFocus();
                        break;
                    }
                }
            });
        } else {
            searchField.clear();
            Platform.runLater(() -> {
                if (!disposed) {
                    searchField.requestFocus();
                }
            });
        }
    }

    private void hideAnswerOverlay() {
        hideSuggestions();
        answerOverlay.setVisible(false);
        answerOverlay.setManaged(false);
    }

    /** Live autocomplete for the typed-answer mode. */
    private void updateSuggestions(String typed) {
        if (typed == null || typed.isBlank()) {
            hideSuggestions();
            return;
        }
        List<String> local = localMatches(typed);
        if (!local.isEmpty()) {
            showSuggestionItems(local);
        } else {
            clearSuggestionView();
        }
    }

    /** Instant matches from the round's stored catalogue only. */
    private List<String> localMatches(String typed) {
        if (suggestions.isEmpty()) return List.of();
        String query = searchKey(typed);
        List<String> starts = new ArrayList<>();
        List<String> contains = new ArrayList<>();
        for (String title : suggestions) {
            String key = searchKey(title);
            if (key.startsWith(query) && !starts.contains(title)) starts.add(title);
            else if (key.contains(query) && !contains.contains(title)) contains.add(title);
        }
        List<String> matches = new ArrayList<>(starts);
        matches.addAll(contains);
        if (matches.size() > 6) matches = new ArrayList<>(matches.subList(0, 6));
        return matches;
    }

    /** A chosen search result becomes the guess and is judged right away. */
    private void chooseSuggestion(String suggestion) {
        String title = titleOf(suggestion);
        fillingFromSuggestion = true;
        searchField.setText(title);
        searchField.positionCaret(title.length());
        hideSuggestions();
        fillingFromSuggestion = false;
        submitAnswer(title);
    }

    /** "Title · Artist" rows submit only the title. */
    private static String titleOf(String suggestion) {
        if (suggestion == null) return "";
        int separator = suggestion.indexOf(" \u00b7 ");
        return separator > 0 ? suggestion.substring(0, separator) : suggestion;
    }

    private void showSuggestionItems(List<String> matches) {
        suggestionList.setItems(FXCollections.observableArrayList(matches));
        suggestionList.setVisible(true);
        suggestionList.setManaged(true);
        suggestionList.setPrefHeight(Math.min(6, matches.size()) * 30 + 8);
        suggestionList.getSelectionModel().clearSelection();
    }

    private void hideSuggestions() {
        if (suggestionList == null) return;
        clearSuggestionView();
    }

    private void clearSuggestionView() {
        if (suggestionList == null) return;
        suggestionList.setVisible(false);
        suggestionList.setManaged(false);
        suggestionList.getSelectionModel().clearSelection();
    }

    private static String searchKey(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }

    /**
     * Builds the round's answer buttons once, in the server-provided order.
     * Options are never shuffled or reordered in the UI.
     */
    private void buildChoices(List<QuestionOption> options) {
        roundOptions.clear();
        if (options != null) {
            java.util.Set<Integer> seenPositions = new java.util.HashSet<>();
            java.util.Set<String> seenTitles = new java.util.HashSet<>();
            for (QuestionOption option : options) {
                if (option == null || option.position() <= 0
                        || option.title() == null || option.title().isBlank()) {
                    continue;
                }
                String key = normalize(option.title());
                if (!seenPositions.add(option.position()) || !seenTitles.add(key)) {
                    continue;
                }
                roundOptions.add(option);
                if (roundOptions.size() >= MAX_CHOICES) {
                    break;
                }
            }
        }
        renderChoices();
    }

    private static final double CHOICE_GRID_WIDTH = 624;

    private void renderChoices() {
        choiceGrid.getChildren().clear();
        choiceGrid.getColumnConstraints().clear();
        for (int col = 0; col < 2; col++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(50);
            constraints.setHgrow(Priority.ALWAYS);
            constraints.setFillWidth(true);
            choiceGrid.getColumnConstraints().add(constraints);
        }
        choiceGrid.setPrefWidth(CHOICE_GRID_WIDTH);
        choiceGrid.setMaxWidth(CHOICE_GRID_WIDTH);
        int index = 0;
        for (QuestionOption option : roundOptions) {
            String label = option.title();
            if (option.subtitle() != null && !option.subtitle().isBlank()) {
                label = label + "\n" + option.subtitle();
            }
            Button button = new Button(label);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setWrapText(true);
            button.setTextAlignment(TextAlignment.LEFT);
            button.getStyleClass().add("answer-choice");
            button.setOnAction(e -> submitOption(option));
            GridPane.setHgrow(button, Priority.ALWAYS);
            choiceGrid.add(button, index % 2, index / 2);
            index++;
        }
        Platform.runLater(this::equalizeChoiceSizes);
    }

    /** Gives every multiple-choice box the same fixed size as the largest one. */
    private void equalizeChoiceSizes() {
        if (disposed || choiceGrid == null || choiceGrid.getChildren().isEmpty()) return;
        choiceGrid.applyCss();
        double colWidth = (CHOICE_GRID_WIDTH - choiceGrid.getHgap()) / 2.0;
        double maxHeight = 0;
        for (Node node : choiceGrid.getChildren()) {
            if (!(node instanceof Button button)) continue;
            maxHeight = Math.max(maxHeight, button.prefHeight(colWidth));
        }
        if (maxHeight <= 0) return;
        for (Node node : choiceGrid.getChildren()) {
            if (!(node instanceof Button button)) continue;
            button.setMinHeight(maxHeight);
            button.setPrefHeight(maxHeight);
            button.setMaxHeight(maxHeight);
        }
        choiceGrid.requestLayout();
    }

    private void submitOption(QuestionOption option) {
        if (answered || !answerOverlay.isVisible() || option == null) return;
        if (answerValidator == null) {
            finishRound(false, false, false, option.title());
            return;
        }
        AnswerValidator.Result result = answerValidator.verify(option.position(), null);
        selectedPosition = option.position();
        selectedGuess = option.title();
        finishRound(result.correct(), false, false, option.title());
    }

    private void submitAnswer(String guess) {
        if (answered || !answerOverlay.isVisible()) return;
        if (answerValidator == null) {
            finishRound(false, false, false, guess);
            return;
        }
        AnswerValidator.Result result = answerValidator.verify(null, guess);
        selectedPosition = null;
        selectedGuess = guess;
        finishRound(result.correct(), false, false, guess);
    }

    private void finishRound(boolean correct, boolean skipped, boolean timedOut, String guessText) {
        if (answered) return;
        answered = true;
        roundTimer.stop();
        roundLocked = true;
        if (answerValidator != null) {
            String title = answerValidator.correctAnswerTitle();
            revealedAnswerTitle = title == null ? "" : title;
        }
        if (hasMedia && mediaPlayer.status().isPlaying()) mediaPlayer.controls().setPause(true);
        frameLoop.stop();

        int points = correct ? pointsAvailable : 0;
        int exp = points / 10;
        int timeMs = (int) Math.min(Integer.MAX_VALUE,
                (System.nanoTime() - roundStartNanos) / 1_000_000L);
        boolean perfect = correct && points >= BASE_POINTS;
        int sceneId = scenes.isEmpty() ? 0 : scenes.get(sceneIndex).sceneId();

        lastResult = new GameRoundResult(
                config == null ? 0 : config.roundId(),
                config == null ? 1 : config.roundNumber(),
                config == null ? 0 : config.contentId(),
                revealedAnswerTitle,
                sceneId,
                sceneIndex + 1,
                sceneIndex + 1,
                hintIndex,
                correct,
                skipped,
                points,
                exp,
                timeMs,
                guessText,
                mode,
                perfect,
                config == null ? 0L : config.cacheId(),
                selectedPosition);

        if (!correct && pointsAvailable > 0) animatePoints(pointsAvailable, 0);
        pointsAvailable = points;

        if (!answerOverlay.isVisible()) openAnswerOverlay();
        showFeedback(correct, skipped, timedOut, guessText, points);
        if (perfect) playPerfectAnimation();
        refreshButtons();
        updateHintButton();
    }

    private void showFeedback(boolean correct, boolean skipped, boolean timedOut,
                              String guessText, int points) {
        lblAnswerFeedback.getStyleClass().removeAll("feedback-good", "feedback-bad");
        String answerWord = song ? "song" : "movie";
        if (correct) {
            String text = "Correct!  +" + String.format(Locale.US, "%,d", points) + " points";
            if (points >= BASE_POINTS) text += "   -   PERFECT ROUND!";
            lblAnswerFeedback.setText(text);
            lblAnswerFeedback.getStyleClass().add("feedback-good");
        } else if (timedOut) {
            lblAnswerFeedback.setText("Time's up!  The " + answerWord + " was \"" + revealedAnswerTitle + "\".");
            lblAnswerFeedback.getStyleClass().add("feedback-bad");
        } else if (skipped) {
            lblAnswerFeedback.setText("Skipped.  The " + answerWord + " was \"" + revealedAnswerTitle + "\".");
            lblAnswerFeedback.getStyleClass().add("feedback-bad");
        } else {
            lblAnswerFeedback.setText("Not quite.  The " + answerWord + " was \"" + revealedAnswerTitle + "\".");
            lblAnswerFeedback.getStyleClass().add("feedback-bad");
        }

        for (Node node : choiceGrid.getChildren()) {
            if (!(node instanceof Button button)) continue;
            button.setDisable(true);
            String buttonTitle = choiceButtonTitle(button);
            if (!revealedAnswerTitle.isBlank()
                    && normalize(buttonTitle).equals(normalize(revealedAnswerTitle))) {
                button.getStyleClass().add("choice-correct");
            } else if (selectedGuess != null && buttonTitle.equalsIgnoreCase(selectedGuess)
                    && guessText != null) {
                button.getStyleClass().add("choice-wrong");
            }
        }
        searchField.setDisable(true);
        submitSearchButton.setDisable(true);
        closeAnswerButton.setDisable(true);
        hideSuggestions();
        nextRoundButton.setVisible(true);
        nextRoundButton.setManaged(true);
        Platform.runLater(() -> {
            if (!disposed && nextRoundButton.isVisible() && nextRoundButton.getScene() != null) {
                nextRoundButton.requestFocus();
            }
        });
    }

    private void updateHintButton() {
        boolean exhausted = hints.isEmpty() || hintIndex >= hints.size();
        if (hints.isEmpty()) {
            hintButton.setText("No hints");
        } else if (exhausted) {
            hintButton.setText("Hints used");
        } else {
            hintButton.setText("Hint (-" + HINT_COIN_COST + " G-Coin)");
        }
        hintButton.setDisable(exhausted || roundLocked || answered);
    }

    private static String choiceButtonTitle(Button button) {
        String text = button == null || button.getText() == null ? "" : button.getText();
        int newline = text.indexOf('\n');
        return newline >= 0 ? text.substring(0, newline) : text;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        String text = value.toLowerCase(Locale.ROOT)
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\[[^]]*]", " ")
                .replaceAll("\\b(feat|ft|featuring)\\b.*$", " ")
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (text.startsWith("the ")) text = text.substring(4);
        return text;
    }

    private void playPerfectAnimation() {
        lblPerfect.setVisible(true);
        lblPerfect.setOpacity(0);
        lblPerfect.setScaleX(0.55);
        lblPerfect.setScaleY(0.55);

        ScaleTransition scale = new ScaleTransition(Duration.millis(420), lblPerfect);
        scale.setToX(1);
        scale.setToY(1);
        scale.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition fade = new FadeTransition(Duration.millis(260), lblPerfect);
        fade.setToValue(1);
        track(new ParallelTransition(scale, fade)).play();

        Platform.runLater(() -> {
            if (!disposed) {
                Confetti.play(confettiLayer, 110);
            }
        });

        PauseTransition hide = new PauseTransition(Duration.seconds(3.4));
        track(hide);
        hide.setOnFinished(e -> {
            FadeTransition out = new FadeTransition(Duration.millis(300), lblPerfect);
            out.setToValue(0);
            out.setOnFinished(x -> lblPerfect.setVisible(false));
            track(out).play();
        });
        hide.play();
    }

    private void refreshButtons() {
        boolean live = hasMedia && !roundLocked;
        playButton.setDisable(!live);
        backButton.setDisable(!live);
        forwardButton.setDisable(!live);
        chooseAnswerButton.setDisable(roundLocked || answered || scenes.isEmpty());
        skipTextButton.setDisable(roundLocked || answered || scenes.isEmpty());
        hintButton.setDisable(roundLocked || answered || hints.isEmpty() || hintIndex >= hints.size());

        boolean fullyUnlocked = durationMs > 0 && timelineLevel >= maxLevel();
        moreTimelineButton.setDisable(!live || fullyUnlocked);
        moreTimelineButton.setText(fullyUnlocked ? "Full Clip Unlocked"
                : "More Timeline (-" + TIMELINE_COST[Math.min(timelineLevel, TIMELINE_COST.length - 1)] + ")");

        boolean lastScene = sceneIndex >= scenes.size() - 1;
        changeSceneButton.setDisable(!live || lastScene);
        changeSceneButton.setText(lastScene ? "Last Scene" : "Change Scene (-" + SCENE_CHANGE_COST + ")");
    }

    private void setPlayIcon(boolean playing) {
        playIcon.setContent(playing ? PAUSE_PATH : PLAY_PATH);
    }

    // ------------------------------------------------------------------
    //  Points + round timer
    // ------------------------------------------------------------------
    private void applyPenalty(int cost) {
        int newPts = Math.max(0, pointsAvailable - cost);
        int lost = pointsAvailable - newPts;
        animatePoints(pointsAvailable, newPts);
        pointsAvailable = newPts;
        if (lost > 0) {
            showToast("-" + String.format(Locale.US, "%,d", lost));
            lblPointPerRound.getStyleClass().remove("points-hit");
            lblPointPerRound.getStyleClass().add("points-hit");
            PauseTransition p = new PauseTransition(Duration.millis(700));
            p.setOnFinished(e -> lblPointPerRound.getStyleClass().remove("points-hit"));
            track(p).play();
            pulse(lblPointPerRound, 1.15);
        }
    }

    private void animatePoints(int from, int to) {
        if (pointsTween != null) pointsTween.stop();
        displayedPoints.set(from);
        pointsTween = new Timeline(new KeyFrame(Duration.millis(650),
                new KeyValue(displayedPoints, to, Interpolator.EASE_OUT)));
        pointsTween.play();
    }

    private void buildTimers() {
        roundTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> onSecond()));
        roundTimer.setCycleCount(Animation.INDEFINITE);
    }

    private void onSecond() {
        secondsLeft--;
        if (secondsLeft <= 0 && tutorialTimer) {
            secondsLeft = secondsPerRound;
            lblTimer.getStyleClass().remove("timer-urgent");
        }
        updateTimerLabel();
        if (secondsLeft <= 10 && secondsLeft > 0) {
            if (!lblTimer.getStyleClass().contains("timer-urgent")) lblTimer.getStyleClass().add("timer-urgent");
            pulse(lblTimer, 1.18);
        }
        if (secondsLeft <= 0) timeUp();
    }

    private void timeUp() {
        shake(lblTimer);
        listener.onTimeUp();
        finishRound(false, false, true, null);
    }

    private void updateTimerLabel() {
        lblTimer.setText(String.format("%d:%02d", secondsLeft / 60, secondsLeft % 60));
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------------
    //  Animations
    // ------------------------------------------------------------------
    private void playIntro() {
        if (disposed) return;
        slideFadeIn(topBar, -20, 0);
        slideFadeIn(clapperBar, -10, 120);
        slideFadeIn(mediaBorder, 24, 220);
        slideFadeIn(controlsBar, 18, 380);
        playClap();
    }

    /** Clapper snaps shut + a quick white flash. */
    private void playClap() {
        clapperStripes.setTranslateY(-30);
        Timeline clap = new Timeline(
                new KeyFrame(Duration.ZERO,        new KeyValue(clapperStripes.translateYProperty(), -30)),
                new KeyFrame(Duration.millis(140), new KeyValue(clapperStripes.translateYProperty(), 0, Interpolator.EASE_IN)),
                new KeyFrame(Duration.millis(200), new KeyValue(clapperStripes.translateYProperty(), 3)),
                new KeyFrame(Duration.millis(270), new KeyValue(clapperStripes.translateYProperty(), 0)),
                new KeyFrame(Duration.millis(140), new KeyValue(clapperFlash.opacityProperty(), 0.55)),
                new KeyFrame(Duration.millis(420), new KeyValue(clapperFlash.opacityProperty(), 0)));
        track(clap).play();
    }

    private void slideFadeIn(Node n, double fromY, double delayMs) {
        n.setOpacity(0);
        n.setTranslateY(fromY);
        FadeTransition f = new FadeTransition(Duration.millis(450), n);
        f.setToValue(1);
        TranslateTransition t = new TranslateTransition(Duration.millis(450), n);
        t.setToY(0);
        t.setInterpolator(Interpolator.EASE_OUT);
        ParallelTransition p = new ParallelTransition(f, t);
        p.setDelay(Duration.millis(delayMs));
        track(p).play();
    }

    private void popNode(Node n) {
        n.setScaleX(0.7); n.setScaleY(0.7); n.setOpacity(0);
        ScaleTransition s = new ScaleTransition(Duration.millis(260), n);
        s.setToX(1); s.setToY(1); s.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition f = new FadeTransition(Duration.millis(200), n);
        f.setToValue(1);
        track(new ParallelTransition(s, f)).play();
    }

    private void swapText(Label l, String text) {
        FadeTransition out = new FadeTransition(Duration.millis(120), l);
        out.setToValue(0);
        out.setOnFinished(e -> { l.setText(text); popNode(l); });
        track(out).play();
    }

    private void pulse(Node n, double peak) {
        ScaleTransition s = new ScaleTransition(Duration.millis(140), n);
        s.setToX(peak); s.setToY(peak);
        s.setAutoReverse(true);
        s.setCycleCount(2);
        track(s).play();
    }

    private void shake(Node n) {
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO,        new KeyValue(n.translateXProperty(), 0)),
                new KeyFrame(Duration.millis(50),  new KeyValue(n.translateXProperty(), -8)),
                new KeyFrame(Duration.millis(100), new KeyValue(n.translateXProperty(), 8)),
                new KeyFrame(Duration.millis(150), new KeyValue(n.translateXProperty(), -5)),
                new KeyFrame(Duration.millis(200), new KeyValue(n.translateXProperty(), 5)),
                new KeyFrame(Duration.millis(250), new KeyValue(n.translateXProperty(), 0)));
        track(t).play();
    }

    private void flash(Node n) {
        FadeTransition f = new FadeTransition(Duration.millis(650), n);
        f.setFromValue(0.15);
        f.setToValue(1);
        track(f).play();
    }

    private void fadeTo(Node n, double to, int ms, Runnable after) {
        FadeTransition f = new FadeTransition(Duration.millis(ms), n);
        f.setToValue(to);
        if (after != null) f.setOnFinished(e -> after.run());
        track(f).play();
    }

    private void showLoading(boolean show) {
        if (show) {
            loadingBox.setVisible(true);
            if (videoShine != null) videoShine.play();
            fadeTo(loadingBox, 1, 150, null);
        } else if (loadingBox.isVisible()) {
            fadeTo(loadingBox, 0, 250, () -> {
                loadingBox.setVisible(false);
                if (videoShine != null) videoShine.pause();
            });
        }
    }

    private void showToast(String text) {
        if (toastAnim != null) toastAnim.stop();
        lblPenaltyToast.setText(text);
        lblPenaltyToast.setVisible(true);
        lblPenaltyToast.setOpacity(1);
        TranslateTransition tt = new TranslateTransition(Duration.millis(1200), lblPenaltyToast);
        tt.setFromY(24); tt.setToY(-8); tt.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition ft = new FadeTransition(Duration.millis(800), lblPenaltyToast);
        ft.setFromValue(1); ft.setToValue(0); ft.setDelay(Duration.millis(400));
        toastAnim = new ParallelTransition(tt, ft);
        toastAnim.setOnFinished(e -> lblPenaltyToast.setVisible(false));
        toastAnim.play();
    }

    private void showLimitHint(long allowedMs) {
        lblLimitHint.setText(String.format("Clip locked at %ds  -  use More Timeline to see further", allowedMs / 1000));
        lblLimitHint.setVisible(true);
        fadeTo(lblLimitHint, 1, 200, null);
    }

    private void hideLimitHint() {
        if (lblLimitHint.isVisible()) fadeTo(lblLimitHint, 0, 150, () -> lblLimitHint.setVisible(false));
    }

    private void showNote(String text) {
        lblPreviewNote.setText(text);
        lblPreviewNote.setVisible(true);
    }
}
