package MainApp.wikidata;

import javafx.application.Platform;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Loads Wikimedia Commons celebrity thumbnails for the admin UI off the FX
 * thread. A proper User-Agent is required because Commons rejects the default
 * JavaFX URL request with HTTP 403. Finished images and raw thumbnail bytes
 * stay in memory, so saving a picked celebrity poster can reuse the artwork
 * that was already fetched for the preview instead of downloading it again.
 */
public final class WikidataImages {

    private static final String USER_AGENT = "GuessIt/1.0 (JavaFX guessing game)";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final int CACHE_LIMIT = 96;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Map<String, Image> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });
    private static final Map<String, byte[]> BYTES = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });
    private static final Map<String, List<Consumer<Image>>> PENDING = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "wikidata-image");
        thread.setDaemon(true);
        return thread;
    });

    private WikidataImages() {
    }

    /** Already loaded image for this celebrity and Commons width, or null. */
    public static Image cached(WikidataCelebrity celebrity, int width) {
        if (celebrity == null || !celebrity.hasPoster()) {
            return null;
        }
        return CACHE.get(celebrity.posterUrl(width));
    }

    /** Raw thumbnail bytes already fetched for this celebrity width, or null. */
    public static byte[] cachedBytes(WikidataCelebrity celebrity, int width) {
        if (celebrity == null || !celebrity.hasPoster()) {
            return null;
        }
        return BYTES.get(celebrity.posterUrl(width));
    }

    /**
     * Returns the thumbnail bytes, using the cache or downloading them on the
     * calling thread. Call this from a background thread; saving a picked
     * celebrity hits the cache when the preview already loaded.
     */
    public static byte[] bytes(WikidataCelebrity celebrity, int width) throws IOException {
        if (celebrity == null || !celebrity.hasPoster()) {
            return null;
        }
        String url = celebrity.posterUrl(width);
        byte[] memo = BYTES.get(url);
        if (memo != null) {
            return memo;
        }
        byte[] body = download(url);
        BYTES.put(url, body);
        Image image = decode(body);
        if (image != null) {
            CACHE.put(url, image);
        }
        return body;
    }

    /**
     * Loads a celebrity's Commons thumbnail in the background and hands it to
     * {@code onReady} on the FX thread (null when no poster or download fails).
     */
    public static void load(WikidataCelebrity celebrity, int width, Consumer<Image> onReady) {
        if (celebrity == null || !celebrity.hasPoster()) {
            onReady.accept(null);
            return;
        }
        String url = celebrity.posterUrl(width);
        Image memo = CACHE.get(url);
        if (memo != null) {
            onReady.accept(memo);
            return;
        }
        List<Consumer<Image>> waiting =
                PENDING.computeIfAbsent(url, ignored -> new CopyOnWriteArrayList<>());
        waiting.add(onReady);
        if (waiting.size() > 1) {
            return; // A download for this thumbnail is already running.
        }
        POOL.execute(() -> {
            Image image = null;
            try {
                byte[] body = download(url);
                BYTES.put(url, body);
                image = decode(body);
                if (image != null) {
                    CACHE.put(url, image);
                }
            } catch (IOException ignored) {
                // Listeners receive null and fall back to a placeholder.
            }
            Image ready = image;
            List<Consumer<Image>> listeners = PENDING.remove(url);
            Platform.runLater(() -> {
                if (listeners != null) {
                    listeners.forEach(listener -> listener.accept(ready));
                }
            });
        });
    }

    private static byte[] download(String url) throws IOException {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "image/*")
                    .timeout(REQUEST_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<byte[]> response = HTTP.send(request,
                    HttpResponse.BodyHandlers.ofByteArray());
            byte[] body = response.body();
            if (response.statusCode() != 200 || body == null || body.length == 0) {
                throw new IOException("Thumbnail download failed (HTTP "
                        + response.statusCode() + ").");
            }
            return body;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Thumbnail download was interrupted.", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("The thumbnail address is not valid.", e);
        }
    }

    private static Image decode(byte[] body) {
        try {
            Image image = new Image(new ByteArrayInputStream(body));
            return image.isError() || image.getWidth() <= 0 ? null : image;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
