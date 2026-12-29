package MainApp.api;

import MainApp.util.Normalization;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Client for the public iTunes Search API. It supplies structured song
 * metadata (artist id, genre, album, release date, artwork, preview URL) that
 * Genius does not expose. No API key is required.
 */
public final class ItunesClient {

    private static final String SEARCH =
            "https://itunes.apple.com/search?term=%s&entity=song&limit=%d&media=music";
    private static final String LOOKUP_TRACK =
            "https://itunes.apple.com/lookup?id=%d&entity=song";
    private static final String LOOKUP_IDS =
            "https://itunes.apple.com/lookup?id=%s&entity=song&limit=%d";

    private ItunesClient() {
    }

    public static List<ItunesTrack> searchSongs(String term, int limit) throws IOException {
        if (term == null || term.isBlank()) {
            return List.of();
        }
        int count = Math.max(1, Math.min(limit, 50));
        String url = SEARCH.formatted(encode(term.trim()), count);
        JsonNode root = ApiClient.getJson("itunes", url, Map.of());
        return tracks(root);
    }

    /** Looks up one iTunes track id, or null when it is not available. */
    public static ItunesTrack lookupTrack(long trackId) throws IOException {
        if (trackId <= 0) {
            return null;
        }
        JsonNode root = ApiClient.getJson("itunes", LOOKUP_TRACK.formatted(trackId), Map.of());
        List<ItunesTrack> rows = tracks(root);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * One batch lookup for several artist ids, matching the live-search guide
     * ({@code lookup?id=ID1,ID2,ID3&entity=song&limit=5}).
     */
    public static List<ItunesTrack> lookupArtistSongs(List<Long> artistIds, int limit)
            throws IOException {
        if (artistIds == null || artistIds.isEmpty()) {
            return List.of();
        }
        StringBuilder ids = new StringBuilder();
        int added = 0;
        for (Long id : artistIds) {
            if (id == null || id <= 0) {
                continue;
            }
            if (added > 0) {
                ids.append(',');
            }
            ids.append(id);
            if (++added >= 3) {
                break;
            }
        }
        if (added == 0) {
            return List.of();
        }
        int count = Math.max(1, Math.min(limit, 50));
        String url = LOOKUP_IDS.formatted(ids, count);
        JsonNode root = ApiClient.getJson("itunes", url, Map.of());
        return tracks(root);
    }

    /**
     * Finds the iTunes track that most reliably matches a Genius song. Both a
     * title and an artist signal are required so different songs with similar
     * titles are not merged by accident.
     */
    public static ItunesTrack findBestMatch(String title, String artist, int limit)
            throws IOException {
        if (title == null || title.isBlank()) {
            return null;
        }
        String term = ((artist == null ? "" : artist.trim()) + " " + title.trim()).trim();
        List<ItunesTrack> results = searchSongs(term, limit);
        String wantedTitle = Normalization.normalizeTitle(title);
        String wantedArtist = Normalization.normalizeName(artist);
        ItunesTrack best = null;
        int bestScore = -1;
        for (ItunesTrack row : results) {
            String rowTitle = Normalization.normalizeTitle(row.trackName());
            if (rowTitle.isEmpty()) {
                continue;
            }
            int titleScore = 0;
            if (rowTitle.equals(wantedTitle)) {
                titleScore = 4;
            } else if (wantedTitle.contains(rowTitle) || rowTitle.contains(wantedTitle)) {
                titleScore = 2;
            }
            if (titleScore == 0) {
                continue;
            }
            int artistScore = 0;
            if (!wantedArtist.isEmpty()) {
                String rowArtist = Normalization.normalizeName(row.artistName());
                if (rowArtist.equals(wantedArtist)) {
                    artistScore = 2;
                } else if (!rowArtist.isEmpty()
                        && (rowArtist.contains(wantedArtist) || wantedArtist.contains(rowArtist))) {
                    artistScore = 1;
                }
            } else {
                artistScore = 1;
            }
            if (artistScore == 0) {
                continue;
            }
            int score = titleScore + artistScore;
            if (score > bestScore) {
                bestScore = score;
                best = row;
            }
        }
        return best;
    }

    static List<ItunesTrack> tracks(JsonNode root) {
        List<ItunesTrack> out = new ArrayList<>();
        if (root == null) {
            return out;
        }
        JsonNode results = root.path("results");
        if (!results.isArray()) {
            return out;
        }
        for (JsonNode row : results) {
            long trackId = row.path("trackId").asLong(0);
            String trackName = text(row, "trackName");
            if (trackId <= 0 || trackName.isBlank()) {
                continue;
            }
            out.add(new ItunesTrack(
                    trackId,
                    trackName,
                    text(row, "artistName"),
                    text(row, "collectionName"),
                    text(row, "primaryGenreName"),
                    text(row, "releaseDate"),
                    text(row, "artworkUrl100"),
                    text(row, "previewUrl"),
                    row.path("artistId").asLong(0),
                    text(row, "country")));
        }
        return out;
    }

    private static String text(JsonNode row, String field) {
        JsonNode node = row.path(field);
        return node.isMissingNode() || node.isNull() ? "" : node.asText("").trim();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
