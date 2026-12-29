package MainApp.dao;

import MainApp.model.ContentInfo;
import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;
import MainApp.util.Normalization;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Content-row queries used by enrichment and live question building.
 * Existing gameplay DAOs are left untouched except for the eligibility filter.
 */
public final class EnrichmentContentDao {

    private EnrichmentContentDao() {
    }

    public record NewContent(String contentType, String title, String category,
                             boolean active, boolean questionEligible,
                             String posterFile, int tmdbId, Integer releaseYear,
                             String overview) {
    }

    /** Ordered hint texts stored with a content row. */
    public static List<String> loadHints(int contentId) throws SQLException {
        List<String> hints = new ArrayList<>();
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT hint_text FROM hint WHERE content_id = ? "
                            + "ORDER BY hint_order, hint_id")) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String text = rs.getString(1);
                        if (text != null && !text.isBlank()) {
                            hints.add(text.trim());
                        }
                    }
                }
            }
        }
        return hints;
    }

    public static ContentInfo findInfo(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return findInfo(c, contentId);
        }
    }

    public static ContentInfo findInfo(Connection c, int contentId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT content_id, content_type, title, category, is_active,
                       is_question_eligible, release_year, poster_file, overview,
                       COALESCE(tmdb_id, 0)
                  FROM content
                 WHERE content_id = ? AND deleted_at IS NULL AND cleared_at IS NULL
                """)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Object year = rs.getObject("release_year");
                return new ContentInfo(
                        rs.getInt("content_id"),
                        AssetTypes.normalize(rs.getString("content_type")),
                        rs.getString("title"),
                        rs.getString("category"),
                        rs.getInt("is_active") == 1,
                        rs.getInt("is_question_eligible") == 1,
                        year == null ? null : rs.getInt("release_year"),
                        rs.getString("poster_file"),
                        rs.getString("overview"),
                        rs.getInt(10));
            }
        }
    }

    /**
     * Active, non-deleted game content rows for the one-time enrichment
     * backfill. Rows are returned oldest first so earlier assets get priority
     * in the background queue.
     */
    public static List<ContentInfo> listActiveGameContent() throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            List<ContentInfo> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT content_id, content_type, title, category, is_active,
                           is_question_eligible, release_year, poster_file, overview,
                           COALESCE(tmdb_id, 0)
                      FROM content
                     WHERE content_type IN ('movie', 'song', 'celebrity')
                       AND is_active = 1
                       AND is_question_eligible = 1
                       AND deleted_at IS NULL AND cleared_at IS NULL
                     ORDER BY content_id
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Object year = rs.getObject("release_year");
                    out.add(new ContentInfo(
                            rs.getInt("content_id"),
                            AssetTypes.normalize(rs.getString("content_type")),
                            rs.getString("title"),
                            rs.getString("category"),
                            rs.getInt("is_active") == 1,
                            rs.getInt("is_question_eligible") == 1,
                            year == null ? null : rs.getInt("release_year"),
                            rs.getString("poster_file"),
                            rs.getString("overview"),
                            rs.getInt(10)));
                }
            }
            return out;
        }
    }

    /** Inserts a candidate-only content row (not eligible as a correct answer). */
    public static int insertCandidate(Connection c, NewContent content) throws SQLException {
        String type = AssetTypes.normalize(content.contentType());
        String sql = """
                INSERT INTO content
                    (content_type, title, category, is_active, is_question_eligible,
                     poster_file, tmdb_id, release_year, overview, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                """;
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, type);
            ps.setString(2, content.title() == null ? "" : content.title().trim());
            ps.setString(3, content.category() == null || content.category().isBlank()
                    ? "international" : content.category().trim().toLowerCase(java.util.Locale.ROOT));
            ps.setInt(4, content.active() ? 1 : 0);
            ps.setInt(5, content.questionEligible() ? 1 : 0);
            if (content.posterFile() == null || content.posterFile().isBlank()) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, content.posterFile());
            }
            if (content.tmdbId() > 0) {
                ps.setInt(7, content.tmdbId());
            } else {
                ps.setNull(7, Types.INTEGER);
            }
            if (content.releaseYear() == null || content.releaseYear() <= 0) {
                ps.setNull(8, Types.SMALLINT);
            } else {
                ps.setInt(8, content.releaseYear());
            }
            if (content.overview() == null || content.overview().isBlank()) {
                ps.setNull(9, Types.LONGVARCHAR);
            } else {
                ps.setString(9, content.overview());
            }
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        throw new SQLException("Could not insert candidate content row.");
    }

    /** Fills missing release year/overview without overwriting admin-entered data. */
    public static void fillMetadata(Connection c, int contentId, Integer releaseYear,
                                    String overview) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE content
                   SET release_year = COALESCE(release_year, ?),
                       overview = CASE
                           WHEN overview IS NULL OR overview = '' THEN ?
                           ELSE overview
                       END,
                       updated_at = updated_at
                 WHERE content_id = ?
                """)) {
            if (releaseYear == null || releaseYear <= 0) {
                ps.setNull(1, Types.SMALLINT);
            } else {
                ps.setInt(1, releaseYear);
            }
            if (overview == null || overview.isBlank()) {
                ps.setNull(2, Types.LONGVARCHAR);
            } else {
                ps.setString(2, overview);
            }
            ps.setInt(3, contentId);
            ps.executeUpdate();
        }
    }

    public static void setQuestionEligible(int contentId, boolean eligible) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            setQuestionEligible(c, contentId, eligible);
        }
    }

    public static void setQuestionEligible(Connection c, int contentId, boolean eligible)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE content SET is_question_eligible = ?, updated_at = NOW() "
                        + "WHERE content_id = ?")) {
            ps.setInt(1, eligible ? 1 : 0);
            ps.setInt(2, contentId);
            ps.executeUpdate();
        }
    }

    /** Sets the legacy single-provider {@code content.tmdb_id} when still empty. */
    public static void fillTmdbId(Connection c, int contentId, int tmdbId) throws SQLException {
        if (tmdbId <= 0) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE content SET tmdb_id = COALESCE(tmdb_id, ?) WHERE content_id = ?")) {
            ps.setInt(1, tmdbId);
            ps.setInt(2, contentId);
            ps.executeUpdate();
        }
    }

    /** Finds a movie with the same normalized title and release year, if unique. */
    public static Integer findDuplicateMovie(Connection c, String title, Integer releaseYear)
            throws SQLException {
        if (releaseYear == null || releaseYear <= 0) {
            return null;
        }
        String wanted = Normalization.normalizeTitle(title);
        if (wanted.isEmpty()) {
            return null;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT content_id, title, release_year
                  FROM content
                 WHERE content_type = 'movie'
                   AND deleted_at IS NULL AND cleared_at IS NULL
                """)) {
            List<Integer> matches = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int year = rs.getInt("release_year");
                    if (!rs.wasNull() && year == releaseYear
                            && wanted.equals(Normalization.normalizeTitle(rs.getString("title")))) {
                        matches.add(rs.getInt("content_id"));
                    }
                }
            }
            return matches.size() == 1 ? matches.get(0) : null;
        }
    }

    /** Finds a song with the same normalized title and tag artist, if unique. */
    public static Integer findDuplicateSong(Connection c, String title, String artist)
            throws SQLException {
        String wantedTitle = Normalization.normalizeTitle(title);
        String wantedArtist = Normalization.normalizeName(artist);
        if (wantedTitle.isEmpty() || wantedArtist.isEmpty()) {
            return null;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT c.content_id, c.title
                  FROM content c
                 WHERE c.content_type = 'song'
                   AND c.deleted_at IS NULL AND c.cleared_at IS NULL
                """)) {
            List<Integer> matches = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (!wantedTitle.equals(Normalization.normalizeTitle(rs.getString("title")))) {
                        continue;
                    }
                    int id = rs.getInt("content_id");
                    if (hasArtistTag(c, id, wantedArtist)) {
                        matches.add(id);
                    }
                }
            }
            return matches.size() == 1 ? matches.get(0) : null;
        }
    }

    private static boolean hasArtistTag(Connection c, int contentId, String wantedArtist)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT t.tag_name
                  FROM content_tag_map m
                  JOIN content_tag t ON t.tag_id = m.tag_id
                 WHERE m.content_id = ? AND t.tag_category = 'characteristic'
                   AND t.tag_name LIKE 'Artist:%'
                """)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String raw = rs.getString(1);
                    if (raw == null) {
                        continue;
                    }
                    String value = raw.substring(raw.indexOf(':') + 1).trim();
                    for (String part : value.split("\\s*(?:,|&|\\bfeat\\.?\\b|\\bfeaturing\\b|\\bwith\\b)\\s*",
                            -1)) {
                        if (wantedArtist.equals(Normalization.normalizeName(part))) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public static void linkGenres(Connection c, int contentId, String contentType,
                                  Collection<String> genres) throws SQLException {
        if (genres == null) {
            return;
        }
        for (String genre : genres) {
            linkGenre(c, contentId, contentType, genre);
        }
    }

    public static void linkGenre(Connection c, int contentId, String contentType, String genre)
            throws SQLException {
        String type = AssetTypes.normalize(contentType);
        if (!AssetTypes.MOVIE.equals(type) && !AssetTypes.SONG.equals(type)) {
            return;
        }
        if (genre == null || genre.isBlank()) {
            return;
        }
        String name = Normalization.truncate(genre, 100);
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO genre (content_type, genre_name) VALUES (?, ?)")) {
            ps.setString(1, type);
            ps.setString(2, name);
            ps.executeUpdate();
        }
        int genreId = 0;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT genre_id FROM genre
                 WHERE content_type = ? AND genre_name = ?
                 ORDER BY genre_id LIMIT 1
                """)) {
            ps.setString(1, type);
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    genreId = rs.getInt(1);
                }
            }
        }
        if (genreId > 0) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO content_genre (content_id, genre_id) VALUES (?, ?)")) {
                ps.setInt(1, contentId);
                ps.setInt(2, genreId);
                ps.executeUpdate();
            }
        }
    }
}
