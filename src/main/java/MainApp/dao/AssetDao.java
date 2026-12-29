package MainApp.dao;

import MainApp.admin.dao.ContentSchema;
import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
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

    /**
     * Inserts the content row, its scenes, hints and genre link in one
     * transaction. Returns the generated content id.
     */
    public static int insertAsset(NewAsset asset) throws SQLException {
        try (Connection connection = DBUtil.getConnection()) {
            // Run enrichment migrations before opening the short write transaction.
            EnrichmentSchema.ensure(connection);
            connection.setAutoCommit(false);
            try {
                int contentId = insertContent(connection, asset);
                if (asset.active() && AssetTypes.EASTER_EGG.equals(
                        AssetTypes.normalize(asset.contentType()))) {
                    EasterEggDao.deactivateOthers(connection, contentId);
                }
                insertScenes(connection, contentId, asset.scenes());
                insertHints(connection, contentId, asset.hints());
                QuestionCacheDao.replaceManualDistractors(
                        connection, contentId, asset.manualDistractors());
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
        // genre is unique on (content_type, genre_name), so an existing pair is reused.
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT IGNORE INTO genre (content_type, genre_name) VALUES (?, ?)")) {
            statement.setString(1, contentType);
            statement.setString(2, name);
            statement.executeUpdate();
        }

        int genreId = 0;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT genre_id FROM genre WHERE content_type = ? AND genre_name = ? "
                        + "ORDER BY genre_id LIMIT 1")) {
            statement.setString(1, contentType);
            statement.setString(2, name);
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
    // Input records
    // ------------------------------------------------------------------

    public record SceneInput(String filePath, int difficulty, Double durationSeconds) {
    }

    public record NewAsset(String contentType, String title, String category,
                           boolean active, List<String> genres, List<String> hints,
                           List<SceneInput> scenes, String posterFile, int tmdbId,
                           int releaseYear, String overview,
                           List<String> manualDistractors) {
        public NewAsset {
            manualDistractors = manualDistractors == null
                    ? List.of() : List.copyOf(manualDistractors);
        }
    }
}
