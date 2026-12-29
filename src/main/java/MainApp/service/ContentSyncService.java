package MainApp.service;

import MainApp.api.ApiClient;
import MainApp.dao.EnrichmentSchema;
import MainApp.question.Candidate;
import MainApp.question.FeatureKeys;
import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;
import MainApp.util.Normalization;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Refreshes the correct answer's existing content row from the live provider
 * result (guide section 9). Wrong answers are never written here. The update
 * runs in its own transaction, logs old/new values to {@code admin_log} and
 * never overwrites values with empty provider data.
 */
public final class ContentSyncService {

    private ContentSyncService() {
    }

    public static void update(int contentId, Candidate answer) throws SQLException {
        if (contentId <= 0 || answer == null) {
            return;
        }
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                update(c, contentId, answer);
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static void update(Connection c, int contentId, Candidate answer)
            throws SQLException {
        String contentType;
        String storedTitle;
        Integer oldYear;
        String oldOverview;
        Integer oldTmdbId;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT content_type, title, release_year, overview, tmdb_id
                  FROM content
                 WHERE content_id = ?
                   FOR UPDATE
                """)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return;
                }
                contentType = AssetTypes.normalize(rs.getString("content_type"));
                storedTitle = safe(rs.getString("title"));
                Object year = rs.getObject("release_year");
                oldYear = year == null ? null : rs.getInt("release_year");
                oldOverview = rs.getString("overview");
                Object tmdb = rs.getObject("tmdb_id");
                oldTmdbId = tmdb == null ? null : rs.getInt("tmdb_id");
            }
        }

        Map<String, Object> changes = new LinkedHashMap<>();
        List<String> updates = new ArrayList<>();
        List<Object> updateParams = new ArrayList<>();

        int providerYear = answer.featureInt(FeatureKeys.YEAR);
        String providerOverview = answer.featureText(FeatureKeys.OVERVIEW);
        String providerDescription = answer.featureText(FeatureKeys.DESCRIPTION);
        long providerTmdb = 0;
        try {
            providerTmdb = Long.parseLong(answer.externalId().trim());
        } catch (NumberFormatException ignored) {
            // Not a numeric provider id.
        }

        Integer newYear = null;
        String newOverview = null;
        Integer newTmdbId = null;
        List<String> providerGenres = cleanGenres(answer);

        if (AssetTypes.MOVIE.equals(contentType)) {
            if (providerYear > 0 && !providerYearEquals(oldYear, providerYear)) {
                newYear = providerYear;
                updates.add("release_year = ?");
                updateParams.add(newYear);
                changes.put("release_year", change(oldYear, newYear));
            }
            if (!providerOverview.isBlank()
                    && !providerOverview.equals(safe(oldOverview))) {
                newOverview = providerOverview;
                updates.add("overview = ?");
                updateParams.add(newOverview);
                changes.put("overview", change(oldOverview, newOverview));
            }
            if ((oldTmdbId == null || oldTmdbId <= 0) && providerTmdb > 0
                    && providerTmdb <= Integer.MAX_VALUE) {
                newTmdbId = (int) providerTmdb;
                updates.add("tmdb_id = ?");
                updateParams.add(newTmdbId);
                changes.put("tmdb_id", change(oldTmdbId, newTmdbId));
            }
        } else if (AssetTypes.SONG.equals(contentType)) {
            // A reissue/compilation date can be later; only correct to an
            // earlier year or fill a missing one.
            if (providerYear > 0
                    && (oldYear == null || oldYear <= 0 || providerYear < oldYear)) {
                newYear = providerYear;
                updates.add("release_year = ?");
                updateParams.add(newYear);
                changes.put("release_year", change(oldYear, newYear));
            }
        } else if (AssetTypes.CELEBRITY.equals(contentType)) {
            if ((oldOverview == null || oldOverview.isBlank())
                    && !providerDescription.isBlank()) {
                newOverview = providerDescription;
                updates.add("overview = ?");
                updateParams.add(newOverview);
                changes.put("overview", change(oldOverview, newOverview));
            }
        } else {
            return;
        }

        boolean genreChanged = false;
        if (AssetTypes.MOVIE.equals(contentType) && !providerGenres.isEmpty()) {
            List<String> oldGenres = storedGenres(c, contentId);
            if (!genreSet(oldGenres).equals(genreSet(providerGenres))) {
                replaceMovieGenres(c, contentId, providerGenres);
                changes.put("genres", change(oldGenres, providerGenres));
                genreChanged = true;
            }
        } else if (AssetTypes.SONG.equals(contentType) && !providerGenres.isEmpty()) {
            List<String> oldGenres = storedGenres(c, contentId);
            List<String> added = addMissingSongGenres(c, contentId, oldGenres, providerGenres);
            if (!added.isEmpty()) {
                List<String> merged = new ArrayList<>(oldGenres);
                merged.addAll(added);
                changes.put("genres_added", change(oldGenres, merged));
                genreChanged = true;
            }
        }

        String providerTitle = answer.title().trim();
        boolean titleMismatch = !providerTitle.isEmpty() && !storedTitle.isEmpty()
                && !Normalization.normalizeTitle(providerTitle)
                .equals(Normalization.normalizeTitle(storedTitle));

        if (!updates.isEmpty()) {
            updates.add("updated_at = CURRENT_TIMESTAMP");
            String sql = "UPDATE content SET " + String.join(", ", updates)
                    + " WHERE content_id = ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int index = 1;
                for (Object param : updateParams) {
                    ps.setObject(index++, param);
                }
                ps.setInt(index, contentId);
                ps.executeUpdate();
            }
        } else if (genreChanged) {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE content SET updated_at = CURRENT_TIMESTAMP WHERE content_id = ?")) {
                ps.setInt(1, contentId);
                ps.executeUpdate();
            }
        }

        if (!changes.isEmpty() || titleMismatch) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("content_id", contentId);
            details.put("provider", answer.provider());
            if (!changes.isEmpty()) {
                details.put("changes", changes);
            }
            if (titleMismatch) {
                Map<String, Object> titleChange = new LinkedHashMap<>();
                titleChange.put("old", storedTitle);
                titleChange.put("provider", providerTitle);
                titleChange.put("action", "report_only");
                details.put("title_mismatch", titleChange);
            }
            logSync(c, details);
        }
    }

    private static boolean providerYearEquals(Integer oldYear, int newYear) {
        return oldYear != null && oldYear == newYear;
    }

    private static Map<String, Object> change(Object oldValue, Object newValue) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("old", oldValue);
        out.put("new", newValue);
        return out;
    }

    private static List<String> storedGenres(Connection c, int contentId) throws SQLException {
        List<String> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT g.genre_name
                  FROM content_genre cg
                  JOIN genre g ON g.genre_id = cg.genre_id
                 WHERE cg.content_id = ?
                 ORDER BY g.genre_name
                """)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = safe(rs.getString(1));
                    if (!name.isEmpty()) {
                        out.add(name);
                    }
                }
            }
        }
        return out;
    }

    private static List<String> cleanGenres(Candidate answer) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String genre : answer.featureList(FeatureKeys.GENRES)) {
            String value = safe(genre);
            if (!value.isEmpty() && seen.add(value.toLowerCase(Locale.ROOT))) {
                out.add(value);
            }
        }
        return out;
    }

    private static Set<String> genreSet(List<String> genres) {
        Set<String> out = new LinkedHashSet<>();
        for (String genre : genres) {
            String value = safe(genre).toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    private static void replaceMovieGenres(Connection c, int contentId, List<String> genres)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM content_genre WHERE content_id = ?")) {
            ps.setInt(1, contentId);
            ps.executeUpdate();
        }
        for (String genre : genres) {
            linkGenre(c, contentId, AssetTypes.MOVIE, genre);
        }
    }

    private static List<String> addMissingSongGenres(Connection c, int contentId,
                                                      List<String> oldGenres,
                                                      List<String> providerGenres)
            throws SQLException {
        Set<String> existing = genreSet(oldGenres);
        List<String> added = new ArrayList<>();
        for (String genre : providerGenres) {
            String key = genre.toLowerCase(Locale.ROOT);
            if (!existing.contains(key)) {
                linkGenre(c, contentId, AssetTypes.SONG, genre);
                existing.add(key);
                added.add(genre);
            }
        }
        return added;
    }

    private static void linkGenre(Connection c, int contentId, String contentType, String genre)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO genre (content_type, genre_name)
                VALUES (?, ?)
                ON DUPLICATE KEY UPDATE genre_id = LAST_INSERT_ID(genre_id)
                """)) {
            ps.setString(1, contentType);
            ps.setString(2, genre);
            ps.executeUpdate();
        }
        Integer genreId = null;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT genre_id FROM genre
                 WHERE content_type = ? AND genre_name = ?
                 LIMIT 1
                """)) {
            ps.setString(1, contentType);
            ps.setString(2, genre);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    genreId = rs.getInt(1);
                }
            }
        }
        if (genreId == null) {
            throw new SQLException("Could not resolve genre id for " + genre);
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT IGNORE INTO content_genre (content_id, genre_id)
                VALUES (?, ?)
                """)) {
            ps.setInt(1, contentId);
            ps.setInt(2, genreId);
            ps.executeUpdate();
        }
    }

    private static void logSync(Connection c, Map<String, Object> details) throws SQLException {
        String text;
        try {
            text = ApiClient.mapper().writeValueAsString(details);
        } catch (Exception e) {
            text = details.toString();
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO admin_log (action, entity_type, details)
                VALUES ('live_sync', 'content', ?)
                """)) {
            ps.setString(1, text);
            ps.executeUpdate();
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
