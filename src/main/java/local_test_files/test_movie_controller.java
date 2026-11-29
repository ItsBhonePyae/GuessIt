package local_test_files;

import atlantafx.base.controls.Popover;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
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
import java.util.List;
import java.util.Locale;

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
public class test_movie_controller {

    // ------------------------------------------------------------------
    //  Game rules - change these numbers to tune the points system
    // ------------------------------------------------------------------
    private static final int  BASE_POINTS        = 5000;
    private static final int  ROUND_SECONDS      = 60;
    private static final int[] TIMELINE_COST     = {500, 1000};   // 3s -> 5s, 5s -> full clip
    private static final long[] TIMELINE_STEP_MS = {3000, 5000}; // the 3s and 5s marks
    private static final int  SCENE_CHANGE_COST  = 750;
    /** true: every new scene starts again at the 3s mark. false: keeps the unlocked length. */
    private static final boolean RESET_TIMELINE_ON_NEW_SCENE = true;
    private static final long SEEK_STEP_MS       = 3000;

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

    /** The game flow implements this to react to what the player does. All methods are optional. */
    public interface RoundListener {
        default void onLeave() {}
        default void onChooseAnswer(int pointsAvailable, int sceneNumber, int secondsLeft) {}
        default void onSkip() {}
        default void onTimeUp() {}
    }

    // ------------------------------------------------------------------
    //  FXML
    // ------------------------------------------------------------------
    @FXML private BorderPane rootPane, topBar, controlsBar;
    @FXML private VBox mediaBorder, settingsContent;
    @FXML private Button leaveButton, moreTimelineButton, changeSceneButton, backButton, playButton,
            forwardButton, chooseAnswerButton, skipTextButton, settingsButton;
    @FXML private Label lblRound, lblGameContent, lblTimer, lblPointPerRound, lblSceneCount, lblPreviewNote,
            lblPenaltyToast, lblLimitHint, lblDuration, lbl3s, lbl5s, lblFull;
    @FXML private Pane clapperBar, timelinePane;
    @FXML private Region clapperBase, clapperShade, clapperFlash, filmTrack, filmProgress,
            seg3s, seg5s, segFull, playheadOuter, playheadInner;
    @FXML private SVGPath clapperStripes, sprocketHoles, playIcon;
    @FXML private Line clapperTopline, sep3s, sep5s;
    @FXML private StackPane mediaStack, loadingBox;
    @FXML private ImageView videoView;
    @FXML private Circle loadingRing;
    @FXML private Slider volumeSlider;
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
    private List<Path> scenes = List.of();
    private int sceneIndex;
    private int timelineLevel;           // 0 = 3s, 1 = 5s, 2 = full clip
    private int pointsAvailable = BASE_POINTS;
    private int secondsLeft = ROUND_SECONDS;
    private boolean roundLocked = true;  // true = nothing can be pressed (no round / time up / answering)

    private boolean hasMedia, ended, atLimit, loop, pendingPause, dragging;
    private long durationMs, currentMs;
    private float speed = 1f;
    private Quality quality = Quality.ORIGINAL;
    private double lastSprocketWidth = -1;
    private double lastClapperWidth = -1;
    private double lastTimelineWidth = -1;
    private String lastTimeText = "";

    private final IntegerProperty displayedPoints = new SimpleIntegerProperty(BASE_POINTS);
    private Timeline roundTimer, pointsTween;
    private RotateTransition ringSpin;
    private ParallelTransition toastAnim;
    private Popover settingsPopover;

    /** ~60 fps for smooth playhead tracking; VLC status polled separately at ~4 fps. */
    private final Timeline frameLoop = new Timeline(new KeyFrame(Duration.millis(100), e -> onFrame()));
    { frameLoop.setCycleCount(Animation.INDEFINITE); }

    // ==================================================================
    //  Init
    // ==================================================================
    @FXML
    private void initialize() {
        buildClapper();
        buildTimelineHandlers();
        buildPlayer();
        buildSettings();
        buildTimers();

        displayedPoints.addListener((o, a, v) ->
                lblPointPerRound.setText(String.format(Locale.US, "%,d points available", v.intValue())));
        lblPointPerRound.setText(String.format(Locale.US, "%,d points available", BASE_POINTS));

        volumeSlider.valueProperty().addListener((o, a, v) -> mediaPlayer.audio().setVolume(v.intValue()));
        mediaPlayer.audio().setVolume((int) volumeSlider.getValue());

        videoView.fitWidthProperty().bind(mediaStack.widthProperty().subtract(20));
        videoView.fitHeightProperty().bind(mediaStack.heightProperty().subtract(20));
        videoView.setOpacity(0);

        ringSpin = new RotateTransition(Duration.seconds(2.4), loadingRing);
        ringSpin.setByAngle(360);
        ringSpin.setInterpolator(Interpolator.LINEAR);
        ringSpin.setCycleCount(Animation.INDEFINITE);
        ringSpin.play();

        lblLimitHint.setOpacity(0);
        setPlayIcon(false);
        refreshButtons();
        layoutTimeline();
        // Don't start frameLoop until media is actually playing (saves CPU)

        Platform.runLater(this::playIntro);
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

    /** Slanted clapper stripes, same pattern as the old hard-coded SVG, but for any width. */
    private static String stripePath(double width) {
        StringBuilder sb = new StringBuilder();
        for (double x = -39; x < width + 54; x += 54) {
            sb.append("M ").append(x).append(" 0 L ").append(x + 28.08).append(" 0 L ")
                    .append(x + 13.08).append(" 28 L ").append(x - 15).append(" 28 Z ");
        }
        return sb.toString();
    }

    private void buildTimelineHandlers() {
        timelinePane.widthProperty().addListener((o, a, b) -> {
            cachedTrackWidth = -1; // invalidate cache
            double nw = b.doubleValue();
            if (Math.abs(nw - lastTimelineWidth) < 2) return;
            lastTimelineWidth = nw;
            layoutTimeline();
        });
        timelinePane.setOnMousePressed(this::seekFromMouse);
        timelinePane.setOnMouseDragged(this::seekFromMouse);
        timelinePane.setOnMouseReleased(e -> dragging = false);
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
            @Override public void playing(MediaPlayer mp)  { Platform.runLater(() -> onPlaying()); }
            @Override public void paused(MediaPlayer mp)   { Platform.runLater(() -> setPlayIcon(false)); }
            @Override public void finished(MediaPlayer mp) { Platform.runLater(() -> onFinished()); }
            @Override public void lengthChanged(MediaPlayer mp, long len) { Platform.runLater(() -> setDuration(len)); }
            @Override public void error(MediaPlayer mp) {
                Platform.runLater(() -> { showLoading(false); showNote("Could not play this clip"); });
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
            pixelBuffer = new PixelBuffer<>(bufW, bufH, buffers[0], PixelFormat.getByteBgraPreInstance());
            frameImage = new WritableImage(pixelBuffer);
            WritableImage img = frameImage;
            Platform.runLater(() -> videoView.setImage(img));
        }
    }

    private final class FxRender implements RenderCallback {
        @Override
        public void display(MediaPlayer mediaPlayer, ByteBuffer[] nativeBuffers, BufferFormat bufferFormat) {
            PixelBuffer<ByteBuffer> pb = pixelBuffer;
            if (pb != null) {
                // Only update buffer if the ImageView is actually showing
                if (videoView.getOpacity() > 0) {
                    Platform.runLater(() -> pb.updateBuffer(b -> null));
                }
            }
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
            if (hasMedia) mediaPlayer.controls().setRate(speed);
        });

        qualityGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) { old.setSelected(true); return; }
            Quality q = Quality.fromLabel(((ToggleButton) now).getText());
            if (q == quality) return;
            quality = q;
            if (hasMedia) {                       // format is picked when playback starts -> restart at same spot
                pendingPause = !mediaPlayer.status().isPlaying();
                showLoading(true);
                restartAt(currentMs);
            }
        });
    }

    @FXML
    private void clickSettings() {
        if (settingsPopover == null) {
            settingsContent.getStylesheets().setAll(rootPane.getStylesheets());
            settingsPopover = new Popover(settingsContent);
            settingsPopover.setArrowLocation(Popover.ArrowLocation.BOTTOM_CENTER);
            settingsPopover.setHeaderAlwaysVisible(false);
            settingsPopover.setDetachable(false);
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
    public void startRound(int round, int totalRounds, List<Path> sceneClips) {
        scenes = List.copyOf(sceneClips);
        sceneIndex = 0;
        pointsAvailable = BASE_POINTS;
        secondsLeft = ROUND_SECONDS;
        roundLocked = scenes.isEmpty();

        swapText(lblRound, "Round " + round + " of " + totalRounds);
        if (pointsTween != null) pointsTween.stop();
        displayedPoints.set(BASE_POINTS);
        lblPointPerRound.getStyleClass().remove("points-hit");
        updateTimerLabel();
        lblTimer.getStyleClass().remove("timer-urgent");

        playClap();
        if (scenes.isEmpty()) {
            hasMedia = false;
            showNote("The video clips are being cut by the group members");
            refreshButtons();
            return;
        }
        loadScene(0);
        roundTimer.playFromStart();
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

    /** Release VLC. Call this when the screen is closed. */
    public void dispose() {
        frameLoop.stop();
        if (roundTimer != null) roundTimer.stop();
        if (settingsPopover != null) settingsPopover.hide();
        // Release pixel buffer to free RAM
        pixelBuffer = null;
        frameImage = null;
        EmbeddedMediaPlayer mp = mediaPlayer;
        MediaPlayerFactory f = factory;
        new Thread(() -> { mp.controls().stop(); mp.release(); f.release(); }, "vlc-release").start();
    }

    private void loadScene(int index) {
        sceneIndex = index;
        if (RESET_TIMELINE_ON_NEW_SCENE || index == 0) timelineLevel = 0;
        durationMs = 0; currentMs = 0;
        ended = false; atLimit = false;
        Path clip = scenes.get(index);

        lblSceneCount.setText("SCENE " + (index + 1) + " OF " + scenes.size());
        popNode(lblSceneCount);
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
        mediaPlayer.media().play(scenes.get(sceneIndex).toAbsolutePath().toString(),
                ":start-time=" + String.format(Locale.ROOT, "%.3f", ms / 1000.0));
    }

    // ------------------------------------------------------------------
    //  Player events
    // ------------------------------------------------------------------
    private void onPlaying() {
        showLoading(false);
        if (videoView.getOpacity() < 1) fadeTo(videoView, 1, 350, null);
        mediaPlayer.controls().setRate(speed);
        setPlayIcon(true);
        frameLoop.play(); // Start frame updates only when playing
        if (pendingPause) { pendingPause = false; mediaPlayer.controls().setPause(true); }
    }

    private void onFinished() {
        ended = true;
        currentMs = durationMs;
        updatePlayhead(durationMs);
        setPlayIcon(false);
        frameLoop.stop(); // Stop frame updates when finished
        if (loop && !roundLocked) restartAt(0);
    }

    private void setDuration(long len) {
        if (len <= 0 || len == durationMs) return;
        durationMs = len;
        layoutTimeline();
        refreshButtons();
    }



    /** Simple: poll VLC and update playhead directly. No interpolation. */
    private void onFrame() {
        if (!hasMedia) return;
        if (ended) return;

        boolean playing = mediaPlayer.status().isPlaying();
        if (!playing) return;

        long len = mediaPlayer.status().length();
        if (len > 0 && len != durationMs) setDuration(len);

        long t = mediaPlayer.status().time();
        if (t < 0) return;
        if (!ended) currentMs = t;

        long allowed = allowedMs();
        if (!dragging) {
            updatePlayhead(Math.min(currentMs, allowed));
        }

        String txt = fmt(currentMs) + " / " + fmt(durationMs);
        if (!txt.equals(lastTimeText)) { lastTimeText = txt; lblDuration.setText(txt); }

        boolean limited = durationMs > 0 && timelineLevel < maxLevel();
        if (limited && !ended && !atLimit && t >= allowed - 30) {
            if (loop) {
                mediaPlayer.controls().setTime(0);
            } else {
                atLimit = true;
                mediaPlayer.controls().setPause(true);
                frameLoop.stop();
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
        cachedTrackWidth = -1; // invalidate cache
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
    }

    private static void place(Region r, double x1, double x2) {
        r.setLayoutX(x1);
        r.setPrefWidth(Math.max(0, x2 - x1));
    }

    private double cachedTrackWidth = -1;
    private double trackLeft()  { return TRACK_X + 1; }
    private double trackWidth() {
        double w = timelinePane.getWidth();
        if (w != cachedTrackWidth) cachedTrackWidth = Math.max(0, w - 2 * TRACK_X - 2);
        return cachedTrackWidth;
    }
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
        dragging = true;
        double frac = Math.max(0, Math.min(1, (e.getX() - trackLeft()) / trackWidth()));
        long target = (long) (frac * durationMs);
        long allowed = allowedMs();
        if (target > allowed) {
            target = allowed;
        }
        seekTo(target);
    }

    private void seekTo(long ms) {
        long allowed = allowedMs();
        ms = Math.max(0, Math.min(ms, allowed));
        currentMs = ms;
        atLimit = false;
        hideLimitHint();
        updatePlayhead(ms);  // Update visual immediately for smooth dragging
        String txt = fmt(currentMs) + " / " + fmt(durationMs);
        if (!txt.equals(lastTimeText)) { lastTimeText = txt; lblDuration.setText(txt); }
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
        if (roundLocked || sceneIndex >= scenes.size() - 1) return;
        applyPenalty(SCENE_CHANGE_COST);
        loadScene(sceneIndex + 1);
    }

    @FXML
    private void clickChooseAnswer() {
        if (roundLocked) return;
        pauseRound();
        listener.onChooseAnswer(pointsAvailable, sceneIndex + 1, secondsLeft);
    }

    @FXML
    private void clickSkip() {
        pauseRound();
        listener.onSkip();
    }

    @FXML
    private void clickLeave() {
        dispose();
        listener.onLeave();
    }

    @FXML
    private void clickHistory() {
        // Navigation to history screen - placeholder
    }

    @FXML
    private void clickHowtoPlay() {
        // Navigation to how-to-play screen - placeholder
    }

    private void refreshButtons() {
        boolean live = hasMedia && !roundLocked;
        playButton.setDisable(!live);
        backButton.setDisable(!live);
        forwardButton.setDisable(!live);
        chooseAnswerButton.setDisable(roundLocked || scenes.isEmpty());
        skipTextButton.setDisable(roundLocked || scenes.isEmpty());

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
            p.play();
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
        updateTimerLabel();
        if (secondsLeft <= 10 && secondsLeft > 0) {
            if (!lblTimer.getStyleClass().contains("timer-urgent")) lblTimer.getStyleClass().add("timer-urgent");
            pulse(lblTimer, 1.18);
        }
        if (secondsLeft <= 0) timeUp();
    }

    private void timeUp() {
        roundTimer.stop();
        roundLocked = true;
        if (hasMedia && mediaPlayer.status().isPlaying()) mediaPlayer.controls().setPause(true);
        frameLoop.stop(); // Stop frame updates on time up
        animatePoints(pointsAvailable, 0);
        pointsAvailable = 0;
        refreshButtons();
        shake(lblTimer);
        listener.onTimeUp();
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
        clap.play();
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
        p.play();
    }

    private void popNode(Node n) {
        n.setScaleX(0.7); n.setScaleY(0.7); n.setOpacity(0);
        ScaleTransition s = new ScaleTransition(Duration.millis(260), n);
        s.setToX(1); s.setToY(1); s.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition f = new FadeTransition(Duration.millis(200), n);
        f.setToValue(1);
        new ParallelTransition(s, f).play();
    }

    private void swapText(Label l, String text) {
        FadeTransition out = new FadeTransition(Duration.millis(120), l);
        out.setToValue(0);
        out.setOnFinished(e -> { l.setText(text); popNode(l); });
        out.play();
    }

    private void pulse(Node n, double peak) {
        ScaleTransition s = new ScaleTransition(Duration.millis(140), n);
        s.setToX(peak); s.setToY(peak);
        s.setAutoReverse(true);
        s.setCycleCount(2);
        s.play();
    }

    private void shake(Node n) {
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO,        new KeyValue(n.translateXProperty(), 0)),
                new KeyFrame(Duration.millis(50),  new KeyValue(n.translateXProperty(), -8)),
                new KeyFrame(Duration.millis(100), new KeyValue(n.translateXProperty(), 8)),
                new KeyFrame(Duration.millis(150), new KeyValue(n.translateXProperty(), -5)),
                new KeyFrame(Duration.millis(200), new KeyValue(n.translateXProperty(), 5)),
                new KeyFrame(Duration.millis(250), new KeyValue(n.translateXProperty(), 0)));
        t.play();
    }

    private void flash(Node n) {
        FadeTransition f = new FadeTransition(Duration.millis(650), n);
        f.setFromValue(0.15);
        f.setToValue(1);
        f.play();
    }

    private void fadeTo(Node n, double to, int ms, Runnable after) {
        FadeTransition f = new FadeTransition(Duration.millis(ms), n);
        f.setToValue(to);
        if (after != null) f.setOnFinished(e -> after.run());
        f.play();
    }

    private void showLoading(boolean show) {
        if (show) {
            loadingBox.setVisible(true);
            ringSpin.play();
            fadeTo(loadingBox, 1, 150, null);
        } else if (loadingBox.isVisible()) {
            fadeTo(loadingBox, 0, 250, () -> { loadingBox.setVisible(false); ringSpin.pause(); });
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
