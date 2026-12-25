package MainApp.admin.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Adds the TMDB columns to {@code content} once, at first use, so existing
 * databases keep working without a manual migration:
 *
 * <pre>
 * poster_file    varchar(500)  resource path of the downloaded poster
 * tmdb_id        int           TMDB movie id (null for manual entries)
 * release_year   smallint      release year from TMDB
 * overview       text          short synopsis from TMDB
 * </pre>
 */
public final class ContentSchema {

    private static final String CONTENT_TYPE_ENUM =
            "ENUM('movie','song','celebrity','ester_egg') NOT NULL";
    private static volatile boolean ready;

    private ContentSchema() {
    }

    public static void ensure(Connection connection) throws SQLException {
        if (ready) {
            return;
        }
        synchronized (ContentSchema.class) {
            if (ready) {
                return;
            }
            addColumn(connection, "poster_file", "VARCHAR(500) NULL DEFAULT NULL");
            addColumn(connection, "tmdb_id", "INT NULL DEFAULT NULL");
            addColumn(connection, "release_year", "SMALLINT NULL DEFAULT NULL");
            addColumn(connection, "overview", "TEXT NULL");
            ensureContentTypes(connection);
            ensureSingleActiveEasterEgg(connection);
            ready = true;
        }
    }

    /** Widens the old movie/song enum so Celebrity and Easter Egg rows can be saved. */
    private static void ensureContentTypes(Connection connection) throws SQLException {
        String columnType = null;
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COLUMN_TYPE FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'content' "
                        + "AND COLUMN_NAME = 'content_type'");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                columnType = rs.getString(1);
            }
        }
        if (columnType == null) {
            return;
        }
        String lower = columnType.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("'celebrity'") && lower.contains("'ester_egg'")) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "ALTER TABLE content MODIFY COLUMN content_type " + CONTENT_TYPE_ENUM)) {
            ps.executeUpdate();
        }
    }

    /**
     * Cleans up older databases that already have several active Easter Eggs:
     * only the newest active egg is kept active, the rest are disabled.
     */
    private static void ensureSingleActiveEasterEgg(Connection connection)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE content
                   SET is_active = 0, updated_at = NOW()
                 WHERE LOWER(content_type) = 'ester_egg'
                   AND is_active = 1
                   AND content_id NOT IN (
                       SELECT keep_id FROM (
                           SELECT MAX(content_id) AS keep_id
                             FROM content
                            WHERE LOWER(content_type) = 'ester_egg'
                              AND is_active = 1
                       ) AS keeper
                   )
                """)) {
            ps.executeUpdate();
        }
    }

    private static void addColumn(Connection connection, String column, String definition)
            throws SQLException {
        if (columnExists(connection, "content", column)) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "ALTER TABLE content ADD COLUMN " + column + " " + definition)) {
            ps.executeUpdate();
        }
    }

    private static boolean columnExists(Connection connection, String table, String column)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? "
                        + "AND COLUMN_NAME = ?")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
