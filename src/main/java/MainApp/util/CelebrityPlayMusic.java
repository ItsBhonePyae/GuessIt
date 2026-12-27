package MainApp.util;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;
import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Looping lofi background music for Celebrity Play matches.
 *
 * <p>The track starts when a celebrity round begins, keeps playing across the
 * rounds of the same match, and stops when the match ends. The volume is kept
 * for the session and shared by every round's volume slider.</p>
 */
public final class CelebrityPlayMusic {

    private static final String RESOURCE_DIR = "/assets/Lofi/";
    private static final int DEFAULT_VOLUME = 60;

    private static MediaPlayerFactory factory;
    private static MediaPlayer player;
    private static Timeline volumeKeeper;
    private static Path trackPath;
    private static int volume = DEFAULT_VOLUME;
    private static boolean active;
    private static boolean shuttingDown;

    private CelebrityPlayMusic() {
    }

    /** Current volume (0-100), also used as the slider's starting value. */
    public static synchronized int volume() {
        return volume;
    }

    /** Changes the music volume right away and remembers it for the rounds. */
    public static synchronized void setVolume(int value) {
        volume = Math.max(0, Math.min(100, value));
        if (active) {
            applyVolume(player);
        }
    }

    /**
     * Starts the loop if it is not already playing. Calling this again for
     * the next round leaves the current playback untouched.
     */
    public static synchronized void start() {
        if (active || shuttingDown) {
            return;
        }
        Path track = track();
        if (track == null) {
            return;
        }
        if (player == null) {
            try {
                factory = new MediaPlayerFactory("--no-video-title-show", "--quiet");
                player = factory.mediaPlayers().newMediaPlayer();
                player.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {
                    @Override
                    public void playing(MediaPlayer mp) {
                        Platform.runLater(() -> {
                            synchronized (CelebrityPlayMusic.class) {
                                if (!shuttingDown && active && player == mp) {
                                    applyVolume(mp);
                                }
                            }
                        });
                    }

                    @Override
                    public void finished(MediaPlayer mp) {
                        Platform.runLater(() -> {
                            synchronized (CelebrityPlayMusic.class) {
                                if (shuttingDown || !active || player != mp) {
                                    return;
                                }
                                playTrack(mp, track());
                            }
                        });
                    }
                });
            } catch (Throwable error) {
                releaseQuietly(player, factory);
                player = null;
                factory = null;
                return;
            }
        }
        active = true;
        ensureVolumeKeeper();
        playTrack(player, track);
    }

    /** Stops the music immediately (match finished or abandoned). */
    public static synchronized void stop() {
        active = false;
        if (volumeKeeper != null) {
            volumeKeeper.stop();
        }
        MediaPlayer mp = player;
        MediaPlayerFactory f = factory;
        player = null;
        factory = null;
        if (mp == null && f == null) {
            return;
        }
        try {
            if (mp != null) {
                mp.controls().stop();
            }
        } catch (Throwable ignored) {
            // The player may already be between media.
        }
        Thread release = new Thread(() -> releaseQuietly(mp, f), "celebrity-music-release");
        release.setDaemon(true);
        release.start();
    }

    /** Called when the application window closes. */
    public static synchronized void shutdown() {
        shuttingDown = true;
        active = false;
        if (volumeKeeper != null) {
            volumeKeeper.stop();
            volumeKeeper = null;
        }
        MediaPlayer mp = player;
        MediaPlayerFactory f = factory;
        player = null;
        factory = null;
        try {
            if (mp != null) {
                mp.controls().stop();
            }
        } catch (Throwable ignored) {
            // Best effort on exit.
        }
        releaseQuietly(mp, f);
    }

    private static void playTrack(MediaPlayer mp, Path track) {
        if (mp == null || track == null || shuttingDown) {
            return;
        }
        applyVolume(mp);
        try {
            // Loop the track until the match ends.
            mp.media().play(track.toAbsolutePath().toString(), ":input-repeat=65535");
        } catch (RuntimeException ignored) {
            // Nothing else to play; the round still works silently.
        }
    }

    private static void applyVolume(MediaPlayer mp) {
        if (mp == null || shuttingDown) {
            return;
        }
        try {
            if (mp.audio().isMute()) {
                mp.audio().setMute(false);
            }
            if (mp.audio().volume() != volume) {
                mp.audio().setVolume(volume);
            }
        } catch (RuntimeException ignored) {
            // Audio output not ready yet; the keeper retries shortly.
        }
    }

    private static void ensureVolumeKeeper() {
        if (volumeKeeper == null) {
            volumeKeeper = new Timeline(new KeyFrame(Duration.millis(400), e -> {
                synchronized (CelebrityPlayMusic.class) {
                    if (active && player != null) {
                        applyVolume(player);
                    }
                }
            }));
            volumeKeeper.setCycleCount(Animation.INDEFINITE);
        }
        volumeKeeper.play();
    }

    private static void releaseQuietly(MediaPlayer mp, MediaPlayerFactory f) {
        try {
            if (mp != null) {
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
    }

    /** Resolves the lofi track from the resource folder (or source tree). */
    private static Path track() {
        if (trackPath != null && Files.isRegularFile(trackPath)) {
            return trackPath;
        }
        trackPath = findTrack();
        return trackPath;
    }

    private static Path findTrack() {
        URL directory = CelebrityPlayMusic.class.getResource(RESOURCE_DIR);
        if (directory != null && "file".equalsIgnoreCase(directory.getProtocol())) {
            try {
                Path found = firstAudio(Path.of(directory.toURI()));
                if (found != null) {
                    return found;
                }
            } catch (Exception ignored) {
                // Fall through to the source-tree lookup.
            }
        }
        return firstAudio(Path.of("src/main/resources" + RESOURCE_DIR));
    }

    private static Path firstAudio(Path directory) {
        if (directory == null || !Files.isDirectory(directory)) {
            return null;
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(CelebrityPlayMusic::isAudio)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString(),
                            String.CASE_INSENSITIVE_ORDER))
                    .findFirst()
                    .orElse(null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean isAudio(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".m4a") || name.endsWith(".mp3")
                || name.endsWith(".aac") || name.endsWith(".wav")
                || name.endsWith(".ogg");
    }
}
