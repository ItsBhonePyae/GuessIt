package MainApp.wikidata;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * One Wikidata item returned by a celebrity search, with its display name,
 * short description and optional Commons poster file (property P18).
 */
public record WikidataCelebrity(String id, String name, String description, String posterFile) {

    public boolean hasPoster() {
        return posterFile != null && !posterFile.isBlank();
    }

    /** A width-scaled Commons image URL (Special:FilePath follows to the thumbnail). */
    public String posterUrl(int width) {
        if (!hasPoster()) {
            return null;
        }
        String file = URLEncoder.encode(posterFile.trim(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return "https://commons.wikimedia.org/wiki/Special:FilePath/" + file
                + "?width=" + Math.max(1, width);
    }

    /** Subtitle shown under the name in the result list and selection card. */
    public String metaLine() {
        if (description != null && !description.isBlank()) {
            return description.trim();
        }
        return id == null || id.isBlank() ? "Wikidata match" : "Wikidata " + id;
    }
}
