package MainApp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Adds the daily streak columns to {@code user_tbl} once, at first use, so
 * existing databases keep working without a manual migration:
 *
 * <pre>
 * daily_streak        int   current consecutive days with a finished match
 * daily_best_streak   int   best daily streak ever reached
 * streak_start_date   date  first day of the current streak
 * streak_last_date    date  last day a match was finished
 * </pre>
 */
public final class StreakSchema {

    private static volatile boolean ready;

    private StreakSchema() {
    }

    public static void ensure(Connection connection) throws SQLException {
        if (ready) {
            return;
        }
        synchronized (StreakSchema.class) {
            if (ready) {
                return;
            }
            addColumn(connection, "daily_streak", "INT NOT NULL DEFAULT 0");
            addColumn(connection, "daily_best_streak", "INT NOT NULL DEFAULT 0");
            addColumn(connection, "streak_start_date", "DATE NULL DEFAULT NULL");
            addColumn(connection, "streak_last_date", "DATE NULL DEFAULT NULL");
            ready = true;
        }
    }

    private static void addColumn(Connection connection, String column, String definition)
            throws SQLException {
        if (columnExists(connection, "user_tbl", column)) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "ALTER TABLE user_tbl ADD COLUMN " + column + " " + definition)) {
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
