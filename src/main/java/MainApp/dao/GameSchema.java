package MainApp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * One-time structural updates for match sessions and resumable matches, so an
 * existing database keeps working without a manual migration:
 *
 * <pre>
 * game_match.genre_id          dropped (a match can cover many genres)
 * game_match.resume_state      serialized progress of an unfinished match
 * game_match.content_type      widened to include celebrity and daily challenge rounds
 * user_session.session_type    'remember_me' or 'match'
 * game_round.cache_id          shared question_cache row served to the round
 * </pre>
 */
public final class GameSchema {

    private static volatile boolean ready;

    private GameSchema() {
    }

    public static void ensure(Connection connection) throws SQLException {
        if (ready) {
            return;
        }
        synchronized (GameSchema.class) {
            if (ready) {
                return;
            }
            dropGenreColumn(connection);
            addColumn(connection, "game_match", "resume_state", "TEXT NULL");
            addColumn(connection, "user_session", "session_type",
                    "ENUM('remember_me','match') NOT NULL DEFAULT 'remember_me'");
            addColumn(connection, "game_round", "cache_id", "BIGINT NULL DEFAULT NULL");
            addColumn(connection, "game_round", "presented_order", "VARCHAR(32) NULL DEFAULT NULL");
            widenMatchContentType(connection);
            ready = true;
        }
    }

    /** Removes the old genre link (and its foreign key) from game_match. */
    private static void dropGenreColumn(Connection connection) throws SQLException {
        if (!columnExists(connection, "game_match", "genre_id")) {
            return;
        }
        String foreignKey = null;
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'game_match' "
                        + "AND COLUMN_NAME = 'genre_id' AND REFERENCED_TABLE_NAME IS NOT NULL")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    foreignKey = rs.getString(1);
                }
            }
        }
        if (foreignKey != null) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "ALTER TABLE game_match DROP FOREIGN KEY `" + foreignKey + "`")) {
                ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "ALTER TABLE game_match DROP COLUMN genre_id")) {
            ps.executeUpdate();
        }
    }

    private static void addColumn(Connection connection, String table, String column,
                                  String definition) throws SQLException {
        if (columnExists(connection, table, column)) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition)) {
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

    /** Allows celebrity and daily challenge matches in the content_type enum. */
    private static void widenMatchContentType(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COLUMN_TYPE FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'game_match' "
                        + "AND COLUMN_NAME = 'content_type'");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String type = rs.getString(1);
                if (type != null) {
                    String lower = type.toLowerCase();
                    if (lower.contains("celebrity") && lower.contains("daily")) {
                        return;
                    }
                }
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "ALTER TABLE game_match MODIFY COLUMN content_type "
                        + "ENUM('movie','song','celebrity','daily') NOT NULL")) {
            ps.executeUpdate();
        }
    }}
