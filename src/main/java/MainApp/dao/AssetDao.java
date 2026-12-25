package MainApp.dao;

import MainApp.admin.dao.ContentSchema;
import MainApp.util.DBUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Database access for the asset management screen.
 *
 * <p>Only this class talks to JDBC for the content / scene / hint / genre
 * tables. Controllers call these methods and never build SQL themselves.</p>
 */
public final class AssetDao {

    private AssetDao() {
    }

    // ------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------

    public static List<AssetRow> listAssets() throws SQLException {
        String sql = """
                SELECT c.content_id,
                       c.content_type,
                       c.title,
                       c.category,
                       c.is_active,
                       c.created_at,
                       (SELECT h.hint_text
                          FROM hint h
                         WHERE h.content_id = c.content_id
                         ORDER BY h.hint_order, h.hint_id
                         LIMIT 1) AS hint,
                       (SELECT GROUP_CONCAT(s.difficulty_level ORDER BY s.scene_id SEPARATOR ',')
                          FROM scene s
                         WHERE s.content_id = c.content_id) AS difficulties,
                       (SELECT COALESCE(SUM(s.duration_seconds), 0)
                          FROM scene s
                         WHERE s.content_id = c.content_id) AS total_duration
                  FROM content c
                 ORDER BY c.created_at DESC, c.content_id DESC
                """;

        List<AssetRow> rows = new ArrayList<>();
        try (Connection connection = DBUtil.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                int contentId = rs.getInt("content_id");
                String contentType = rs.getString("content_type");
                boolean active = rs.getInt("is_active") == 1;
                BigDecimal total = rs.getBigDecimal("total_duration");

                rows.add(new AssetRow(
                        contentId,
                        "movie".equalsIgnoreCase(contentType) ? "Movie" : "Song",
                        rs.getString("title"),
                        titleCase(rs.getString("category")),
                        valueOrDash(rs.getString("hint")),
                        formatDifficulties(rs.getString("difficulties")),
                        formatDuration(total),
                        active ? "Active" : "Inactive",
                        active,
                        toLocalDateTime(rs.getTimestamp("created_at"))));
            }
        }
        return rows;
    }

    public static List<String> listGenres() throws SQLException {
        List<String> genres = new ArrayList<>();
        String sql = "SELECT genre_name FROM genre WHERE genre_name IS NOT NULL ORDER BY genre_name";
        try (Connection connection = DBUtil.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                genres.add(rs.getString(1));
            }
        }
        return genres;
    }

    public static int firstUserId() throws SQLException {
        try (Connection connection = DBUtil.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT user_id FROM user_tbl ORDER BY user_id LIMIT 1");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** True when a content row of this type already has the given TMDB id. */
    public static boolean contentExists(String contentType, int tmdbId) throws SQLException {
        if (tmdbId <= 0) {
            return false;
        }
        try (Connection connection = DBUtil.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM content WHERE content_type = ? AND tmdb_id = ? LIMIT 1")) {
            statement.setString(1, contentType);
            statement.setInt(2, tmdbId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    // ------------------------------------------------------------------
    // Write
    // ------------------------------------------------------------------

    /**
     * Inserts the content row, its scenes, hints and genre link in one
     * transaction. Returns the generated content id.
     */
    public static int insertAsset(NewAsset asset) throws SQLException {
        try (Connection connection = DBUtil.getConnection()) {
            connection.setAutoCommit(false);
            try {
                int contentId = insertContent(connection, asset);
                insertScenes(connection, contentId, asset.scenes());
                insertHints(connection, contentId, asset.hints());
                if (asset.genres() != null) {
                    for (String genre : asset.genres()) {
                        linkGenre(connection, contentId, asset.contentType(), genre);
                    }
                }
                connection.commit();
                return contentId;
            } catch (SQLException | RuntimeException ex) {
                connection.rollback();
                throw ex;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    /**
     * Deletes the content and its child rows. Returns the stored scene file
     * paths so the caller can remove the copied media folder.
     */
    public static List<String> deleteAsset(int contentId) throws SQLException {
        List<String> filePaths = new ArrayList<>();
        try (Connection connection = DBUtil.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT file_path FROM scene WHERE content_id = ?")) {
                statement.setInt(1, contentId);
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        filePaths.add(rs.getString(1));
                    }
                }
            }

            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM content_genre WHERE content_id = ?")) {
                    statement.setInt(1, contentId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM hint WHERE content_id = ?")) {
                    statement.setInt(1, contentId);
                    statement.executeUpdate();
                }
                // scene rows cascade from content.
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM content WHERE content_id = ?")) {
                    statement.setInt(1, contentId);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            } finally {
                connection.setAutoCommit(true);
            }
        }
        return filePaths;
    }

    private static int insertContent(Connection connection, NewAsset asset) throws SQLException {
        ContentSchema.ensure(connection);
        String sql = """
                INSERT INTO content
                    (content_type, title, category, is_active, created_by,
                     poster_file, tmdb_id, release_year, overview, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                """;
        try (PreparedStatement statement = connection.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, asset.contentType());
            statement.setString(2, asset.title());
            statement.setString(3, asset.category());
            statement.setInt(4, asset.active() ? 1 : 0);

            int userId = firstUserId(connection);
            if (userId > 0) {
                statement.setInt(5, userId);
            } else {
                statement.setNull(5, Types.INTEGER);
            }

            if (asset.posterFile() == null || asset.posterFile().isBlank()) {
                statement.setNull(6, Types.VARCHAR);
            } else {
                statement.setString(6, asset.posterFile());
            }
            if (asset.tmdbId() > 0) {
                statement.setInt(7, asset.tmdbId());
            } else {
                statement.setNull(7, Types.INTEGER);
            }
            if (asset.releaseYear() > 0) {
                statement.setInt(8, asset.releaseYear());
            } else {
                statement.setNull(8, Types.SMALLINT);
            }
            if (asset.overview() == null || asset.overview().isBlank()) {
                statement.setNull(9, Types.LONGVARCHAR);
            } else {
                statement.setString(9, asset.overview());
            }

            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        throw new SQLException("The content row was inserted but no id was returned.");
    }

    private static int firstUserId(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT user_id FROM user_tbl ORDER BY user_id LIMIT 1");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static void insertScenes(Connection connection, int contentId,
                                     List<SceneInput> scenes) throws SQLException {
        String sql = """
                INSERT INTO scene
                    (content_id, difficulty_level, file_path, duration_seconds, is_active, created_at)
                VALUES (?, ?, ?, ?, 1, NOW())
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (SceneInput scene : scenes) {
                statement.setInt(1, contentId);
                statement.setInt(2, scene.difficulty());
                statement.setString(3, scene.filePath());
                if (scene.durationSeconds() != null && scene.durationSeconds() > 0) {
                    BigDecimal duration = BigDecimal.valueOf(scene.durationSeconds())
                            .setScale(1, RoundingMode.HALF_UP);
                    // decimal(4,1) cannot hold 1000 or more.
                    if (duration.compareTo(BigDecimal.valueOf(999.9)) > 0) {
                        duration = BigDecimal.valueOf(999.9);
                    }
                    statement.setBigDecimal(4, duration);
                } else {
                    statement.setNull(4, Types.DECIMAL);
                }
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void insertHints(Connection connection, int contentId,
                                    List<String> hints) throws SQLException {
        if (hints == null || hints.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO hint (content_id, hint_order, hint_text, created_at) "
                + "VALUES (?, ?, ?, NOW())";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int order = 1;
            for (String hint : hints) {
                if (hint == null || hint.isBlank()) {
                    continue;
                }
                statement.setInt(1, contentId);
                statement.setInt(2, order++);
                statement.setString(3, hint.trim());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void linkGenre(Connection connection, int contentId,
                                  String contentType, String genre) throws SQLException {
        if (genre == null || genre.isBlank()) {
            return;
        }
        String name = genre.trim();
        // genre_name is unique, so an existing name is reused.
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT IGNORE INTO genre (content_type, genre_name) VALUES (?, ?)")) {
            statement.setString(1, contentType);
            statement.setString(2, name);
            statement.executeUpdate();
        }

        int genreId = 0;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT genre_id FROM genre WHERE genre_name = ? LIMIT 1")) {
            statement.setString(1, name);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    genreId = rs.getInt(1);
                }
            }
        }

        if (genreId > 0) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT IGNORE INTO content_genre (content_id, genre_id) VALUES (?, ?)")) {
                statement.setInt(1, contentId);
                statement.setInt(2, genreId);
                statement.executeUpdate();
            }
        }
    }

    // ------------------------------------------------------------------
    // Formatting helpers
    // ------------------------------------------------------------------

    private static LocalDateTime toLocalDateTime(java.sql.Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private static String formatDifficulties(String csv) {
        if (csv == null || csv.isBlank()) {
            return "—";
        }
        String[] parts = csv.split(",");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (builder.length() > 0) {
                builder.append(" · ");
            }
            builder.append(part.trim());
        }
        return builder.toString();
    }

    private static String formatDuration(BigDecimal seconds) {
        if (seconds == null || seconds.doubleValue() <= 0) {
            return "—";
        }
        long total = Math.round(seconds.doubleValue());
        long minutes = total / 60;
        long remainder = total % 60;
        return minutes + ":" + String.format("%02d", remainder);
    }

    private static String valueOrDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static String titleCase(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String lower = value.toLowerCase();
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    // ------------------------------------------------------------------
    // Input records
    // ------------------------------------------------------------------

    public record SceneInput(String filePath, int difficulty, Double durationSeconds) {
    }

    public record NewAsset(String contentType, String title, String category,
                           boolean active, List<String> genres, List<String> hints,
                           List<SceneInput> scenes, String posterFile, int tmdbId,
                           int releaseYear, String overview) {

        /** Manual entry: no TMDB data attached. */
        public NewAsset(String contentType, String title, String category, boolean active,
                        List<String> genres, List<String> hints, List<SceneInput> scenes) {
            this(contentType, title, category, active, genres, hints, scenes, null, 0, 0, null);
        }
    }
}
