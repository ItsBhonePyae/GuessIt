package MainApp.util;

import javafx.scene.image.Image;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.layout.BackgroundPosition;
import javafx.scene.layout.BackgroundRepeat;
import javafx.scene.layout.BackgroundSize;
import javafx.scene.layout.Region;

import java.net.URL;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Bundled profile banners. This is the placeholder catalogue for the banner
 * reward system: the chosen banner is stored per account in the user
 * preferences until the rewards system owns it.
 */
public final class ProfileBanners {

    public record Option(String id, String name, String resource) {
    }

    private static final String KEY = "profileBanner.";
    private static final Preferences PREFS =
            Preferences.userNodeForPackage(ProfileBanners.class);

    private static final List<Option> OPTIONS = List.of(
            new Option("sky", "Sky", "/assets/menu posters/1379590.png"),
            new Option("spider-verse", "Spider-Verse", "/assets/menu posters/1319123.jpeg"),
            new Option("noir", "Noir", "/assets/menu posters/1355181.jpeg"),
            new Option("wizards", "Wizards", "/assets/menu posters/794331.jpg"),
            new Option("sakura", "Sakura", "/assets/menu posters/978464.jpg")
    );

    private ProfileBanners() {
    }

    public static List<Option> options() {
        return OPTIONS;
    }

    /** The banner saved for this account, or the default one. */
    public static Option current(int userId) {
        String saved = PREFS.get(KEY + userId, OPTIONS.get(0).id());
        for (Option option : OPTIONS) {
            if (option.id().equals(saved)) {
                return option;
            }
        }
        return OPTIONS.get(0);
    }

    public static void select(int userId, String id) {
        if (find(id) != null) {
            PREFS.put(KEY + userId, id);
            try {
                PREFS.flush();
            } catch (Exception ignored) {
                // The in-memory choice still applies for this run.
            }
        }
    }

    private static Option find(String id) {
        for (Option option : OPTIONS) {
            if (option.id().equals(id)) {
                return option;
            }
        }
        return null;
    }

    /** Paints the banner artwork onto a region (cover, centred). */
    public static void apply(Region region, Option option) {
        if (region == null) {
            return;
        }
        URL url = option == null ? null : ProfileBanners.class.getResource(option.resource());
        if (url == null) {
            region.setBackground(null);
            return;
        }
        // Decode at display size: the source banners are 4K and decoding them
        // full size is what made the profile modal feel slow.
        Image image = new Image(url.toExternalForm(), 1400, 0, true, true);
        BackgroundSize cover = new BackgroundSize(1, 1, true, true, false, true);
        region.setBackground(new Background(new BackgroundImage(image,
                BackgroundRepeat.NO_REPEAT, BackgroundRepeat.NO_REPEAT,
                BackgroundPosition.CENTER, cover)));
    }

    /** Decoded thumbnail for the banner picker, or null when the file is missing. */
    public static Image image(Option option, double width) {
        URL url = option == null ? null : ProfileBanners.class.getResource(option.resource());
        return url == null ? null : new Image(url.toExternalForm(), width, 0, true, true);
    }
}
