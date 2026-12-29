package MainApp.util;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Rectangle2D;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;
import uk.co.caprica.vlcj.player.base.TrackDescription;
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer;
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface;
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback;
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat;

import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Full-page trailer video backdrop shared by the sign-in and landing pages.
 *
 * <p>One VLC player and one {@link ImageView} live for the whole session: a page
 * simply hosts them with {@link #attach(StackPane)}, so moving from the login
 * page to the landing page re-parents the very same video and playback
 * continues exactly where it stopped. Playback starts at a random trailer and
 * then walks through every available trailer in turn before looping back
 * through them for the rest of the session, the picture is dimmed for a cinema
 * feel and the audio is kept deliberately gentle.</p>
 */
public final class TrailerBackground {

    private static final String RESOURCE_DIR = "/assets/Trailer/";
    /** Small read-ahead so the next trailer opens without a visible pause. */
    private static final String[] NEXT_MEDIA_OPTIONS = {":file-caching=120"};

    private static MediaPlayerFactory factory;
    private static EmbeddedMediaPlayer player;
    private static boolean started;
    private static boolean shuttingDown;
    /** Initial playback is queued for the next pulse; avoids a double start. */
    private static boolean startPending;
    /**
     * True while the backdrop was deliberately stopped because its page is
     * hidden or the Easter Egg viewer took over the audio output. VLC's
     * pause/unpause leaves the callback surface frozen (state says PLAYING but
     * no frames or clock advance), so the clip is re-opened on return instead.
     */
    private static boolean suspended;
    /** Position in the current clip to resume from after a stop (ms). */
    private static volatile long resumeMs;

    private static final ImageView VIEW = new ImageView();
    private static final Region DIM = new Region();

    private static StackPane host;
    private static Rectangle hostClip;
    private static List<Path> playlist = List.of();
    private static int index;
    private static int consecutiveErrors;

    private static PixelBuffer<ByteBuffer> pixelBuffer;
    private static int bufW;
    private static int bufH;
    private static int videoW;
    private static int videoH;

    // Some trailer files carry baked-in black bars. The first few decoded
    // frames are sampled immediately so the picture fills the page from the
    // start instead of letterboxing for a second or two before cropping.
    private static final int CROP_SAMPLES = 5;
    private static final int CROP_START_FRAME = 1;
    private static final int CROP_SAMPLE_EVERY = 1;
    private static final int CROP_BLACK = 24;
    private static volatile int cropTop;
    private static volatile int cropBottom;
    private static volatile int cropLeft;
    private static volatile int cropRight;
    private static int cropFrame;
    private static int cropSamples;
    private static int sampleTop = Integer.MAX_VALUE;
    private static int sampleBottom = Integer.MAX_VALUE;
    private static int sampleLeft = Integer.MAX_VALUE;
    private static int sampleRight = Integer.MAX_VALUE;

    /**
     * Only one frame update may be queued on the FX thread at a time.
     * VLC calls the render callback on its own thread; queueing every frame
     * there floods the JavaFX queue and makes the whole page stutter.
     */
    private static final AtomicBoolean frameQueued = new AtomicBoolean();
    /** Set on the FX thread: the video is attached to a visible page. */
    private static volatile boolean visible;
    /** 0-100 VLC volume for the backdrop, from the account's sound settings. */
    private static volatile int targetVolume = SoundSettings.effectiveVolume(0);
    /** Watches for a stalled player so the playlist always keeps rolling. */
    private static Timeline watchdog;
    /** Re-applies the gentle volume once VLC's audio output actually exists. */
    private static PauseTransition audioKick;
    /** When the current clip was handed to VLC (nanoseconds). */
    private static volatile long lastPlayNanos;

    private static final ChangeListener<Number> sizeListener =
            (obs, oldValue, newValue) -> updateFit();

    static {
        VIEW.setPreserveRatio(false);
        VIEW.setSmooth(true);
        VIEW.setMouseTransparent(true);
        DIM.getStyleClass().add("trailer-dim");
        DIM.setMouseTransparent(true);
        // A Region's max size defaults to its pref size (0), so ask StackPane
        // to stretch the dim overlay across the whole backdrop.
        DIM.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
    }

    private TrailerBackground() {
    }

    /**
     * Shows the shared video inside {@code newHost} and keeps it running.
     * If the video already plays in another host it is re-parented without
     * restarting, so login -&gt; landing continues seamlessly.
     */
    public static synchronized void attach(StackPane newHost) {
        if (newHost == null || shuttingDown) {
            return;
        }
        if (playlist.isEmpty()) {
            playlist = discover();
            if (!playlist.isEmpty()) {
                // Start on a random trailer, then play all of them in order and
                // loop back through the full playlist.
                index = ThreadLocalRandom.current().nextInt(playlist.size());
            }
        }
        if (playlist.isEmpty()) {
            return;
        }
        ensurePlayer();

        if (host != newHost) {
            releaseHost();
            host = newHost;
            // The video ImageView is non-resizable; without this its old
            // fitted size would become the page's minimum size and stop the
            // page from shrinking with the window (clipping the header/footer).
            newHost.setMinSize(0, 0);
            // Full-bleed cover intentionally overflows the host; clip it so
            // the cropped edges never paint over the rest of the page.
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(newHost.widthProperty());
            clip.heightProperty().bind(newHost.heightProperty());
            hostClip = clip;
            newHost.setClip(clip);
            host.widthProperty().addListener(sizeListener);
            host.heightProperty().addListener(sizeListener);
        }
        visible = true;
        if (VIEW.getParent() != newHost) {
            newHost.getChildren().setAll(VIEW, DIM);
        }
        updateFit();

        if (!started) {
            started = true;
            suspended = false;
            startPending = true;
            resumeMs = 0;
            // Start after the window has actually been shown: creating and
            // playing the VLC audio output inside FXMLLoader.initialize()
            // happens before the stage is visible and can leave the first
            // clip silent on Windows. One pulse later everything is ready.
            Platform.runLater(() -> {
                synchronized (TrailerBackground.class) {
                    if (!startPending) {
                        return;
                    }
                    startPending = false;
                    if (shuttingDown || suspended || player == null) {
                        return;
                    }
                    playCurrent();
                }
            });
        } else if (suspended) {
            suspended = false;
            startPending = false;
            playCurrent();
        } else {
            // Same player is still running (login -> landing re-home): just
            // make sure the volume is still where it belongs.
            applyVolume(player);
        }
    }

    /**
     * Stops rendering into {@code oldHost} and stops playback, remembering the
     * position so the next {@link #attach(StackPane)} re-opens the current
     * trailer there. Ignored when another host already owns the video.
     */
    public static synchronized void detach(StackPane oldHost) {
        if (oldHost == null || host != oldHost) {
            return;
        }
        visible = false;
        releaseHost();
        suspendPlayback();
    }

    /**
     * Releases whichever host owns the video and stops playback. Used when
     * leaving a page that shows the trailer for one that does not; moving
     * between two trailer pages skips this so the video is re-homed without
     * restarting.
     */
    public static synchronized void detach() {
        if (host == null) {
            return;
        }
        visible = false;
        releaseHost();
        suspendPlayback();
    }

    /**
     * Stops the backdrop while another video (e.g. the Easter Egg viewer)
     * needs the audio output, and lets {@link #restore()} bring it back.
     */
    public static synchronized void suspend() {
        visible = false;
        suspendPlayback();
    }

    /** Resumes a backdrop suspended by {@link #suspend()}, if it is on screen. */
    public static synchronized void restore() {
        if (host != null) {
            visible = true;
            if (suspended) {
                suspended = false;
                startPending = false;
                playCurrent();
            }
        }
    }

    /** Releases the VLC player; called once when the application exits. */
    public static synchronized void shutdown() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        visible = false;
        if (watchdog != null) {
            watchdog.stop();
            watchdog = null;
        }
        if (audioKick != null) {
            audioKick.stop();
            audioKick = null;
        }
        releaseHost();
        if (player != null) {
            EmbeddedMediaPlayer current = player;
            player = null;
            try {
                current.controls().stop();
            } catch (RuntimeException ignored) {
                // Already stopped or released.
            }
            try {
                current.release();
            } catch (RuntimeException ignored) {
                // Nothing left to free.
            }
        }
        if (factory != null) {
            try {
                factory.release();
            } catch (RuntimeException ignored) {
                // Nothing left to free.
            }
            factory = null;
        }
        pixelBuffer = null;
        started = false;
        startPending = false;
        suspended = false;
        resumeMs = 0;
    }

    // ------------------------------------------------------------------
    //  Player
    // ------------------------------------------------------------------

    private static void ensurePlayer() {
        if (player != null || shuttingDown) {
            return;
        }
        factory = new MediaPlayerFactory(
                "--no-video-title-show",
                "--avcodec-hw=any",
                "--drop-late-frames",
                "--skip-frames");
        player = factory.mediaPlayers().newEmbeddedMediaPlayer();
        player.videoSurface().set(new CallbackVideoSurface(
                new FxBufferFormat(), new FxRender(), true,
                VideoSurfaceAdapters.getVideoSurfaceAdapter()));
        player.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {
            @Override
            public void playing(MediaPlayer mp) {
                consecutiveErrors = 0;
                // VLC fires "playing" before its real audio output exists
                // (audio().volume() is -1 there, setVolume returns false), so
                // schedule the volume for after the output is up, plus a
                // short delayed retry for slow audio-device start-up.
                Platform.runLater(() -> {
                    if (shuttingDown || player != mp) {
                        return;
                    }
                    applyVolume(mp);
                    if (audioKick != null) {
                        audioKick.playFromStart();
                    }
                    readVideoSize(mp);
                    updateFit();
                });
            }

            @Override
            public void finished(MediaPlayer mp) {
                // Move on to the next trailer, but never from inside VLC's
                // event callback: calling back into libvlc there can hang the
                // player, which made the backdrop stop after a clip.
                Platform.runLater(() -> {
                    if (shuttingDown || suspended || !visible) {
                        return;
                    }
                    advance();
                });
            }

            @Override
            public void error(MediaPlayer mp) {
                // Skip a broken file instead of freezing the backdrop; give up
                // if every trailer fails in a row.
                consecutiveErrors++;
                if (consecutiveErrors <= playlist.size()) {
                    Platform.runLater(() -> {
                        if (shuttingDown || suspended) {
                            return;
                        }
                        // advance() moves to the next trailer in the playlist.
                        advance();
                    });
                }
            }
        });

        // Safety net: if VLC never reports "finished" (it can miss it with a
        // callback video surface), notice the stalled player and roll on.
        watchdog = new Timeline(new KeyFrame(Duration.seconds(1), e -> checkLoop()));
        watchdog.setCycleCount(Animation.INDEFINITE);
        watchdog.play();

        audioKick = new PauseTransition(Duration.millis(350));
        audioKick.setOnFinished(e -> {
            EmbeddedMediaPlayer mp = player;
            if (!shuttingDown && mp != null) {
                applyVolume(mp);
            }
        });
    }

    private static void playCurrent() {
        EmbeddedMediaPlayer mp = player;
        if (mp == null || playlist.isEmpty() || shuttingDown) {
            return;
        }
        Path file = playlist.get(index % playlist.size());
        // The next trailer may have a different size; drop the old geometry.
        videoW = 0;
        videoH = 0;
        resetCrop();
        applyVolume(mp);
        long startMs = resumeMs;
        resumeMs = 0;
        lastPlayNanos = System.nanoTime();
        // VLC's start-time option takes seconds and seeks as the input opens,
        // so a restored clip picks up where it stopped (and starts at 0 for a
        // fresh trailer).
        if (startMs > 0) {
            double seconds = startMs / 1000.0;
            mp.media().play(file.toAbsolutePath().toString(),
                    concat(NEXT_MEDIA_OPTIONS, ":start-time=" + String.format(Locale.ROOT, "%.3f", seconds)));
        } else {
            mp.media().play(file.toAbsolutePath().toString(), NEXT_MEDIA_OPTIONS);
        }
    }

    private static String[] concat(String[] options, String extra) {
        String[] out = new String[options.length + 1];
        System.arraycopy(options, 0, out, 0, options.length);
        out[options.length] = extra;
        return out;
    }

    /**
     * Stops playback for a hidden/suspended backdrop while remembering the
     * current clip position, so it can continue when shown again.
     */
    private static void suspendPlayback() {
        suspended = true;
        frameQueued.set(false);
        EmbeddedMediaPlayer mp = player;
        if (mp == null || shuttingDown) {
            return;
        }
        try {
            if (mp.status().isPlaying()) {
                long time = mp.status().time();
                if (time > 0) {
                    resumeMs = time;
                }
            }
            mp.controls().stop();
        } catch (RuntimeException ignored) {
            // Player torn down mid-navigation.
        }
    }

    private static void advance() {
        if (shuttingDown || playlist.isEmpty()) {
            return;
        }
        // Stamp first: a watchdog tick landing right after must not advance twice.
        lastPlayNanos = System.nanoTime();
        resumeMs = 0;
        // Play the full playlist in order, then loop back to its start.
        index = (index + 1) % playlist.size();
        playCurrent();
    }

    /** Moves to the next trailer when the player sits idle after a clip. */
    private static void checkLoop() {
        EmbeddedMediaPlayer mp = player;
        if (mp == null || shuttingDown || !started || !visible || suspended) {
            return;
        }
        try {
            if (mp.status().isPlaying()) {
                // VLC can reset the audio output on track switches; keep the
                // backdrop quiet and audible while the clip is playing.
                applyVolume(mp);
                return;
            }
            // Give a freshly started clip a moment to actually begin.
            if (System.nanoTime() - lastPlayNanos < 3_000_000_000L) {
                return;
            }
            advance();
        } catch (RuntimeException ignored) {
            // Player is between media; the next tick retries.
        }
    }

    /**
     * Keeps the backdrop's sound gentle, unmuted and on its real audio track.
     * Safe to call before VLC has created the audio output: the calls simply
     * do nothing then and the next retry applies them.
     */
    private static void applyVolume(MediaPlayer mp) {
        if (mp == null || shuttingDown) {
            return;
        }
        try {
            if (mp.audio().track() <= 0) {
                for (TrackDescription track : mp.audio().trackDescriptions()) {
                    if (track.id() > 0) {
                        mp.audio().setTrack(track.id());
                        break;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Track list not ready yet; retried on the next tick.
        }
        try {
            if (mp.audio().isMute()) {
                mp.audio().setMute(false);
            }
            if (mp.audio().volume() != targetVolume) {
                mp.audio().setVolume(targetVolume);
            }
        } catch (RuntimeException ignored) {
            // Audio output not ready yet; retried on the next tick.
        }
    }

    /** Re-applies the signed-in account's saved sound settings to the trailer. */
    public static synchronized void applySettings() {
        int userId = Session.userId();
        if (userId > 0) {
            // The sign-in backdrop reuses the same volume after logout.
            SoundSettings.remember(userId);
        }
        targetVolume = SoundSettings.effectiveVolume(userId);
        applyVolume(player);
    }

    /** Previews a volume while the settings dialog is open (not persisted). */
    public static synchronized void previewVolume(int volume) {
        targetVolume = Math.max(0, Math.min(100, volume));
        applyVolume(player);
    }

    /** Real video size (VLC's buffer can be padded to macro-block height). */
    private static void readVideoSize(MediaPlayer mp) {
        try {
            java.awt.Dimension dim = mp.video().videoDimension();
            if (dim != null && dim.width > 0 && dim.height > 0) {
                videoW = dim.width;
                videoH = dim.height;
            }
        } catch (RuntimeException ignored) {
            // Not reported yet; the padded buffer size is used instead.
        }
    }

    // ------------------------------------------------------------------
    //  Black-bar detection for letterboxed trailer files
    // ------------------------------------------------------------------

    private static void resetCrop() {
        cropTop = 0;
        cropBottom = 0;
        cropLeft = 0;
        cropRight = 0;
        cropFrame = 0;
        cropSamples = 0;
        sampleTop = Integer.MAX_VALUE;
        sampleBottom = Integer.MAX_VALUE;
        sampleLeft = Integer.MAX_VALUE;
        sampleRight = Integer.MAX_VALUE;
    }

    /**
     * Measures baked-in black bars on the decoded frame (VLC callback thread).
     * The smallest bar per side across the samples wins, so a dark scene can
     * never crop real picture.
     */
    private static void sampleBlackBars(ByteBuffer buffer, BufferFormat format) {
        if (buffer == null || format == null || shuttingDown) {
            return;
        }
        int width = format.getWidth();
        int height = format.getHeight();
        int[] pitches = format.getPitches();
        int stride = pitches == null || pitches.length == 0 ? width * 4 : pitches[0];
        if (width <= 0 || height <= 0 || stride < width * 4) {
            return;
        }
        int frame = ++cropFrame;
        if (frame < CROP_START_FRAME || cropSamples >= CROP_SAMPLES
                || (frame - CROP_START_FRAME) % CROP_SAMPLE_EVERY != 0) {
            return;
        }
        int stepX = Math.max(1, width / 160);
        int stepY = Math.max(1, height / 160);
        int top = 0;
        while (top < height && rowIsBlack(buffer, top, width, stepX, stride)) {
            top++;
        }
        int bottom = 0;
        while (bottom < height - top
                && rowIsBlack(buffer, height - 1 - bottom, width, stepX, stride)) {
            bottom++;
        }
        int left = 0;
        while (left < width && columnIsBlack(buffer, left, height, stepY, stride)) {
            left++;
        }
        int right = 0;
        while (right < width - left
                && columnIsBlack(buffer, width - 1 - right, height, stepY, stride)) {
            right++;
        }
        int activeW = width - left - right;
        int activeH = height - top - bottom;
        if (activeW <= width / 10 || activeH <= height / 10) {
            return; // A black/fade frame tells us nothing.
        }
        sampleTop = Math.min(sampleTop, top);
        sampleBottom = Math.min(sampleBottom, bottom);
        sampleLeft = Math.min(sampleLeft, left);
        sampleRight = Math.min(sampleRight, right);
        cropSamples++;
        if (cropSamples >= CROP_SAMPLES) {
            int t = sampleTop;
            int b = sampleBottom;
            int l = sampleLeft;
            int r = sampleRight;
            Platform.runLater(() -> {
                cropTop = t;
                cropBottom = b;
                cropLeft = l;
                cropRight = r;
                updateFit();
            });
        }
    }

    private static boolean rowIsBlack(ByteBuffer buffer, int y, int width,
                                      int stepX, int stride) {
        int row = y * stride;
        for (int x = 0; x < width; x += stepX) {
            int i = row + x * 4;
            if ((buffer.get(i) & 0xFF) > CROP_BLACK
                    || (buffer.get(i + 1) & 0xFF) > CROP_BLACK
                    || (buffer.get(i + 2) & 0xFF) > CROP_BLACK) {
                return false;
            }
        }
        return true;
    }

    private static boolean columnIsBlack(ByteBuffer buffer, int x, int height,
                                         int stepY, int stride) {
        int col = x * 4;
        for (int y = 0; y < height; y += stepY) {
            int i = y * stride + col;
            if ((buffer.get(i) & 0xFF) > CROP_BLACK
                    || (buffer.get(i + 1) & 0xFF) > CROP_BLACK
                    || (buffer.get(i + 2) & 0xFF) > CROP_BLACK) {
                return false;
            }
        }
        return true;
    }

    private static void releaseHost() {
        StackPane previous = host;
        host = null;
        if (previous != null) {
            previous.widthProperty().removeListener(sizeListener);
            previous.heightProperty().removeListener(sizeListener);
            if (hostClip != null && previous.getClip() == hostClip) {
                previous.setClip(null);
            }
        }
        hostClip = null;
        if (VIEW.getParent() instanceof StackPane parent) {
            parent.getChildren().removeAll(VIEW, DIM);
        }
    }

    // ------------------------------------------------------------------
    //  Cover-fit: fills the whole page while keeping the exact aspect ratio
    // ------------------------------------------------------------------

    private static void updateFit() {
        StackPane current = host;
        if (current == null) {
            return;
        }
        double hostW = current.getWidth();
        double hostH = current.getHeight();
        Image image = VIEW.getImage();
        if (hostW <= 0 || hostH <= 0
                || image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return;
        }
        // Crop only VLC's padded rows (1920x1088 for a 1080p clip) - that is
        // not a zoom, it just removes the extra black lines from the buffer.
        double frameW = image.getWidth();
        double frameH = image.getHeight();
        double contentW = Math.max(2, frameW - cropLeft - cropRight);
        double contentH = Math.max(2, frameH - cropTop - cropBottom);
        if (videoW > 0) {
            contentW = Math.min(contentW, videoW);
        }
        if (videoH > 0) {
            contentH = Math.min(contentH, videoH);
        }
        Rectangle2D viewport = new Rectangle2D(cropLeft, cropTop, contentW, contentH);
        if (!viewport.equals(VIEW.getViewport())) {
            VIEW.setViewport(viewport);
        }

        // Scale proportionally to cover the host, then let the host clip crop
        // the overflow. This is a centered cover fit, never a stretched zoom.
        double aspect = contentW / contentH;
        double hostAspect = hostW / hostH;
        double fitW;
        double fitH;
        if (hostAspect > aspect) {
            fitW = hostW;
            fitH = hostW / aspect;
        } else {
            fitH = hostH;
            fitW = hostH * aspect;
        }
        // Round up a hair so no 1px gap can show at the page edge.
        VIEW.setFitWidth(Math.ceil(fitW));
        VIEW.setFitHeight(Math.ceil(fitH));
    }

    // ------------------------------------------------------------------
    //  Frame rendering into the shared ImageView
    // ------------------------------------------------------------------

    private static final class FxBufferFormat implements BufferFormatCallback {
        @Override
        public BufferFormat getBufferFormat(int sourceWidth, int sourceHeight) {
            // Native size: every trailer is 1080p, no rescaling needed.
            bufW = Math.max(2, sourceWidth & ~1);
            bufH = Math.max(2, sourceHeight & ~1);
            return new RV32BufferFormat(bufW, bufH);
        }

        @Override
        public void allocatedBuffers(ByteBuffer[] buffers) {
            if (shuttingDown) {
                return;
            }
            pixelBuffer = new PixelBuffer<>(bufW, bufH, buffers[0],
                    PixelFormat.getByteBgraPreInstance());
            WritableImage frame = new WritableImage(pixelBuffer);
            Platform.runLater(() -> {
                if (shuttingDown) {
                    return;
                }
                VIEW.setImage(frame);
                if (videoW <= 0 && player != null) {
                    readVideoSize(player);
                }
                updateFit();
            });
        }
    }

    private static final class FxRender implements RenderCallback {
        @Override
        public void display(MediaPlayer mediaPlayer, ByteBuffer[] nativeBuffers,
                            BufferFormat bufferFormat) {
            if (pixelBuffer == null || shuttingDown || !visible) {
                return;
            }
            if (nativeBuffers != null && nativeBuffers.length > 0) {
                sampleBlackBars(nativeBuffers[0], bufferFormat);
            }
            // Coalesce: one queued FX update at a time. Without this the FX
            // queue grows faster than it drains and the whole page stutters.
            if (!frameQueued.compareAndSet(false, true)) {
                return;
            }
            Platform.runLater(() -> {
                frameQueued.set(false);
                if (shuttingDown || !visible) {
                    return;
                }
                // Re-read the field: switching trailers frees the previous
                // native buffer, and touching it afterwards corrupts frames.
                PixelBuffer<ByteBuffer> current = pixelBuffer;
                if (current == null) {
                    return;
                }
                if (videoW <= 0 && player != null) {
                    readVideoSize(player);
                    updateFit();
                }
                try {
                    current.updateBuffer(buffer -> null);
                } catch (RuntimeException ignored) {
                    // The buffer was replaced mid-update; the next frame fixes it.
                }
            });
        }
    }

    // ------------------------------------------------------------------
    //  Playlist
    // ------------------------------------------------------------------

    /** Every trailer file in the resource folder, in stable order. */
    private static List<Path> discover() {
        List<Path> out = new ArrayList<>();
        URL directory = TrailerBackground.class.getResource(RESOURCE_DIR);
        if (directory != null && "file".equalsIgnoreCase(directory.getProtocol())) {
            try (Stream<Path> files = Files.list(Path.of(directory.toURI()))) {
                files.filter(Files::isRegularFile)
                        .filter(TrailerBackground::isVideo)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString(),
                                String.CASE_INSENSITIVE_ORDER))
                        .forEach(out::add);
            } catch (Exception ignored) {
                // Fall through to the source-tree lookup.
            }
        }
        if (out.isEmpty()) {
            Path source = Path.of("src/main/resources" + RESOURCE_DIR);
            if (Files.isDirectory(source)) {
                try (Stream<Path> files = Files.list(source)) {
                    files.filter(Files::isRegularFile)
                            .filter(TrailerBackground::isVideo)
                            .sorted(Comparator.comparing(p -> p.getFileName().toString(),
                                    String.CASE_INSENSITIVE_ORDER))
                            .forEach(out::add);
                } catch (Exception ignored) {
                    // No trailers: the pages keep their plain dark backdrop.
                }
            }
        }
        return out;
    }

    private static boolean isVideo(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".mp4") || name.endsWith(".mkv")
                || name.endsWith(".mov") || name.endsWith(".webm");
    }
}
