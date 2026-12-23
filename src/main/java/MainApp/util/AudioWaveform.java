package MainApp.util;

import uk.co.caprica.vlcj.factory.MediaPlayerFactory;
import uk.co.caprica.vlcj.player.base.MediaPlayer;
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Peak envelope of an audio file for the song timeline.
 *
 * <p>Formats the JDK can read are decoded directly. Anything else VLC can play
 * (MP3, M4A, ...) is first transcoded to a temporary WAV by VLC, so the wave is
 * always the real waveform of the file. A byte-energy shape is only used when
 * both decoders fail.</p>
 */
public final class AudioWaveform {

    private AudioWaveform() {
    }

    /** Normalised peaks (0..1) split into {@code buckets} slots. */
    public static double[] peaks(File file, int buckets) {
        int count = Math.max(8, buckets);
        if (file == null || !file.isFile()) {
            return flat(count);
        }
        double[] decoded = decodePcm(file, count);
        if (decoded != null) {
            return decoded;
        }
        Path wav = null;
        try {
            wav = transcodeWithVlc(file);
            double[] fromVlc = decodePcm(wav.toFile(), count);
            if (fromVlc != null) {
                return fromVlc;
            }
        } catch (Exception ignored) {
            // VLC unavailable: fall through to the visual fallback.
        } finally {
            if (wav != null) {
                try {
                    Files.deleteIfExists(wav);
                } catch (IOException ignored) {
                    // The temp file is harmless.
                }
            }
        }
        return fallback(file, count);
    }

    /** Decodes PCM through javax.sound, or null when the format is unsupported. */
    private static double[] decodePcm(File file, int count) {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file)) {
            AudioFormat format = in.getFormat();
            AudioFormat pcm = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    format.getSampleRate(), 16, format.getChannels(),
                    format.getChannels() * 2, format.getSampleRate(), false);
            try (AudioInputStream converted = AudioSystem.getAudioInputStream(pcm, in)) {
                long frames = Math.max(1, converted.getFrameLength());
                int channels = Math.max(1, pcm.getChannels());
                double framesPerBucket = Math.max(1.0, (double) frames / count);
                double[] peaks = new double[count];
                byte[] buffer = new byte[8192 * channels * 2];
                long frame = 0;
                int read;
                while ((read = converted.read(buffer)) > 0) {
                    int frameBytes = channels * 2;
                    for (int offset = 0; offset + frameBytes <= read;
                         offset += frameBytes, frame++) {
                        int bucket = (int) Math.min(count - 1, frame / framesPerBucket);
                        double sample = 0;
                        for (int channel = 0; channel < channels; channel++) {
                            int low = buffer[offset + channel * 2] & 0xff;
                            int high = buffer[offset + channel * 2 + 1];
                            short value = (short) ((high << 8) | low);
                            sample = Math.max(sample, Math.abs(value) / 32768.0);
                        }
                        peaks[bucket] = Math.max(peaks[bucket], sample);
                    }
                }
                normalize(peaks);
                return peaks;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Uses VLC to decode any playable file into a mono PCM WAV. VLC transcodes
     * faster than real time, so even a long track only takes a moment.
     */
    private static Path transcodeWithVlc(File file) throws Exception {
        Path output = Files.createTempFile("guessit-wave", ".wav");
        boolean ok = false;
        try {
            CountDownLatch done = new CountDownLatch(1);
            MediaPlayerFactory factory = new MediaPlayerFactory();
            try {
                MediaPlayer player = factory.mediaPlayers().newMediaPlayer();
                try {
                    player.events().addMediaPlayerEventListener(new MediaPlayerEventAdapter() {
                        @Override public void finished(MediaPlayer mp) { done.countDown(); }
                        @Override public void error(MediaPlayer mp) { done.countDown(); }
                    });
                    String destination = output.toAbsolutePath().toString().replace('\\', '/');
                    player.media().play(file.getAbsolutePath(),
                            ":sout=#transcode{acodec=s16l,channels=1,samplerate=11025}"
                                    + ":std{access=file,mux=wav,dst=" + destination + "}",
                            ":no-sout-video");
                    if (!done.await(60, TimeUnit.SECONDS)) {
                        throw new IOException("Audio decoding timed out.");
                    }
                } finally {
                    player.release();
                }
            } finally {
                factory.release();
            }
            if (Files.size(output) <= 44) {
                throw new IOException("VLC could not decode this audio file.");
            }
            ok = true;
            return output;
        } finally {
            if (!ok) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** Last resort when neither the JDK nor VLC can decode the file. */
    private static double[] fallback(File file, int count) {
        double[] peaks = new double[count];
        long size = Math.max(1, file.length());
        double bytesPerBucket = Math.max(1.0, (double) size / count);
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] buffer = new byte[65536];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) > 0) {
                for (int i = 0; i < read; i++) {
                    int bucket = (int) Math.min(count - 1, total / bytesPerBucket);
                    peaks[bucket] += Math.abs((buffer[i] & 0xff) - 128);
                    total++;
                }
            }
        } catch (Exception e) {
            return flat(count);
        }
        normalize(peaks);
        return peaks;
    }

    private static double[] flat(int count) {
        double[] peaks = new double[count];
        Arrays.fill(peaks, 0.25);
        return peaks;
    }

    private static void normalize(double[] peaks) {
        double max = 0;
        for (double peak : peaks) {
            max = Math.max(max, peak);
        }
        if (max <= 0) {
            Arrays.fill(peaks, 0.25);
            return;
        }
        for (int i = 0; i < peaks.length; i++) {
            // Compress the range so quiet passages stay visible in the bar.
            peaks[i] = Math.pow(peaks[i] / max, 0.7);
        }
    }
}
