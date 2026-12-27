package MainApp.util;

import javafx.scene.image.Image;

/** Shared G-Coin artwork and number formatting for every top bar and reward popup. */
public final class GCoin {

    private static final String ASSET = "/assets/Coin/G-coin.png";
    private static Image cached;

    private GCoin() {
    }

    /** Cached G-Coin artwork (scaled once for crisp icons and reward popups). */
    public static Image image() {
        if (cached == null) {
            try {
                java.net.URL url = GCoin.class.getResource(ASSET);
                if (url != null) {
                    cached = new Image(url.toExternalForm(), 512, 512, true, true);
                }
            } catch (Exception ignored) {
                // The UI still works without the artwork.
            }
        }
        return cached;
    }

    public static String format(int coins) {
        return String.format(java.util.Locale.US, "%,d", Math.max(0, coins));
    }
}
