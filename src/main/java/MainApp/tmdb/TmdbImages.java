package MainApp.tmdb;

import javafx.application.Platform;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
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
 * Loads TMDB artwork for the UI without freezing it. Every image is requested
 * from image.tmdb.org first and, when that host is unreachable, through the
 * wsrv.nl proxy. Finished images stay in memory, and a request that is already
 * running is shared, so a result list never downloads the same thumbnail twice.
 */
public final class TmdbImages {

    private static final int CACHE_LIMIT = 96;
    private static final Map<String, Image> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });
    private static final Map<String, List<Consumer<Image>>> PENDING = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "tmdb-image");
        thread.setDaemon(true);
        return thread;
    });

    private TmdbImages() {
    }

    /** Already loaded image, or null. Safe to call on the FX thread. */
    public static Image cached(String size, String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return null;
        }
        return CACHE.get(size + posterPath);
    }

    /**
     * Loads a poster in the background and hands it to {@code onReady} on the
     * FX thread (null when the image cannot be fetched).
     */
    public static void load(String size, String posterPath, Consumer<Image> onReady) {
        if (posterPath == null || posterPath.isBlank()) {
            onReady.accept(null);
            return;
        }
        String key = size + posterPath;
        Image memo = CACHE.get(key);
        if (memo != null) {
            onReady.accept(memo);
            return;
        }

        List<Consumer<Image>> waiting =
                PENDING.computeIfAbsent(key, ignored -> new CopyOnWriteArrayList<>());
        waiting.add(onReady);
        if (waiting.size() > 1) {
            return; // A download for this image is already running.
        }
        POOL.execute(() -> {
            Image image = fetch(size, posterPath);
            if (image != null) {
                CACHE.put(key, image);
            }
            List<Consumer<Image>> listeners = PENDING.remove(key);
            Platform.runLater(() -> {
                if (listeners != null) {
                    listeners.forEach(listener -> listener.accept(image));
                }
            });
        });
    }

    /** Downloads the bytes (with the proxy fallback), then builds the image. */
    private static Image fetch(String size, String posterPath) {
        try {
            byte[] bytes = TmdbClient.imageBytes(size, posterPath);
            Image image = new Image(new ByteArrayInputStream(bytes));
            if (image.isError() || image.getWidth() <= 0) {
                return null;
            }
            return image;
        } catch (Exception e) {
            return null;
        }
    }
}
