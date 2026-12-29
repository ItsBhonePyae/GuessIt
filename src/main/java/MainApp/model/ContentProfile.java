package MainApp.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Stored attributes of one content row used by enrichment helpers:
 * its genres and its tags grouped by category. Plain data, no JDBC types.
 */
public record ContentProfile(int contentId, String contentType, String title,
                             Integer releaseYear, Set<String> genres,
                             Map<String, Set<String>> tags) {

    public ContentProfile {
        genres = genres == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(genres));
        Map<String, Set<String>> copy = new LinkedHashMap<>();
        if (tags != null) {
            for (Map.Entry<String, Set<String>> entry : tags.entrySet()) {
                copy.put(entry.getKey(), Collections.unmodifiableSet(
                        new LinkedHashSet<>(entry.getValue())));
            }
        }
        tags = Collections.unmodifiableMap(copy);
    }

    public Set<String> tags(String category) {
        return tags.getOrDefault(category, Set.of());
    }

    /** Tags in one category whose value starts with the given prefix. */
    public Set<String> tagsWithPrefix(String category, String prefix) {
        Set<String> out = new LinkedHashSet<>();
        for (String tag : tags(category)) {
            if (tag != null && tag.startsWith(prefix)) {
                out.add(tag);
            }
        }
        return out;
    }

    public Set<String> tagsWithPrefix(String prefix) {
        Set<String> out = new LinkedHashSet<>();
        for (Set<String> values : tags.values()) {
            for (String tag : values) {
                if (tag != null && tag.startsWith(prefix)) {
                    out.add(tag);
                }
            }
        }
        return out;
    }
}
