package MainApp.util;

import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.media.Media;
import uk.co.caprica.vlcj.media.MediaParsedStatus;
import uk.co.caprica.vlcj.media.Meta;
import uk.co.caprica.vlcj.media.MetaData;
import uk.co.caprica.vlcj.media.ParseFlag;

import java.io.File;

/**
 * Reads duration and basic tags from a media file with VLC.
 *
 * <p>VLC is already a project dependency (the movie player uses vlcj), so the
 * same native library is reused here. The factory is created once and kept
 * for the lifetime of the process.</p>
 */
public final class MediaMetadataUtil {

    private static MediaPlayerFactory factory;
    private static boolean unavailable;

    private MediaMetadataUtil() {
    }

    /**
     * @return duration in seconds (0 when unknown) plus optional embedded tags.
     */
    public static synchronized MediaInfo read(File file) {
        double durationSeconds = 0;
        String title = null;
        String artist = null;
        String genre = null;

        if (file == null || !file.isFile()) {
            return new MediaInfo(0, null, null, null);
        }

        try {
            MediaPlayerFactory playerFactory = factory();
            if (playerFactory != null) {
                Media media = playerFactory.media().newMedia(file.getAbsolutePath());
                try {
                    // VLC parses asynchronously: request local parsing, then
                    // wait briefly for the duration and tags to become available.
                    media.parsing().parse(ParseFlag.PARSE_LOCAL, ParseFlag.FETCH_LOCAL);
                    long deadline = System.currentTimeMillis() + 4000;
                    while (System.currentTimeMillis() < deadline) {
                        MediaParsedStatus status = media.parsing().status();
                        if (status == MediaParsedStatus.DONE
                                || status == MediaParsedStatus.FAILED
                                || status == MediaParsedStatus.TIMEOUT
                                || status == MediaParsedStatus.SKIPPED) {
                            break;
                        }
                        try {
                            Thread.sleep(20);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }

                    long durationMs = media.info().duration();
                    if (durationMs > 0) {
                        durationSeconds = durationMs / 1000.0;
                    }
                    MetaData tags = media.meta().asMetaData();
                    if (tags != null) {
                        title = clean(tags.get(Meta.TITLE));
                        artist = clean(tags.get(Meta.ARTIST));
                        genre = clean(tags.get(Meta.GENRE));
                    }
                } finally {
                    media.release();
                }
            }
        } catch (Throwable ignored) {
            // Metadata is a convenience: never let it block adding an asset.
        }

        return new MediaInfo(durationSeconds, title, artist, genre);
    }

    private static synchronized MediaPlayerFactory factory() {
        if (factory == null && !unavailable) {
            try {
                factory = new MediaPlayerFactory("--quiet");
                Runtime.getRuntime().addShutdownHook(new Thread(
                        MediaMetadataUtil::shutdown, "vlcj-metadata-shutdown"));
            } catch (Throwable ex) {
                unavailable = true;
                factory = null;
            }
        }
        return factory;
    }

    /** Releases the shared VLC instance; called when the application exits. */
    public static synchronized void shutdown() {
        MediaPlayerFactory current = factory;
        factory = null;
        unavailable = true;
        if (current != null) {
            try {
                current.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record MediaInfo(double durationSeconds, String title, String artist, String genre) {
    }
}
