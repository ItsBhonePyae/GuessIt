package MainApp.util;

/**
 * Lifecycle hooks for pages hosted by {@link Navigator}.
 *
 * <p>Pages are cached between visits, so temporary animations, listeners and
 * decoded artwork are released when a page is hidden while the FXML tree stays
 * reusable. {@link #dispose()} is called when the cached page is dropped.</p>
 */
public interface PageLifecycle {
    /** The page is attached to the stage's scene and becomes the visible page. */
    default void onPageShown() {
    }

    /** The page is about to leave the scene. Stop timers and drop heavy caches. */
    default void onPageHidden() {
    }

    /** The page is being evicted from the navigator cache and will never return. */
    default void dispose() {
    }
}
