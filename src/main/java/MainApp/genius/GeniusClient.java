package MainApp.genius;

import MainApp.api.ApiClient;
import MainApp.tmdb.MiniJson;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small client for the Genius API song search.
 * Requires a Client Access Token sent as a Bearer header.
 */
public final class GeniusClient {

    private static final String API = "https://api.genius.com";

    private GeniusClient() {
    }

    public static boolean configured() {
        return GeniusConfig.configured();
    }

    /** Searches Genius for songs matching a title, artist, or free-text query. */
    public static List<GeniusSong> search(String query) throws IOException {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String url = API + "/search?q=" + encode(query.trim());
        Map<String, Object> root = MiniJson.object(fetch(url));
        checkMeta(root, "Song search failed");

        Map<String, Object> response = asMap(root.get("response"));
        List<Object> hits = asList(response.get("hits"));
        Map<Long, GeniusSong> unique = new LinkedHashMap<>();
        for (Object rawHit : hits) {
            Map<String, Object> hit = asMap(rawHit);
            String type = text(hit.get("type"));
            if (!type.isBlank() && !"song".equalsIgnoreCase(type)) {
                continue;
            }
            GeniusSong song = song(asMap(hit.get("result")));
            if (song != null && song.id() > 0) {
                unique.putIfAbsent(song.id(), song);
            }
        }
        return new ArrayList<>(unique.values());
    }

    /** Fetches full song details (album and description) for one search result. */
    public static GeniusSong details(long songId) throws IOException {
        String url = API + "/songs/" + songId;
        Map<String, Object> root = MiniJson.object(fetch(url));
        checkMeta(root, "Song details failed");
        Map<String, Object> response = asMap(root.get("response"));
        GeniusSong song = song(asMap(response.get("song")));
        if (song == null) {
            throw new IOException("Song details were missing.");
        }
        return song;
    }

    private static void checkMeta(Map<String, Object> root, String errorPrefix) throws IOException {
        Map<String, Object> meta = asMap(root.get("meta"));
        long status = longValue(meta.get("status"));
        if (status > 100 && status != 200) {
            String detail = text(meta.get("message"));
            if (detail.isBlank()) {
                detail = text(meta.get("error_message"));
            }
            throw new IOException(errorPrefix + (detail.isBlank() ? "." : ": " + detail));
        }
    }

    private static GeniusSong song(Map<String, Object> row) {
        String title = text(row.get("title"));
        if (title.isBlank()) {
            title = text(row.get("title_with_featured"));
        }
        if (title.isBlank()) {
            return null;
        }

        Map<String, Object> primaryArtist = asMap(row.get("primary_artist"));
        String artist = text(row.get("artist_names"));
        if (artist.isBlank()) {
            artist = text(primaryArtist.get("name"));
        }

        String album = text(asMap(row.get("album")).get("name"));
        String releaseDate = text(row.get("release_date_for_display"));
        if (releaseDate.isBlank()) {
            releaseDate = text(row.get("release_date"));
        }
        if (releaseDate.isBlank()) {
            Map<String, Object> components = asMap(row.get("release_date_components"));
            releaseDate = text(components.get("year"));
        }

        String artUrl = text(row.get("song_art_image_thumbnail_url"));
        if (artUrl.isBlank()) {
            artUrl = text(row.get("song_art_image_url"));
        }
        if (artUrl.isBlank()) {
            artUrl = text(row.get("header_image_url"));
        }
        if (artUrl.isBlank()) {
            artUrl = text(primaryArtist.get("image_url"));
        }

        String description = text(row.get("description_preview"));
        if (description.isBlank()) {
            Map<String, Object> descriptionObject = asMap(row.get("description"));
            description = text(descriptionObject.get("plain"));
            if (description.isBlank()) {
                description = domText(descriptionObject.get("dom")).trim();
            }
        }

        List<String> featuredArtists = new ArrayList<>();
        for (Object rawFeatured : asList(row.get("featured_artists"))) {
            String name = text(asMap(rawFeatured).get("name"));
            if (!name.isBlank() && !featuredArtists.contains(name)) {
                featuredArtists.add(name);
            }
        }

        return new GeniusSong(
                longValue(row.get("id")),
                title,
                artist,
                album,
                releaseDate,
                artUrl,
                text(row.get("url")),
                description,
                featuredArtists);
    }

    /** Extracts readable text from Genius' description DOM tree. */
    private static String domText(Object node) {
        if (node == null) {
            return "";
        }
        if (node instanceof String value) {
            return value;
        }
        if (node instanceof List<?> list) {
            StringBuilder out = new StringBuilder();
            for (Object item : list) {
                out.append(domText(item));
            }
            return out.toString();
        }
        if (node instanceof Map<?, ?> map) {
            Object tag = map.get("tag");
            if ("br".equals(tag)) {
                return "\n";
            }
            if ("script".equals(tag) || "style".equals(tag)) {
                return "";
            }
            String children = domText(map.get("children"));
            if ("p".equals(tag) || "div".equals(tag)) {
                return children + "\n\n";
            }
            return children;
        }
        return "";
    }

    private static String fetch(String url) throws IOException {
        if (!GeniusConfig.configured()) {
            throw new IOException("Song search is not set up (missing API key). "
                    + "Add the song search key to .env or set it in the environment.");
        }
        return ApiClient.get("genius", url, Map.of(
                "Authorization", "Bearer " + GeniusConfig.apiKey(),
                "User-Agent", "GuessIt/1.0"));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> raw) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) raw;
            return map;
        }
        return Map.of();
    }

    private static List<Object> asList(Object value) {
        if (value instanceof List<?> raw) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) raw;
            return list;
        }
        return List.of();
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(text(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
