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
    /**
     * Decoded banner artwork, keyed by source + width. The bundled originals
     * are 4K (one JPEG is 12 MB), so the picker/profile use the pre-scaled
     * thumbnails and big previews and keep them cached across opens.
     */
    private static final java.util.Map<String, Image> IMAGE_CACHE =
            java.util.Collections.synchronizedMap(
                    new java.util.LinkedHashMap<>(16, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(java.util.Map.Entry<String, Image> eldest) {
                            return size() > 24;
                        }
                    });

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
        // Use the 1400px preview instead of decoding the 4K source; cached so
        // reopening the profile does not decode or allocate again.
        Image image = image(option, 1400, "banners");
        if (image == null) {
            region.setBackground(null);
            return;
        }
        BackgroundSize cover = new BackgroundSize(1, 1, true, true, false, true);
        region.setBackground(new Background(new BackgroundImage(image,
                BackgroundRepeat.NO_REPEAT, BackgroundRepeat.NO_REPEAT,
                BackgroundPosition.CENTER, cover)));
    }

    /** Decoded thumbnail for the banner picker, or null when the file is missing. */
    public static Image image(Option option, double width) {
        return image(option, width, "thumbs");
    }

    private static Image image(Option option, double width, String folder) {
        if (option == null) {
            return null;
        }
        int target = (int) Math.max(1, Math.round(width));
        String key = option.id() + "@" + folder + "@" + target;
        Image cached = IMAGE_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        URL url = ProfileBanners.class.getResource(derived(option.resource(), folder));
        if (url == null) {
            url = ProfileBanners.class.getResource(option.resource());
        }
        if (url == null) {
            return null;
        }
        Image image = new Image(url.toExternalForm(), target, 0, true, true);
        if (image.getWidth() <= 0) {
            return null;
        }
        Image previous = IMAGE_CACHE.putIfAbsent(key, image);
        return previous != null ? previous : image;
    }

    /** /assets/menu posters/name.ext -> /assets/menu posters/folder/name.jpg */
    private static String derived(String resource, String folder) {
        if (resource == null) {
            return "";
        }
        int slash = resource.lastIndexOf('/');
        String name = slash >= 0 ? resource.substring(slash + 1) : resource;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        String dir = slash >= 0 ? resource.substring(0, slash + 1) : "/assets/menu posters/";
        return dir + folder + "/" + name + ".jpg";
    }
}
