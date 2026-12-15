package MainApp.admin.dao;

import MainApp.util.DBUtil;
import MainApp.admin.model.AssetRow;
import MainApp.admin.model.AssetStats;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Asset (content) browsing, activation and deletion for the admin console. */
public final class AssetAdminDao {

    private static volatile boolean deletedAtReady;

    private AssetAdminDao() {
    }

    public static List<AssetRow> list(String search, String type, String status)
            throws SQLException {
        return list(search, type, status, null, null);
    }

    public static List<AssetRow> list(String search, String type, String status,
                                      LocalDate createdFrom, LocalDate createdTo)
            throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT c.content_id, c.content_type, c.title, c.category,
                       (SELECT h.hint_text FROM hint h WHERE h.content_id = c.content_id
                         ORDER BY h.hint_order, h.hint_id LIMIT 1) AS hint,
                       (SELECT GROUP_CONCAT(s.difficulty_level ORDER BY s.scene_id SEPARATOR ',')
                          FROM scene s WHERE s.content_id = c.content_id) AS difficulties,
                       (SELECT COALESCE(SUM(s.duration_seconds), 0)
                          FROM scene s WHERE s.content_id = c.content_id) AS duration,
                       c.is_active, c.deleted_at, c.created_at
                  FROM content c
                 WHERE 1 = 1
                """);
        if (has(search)) {
            sql.append(" AND (c.title LIKE ? OR c.category LIKE ?)");
        }

        if (has(type) && !"All types".equals(type)) {
            sql.append(" AND c.content_type = ?");
        }
        if ("Deleted".equals(status)) {
            sql.append(" AND c.deleted_at IS NOT NULL");
        } else if (has(status) && !"Any status".equals(status)) {
            sql.append(" AND c.deleted_at IS NULL");
            sql.append(" AND c.is_active = ?");
        }
        if (createdFrom != null) {
            sql.append(" AND c.created_at >= ?");
        }
        if (createdTo != null) {
            sql.append(" AND c.created_at < ?");
        }
        sql.append(" ORDER BY c.content_id DESC");

        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                int i = 1;
                if (has(search)) {
                    String like = "%" + search.trim() + "%";
                    ps.setString(i++, like);
                    ps.setString(i++, like);
                }
                if (has(type) && !"All types".equals(type)) {
                    ps.setString(i++, type.toLowerCase());
                }
                if (has(status) && !"Any status".equals(status)
                        && !"Deleted".equals(status)) {
                    ps.setInt(i++, "Active".equals(status) ? 1 : 0);
                }
                if (createdFrom != null) {
                    ps.setDate(i++, java.sql.Date.valueOf(createdFrom));
                }
                if (createdTo != null) {
                    ps.setDate(i++, java.sql.Date.valueOf(createdTo.plusDays(1)));
                }
                List<AssetRow> rows = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        boolean deleted = rs.getTimestamp("deleted_at") != null;
                        boolean active = rs.getInt("is_active") == 1;
                        rows.add(new AssetRow(
                                rs.getInt("content_id"),
                                capitalize(rs.getString("content_type")),
                                rs.getString("title"),
                                capitalize(rs.getString("category")),
                                valueOrDash(rs.getString("hint")),
                                difficulties(rs.getString("difficulties")),
                                duration(rs.getBigDecimal("duration")),
                                deleted ? "Deleted" : active ? "Active" : "Inactive",
                                LogDao.text(rs.getTimestamp("created_at"))));
                    }
                }
                return rows;
            }
        }
    }

    public static AssetStats stats() throws SQLException {
        String sql = """
                SELECT COUNT(*),
                       COALESCE(SUM(LOWER(c.content_type) = 'movie'), 0),
                       COALESCE(SUM(LOWER(c.content_type) = 'song'), 0),
                       COALESCE(SUM(LOWER(c.category) LIKE '%celeb%'), 0)
                  FROM content c
                 WHERE c.deleted_at IS NULL
                """;
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            try (PreparedStatement ps = c.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new AssetStats(rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(1));
                }
            }
        }
        return new AssetStats(0, 0, 0, 0);
    }

    public static boolean setActive(int contentId, boolean active, int adminId, String title)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE content c SET is_active = ?, updated_at = NOW() "
                            + "WHERE c.content_id = ? AND c.deleted_at IS NULL")) {
                ps.setInt(1, active ? 1 : 0);
                ps.setInt(2, contentId);
                int changed = ps.executeUpdate();
                if (changed > 0) {
                    LogDao.insert(adminId, active ? "asset_enabled" : "asset_disabled", "asset",
                            "Asset #" + contentId + " (" + title + ") set to "
                                    + (active ? "Active" : "Inactive"));
                }
                return changed > 0;
            }
        }
    }

    public record SceneMedia(int sceneId, int difficulty, String filePath) { }

    public record RestoreData(String type, String title, String category, String genre,
                              List<String> hints, List<SceneMedia> scenes) { }

    public static RestoreData restoreData(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            String sql = """
                    SELECT c.content_type, c.title, c.category,
                           (SELECT g.genre_name
                              FROM content_genre cg JOIN genre g ON g.genre_id = cg.genre_id
                             WHERE cg.content_id = c.content_id
                             ORDER BY g.genre_id LIMIT 1) AS genre
                      FROM content c
                     WHERE c.content_id = ? AND c.deleted_at IS NOT NULL
                    """;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("This asset is not marked as deleted.");
                    }
                    List<String> hints = new ArrayList<>();
                    try (PreparedStatement hintQuery = c.prepareStatement(
                            "SELECT hint_text FROM hint WHERE content_id = ? ORDER BY hint_order")) {
                        hintQuery.setInt(1, contentId);
                        try (ResultSet hintRows = hintQuery.executeQuery()) {
                            while (hintRows.next()) {
                                hints.add(hintRows.getString(1));
                            }
                        }
                    }
                    return new RestoreData(rs.getString("content_type"), rs.getString("title"),
                            rs.getString("category"), rs.getString("genre"), hints,
                            sceneMedia(c, contentId));
                }
            }
        }
    }

    public static List<SceneMedia> sceneMedia(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            return sceneMedia(c, contentId);
        }
    }

    public static boolean restore(int contentId, int adminId, String title,
                                  List<String> replacementPaths, List<Double> durations)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            c.setAutoCommit(false);
            try {
                List<SceneMedia> scenes = sceneMedia(c, contentId);
                if (scenes.size() != replacementPaths.size()
                        || scenes.size() != durations.size() || scenes.isEmpty()) {
                    throw new SQLException("Select a replacement file for every existing scene.");
                }
                int restored;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE content SET deleted_at = NULL, is_active = 0, updated_at = NOW() "
                                + "WHERE content_id = ? AND deleted_at IS NOT NULL")) {
                    ps.setInt(1, contentId);
                    restored = ps.executeUpdate();
                }
                if (restored == 0) {
                    c.rollback();
                    return false;
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE scene SET file_path = ?, duration_seconds = ? "
                                + "WHERE scene_id = ? AND content_id = ?")) {
                    for (int i = 0; i < scenes.size(); i++) {
                        ps.setString(1, replacementPaths.get(i));
                        Double duration = durations.get(i);
                        if (duration != null && duration > 0) {
                            BigDecimal value = BigDecimal.valueOf(duration)
                                    .setScale(1, RoundingMode.HALF_UP)
                                    .min(BigDecimal.valueOf(999.9));
                            ps.setBigDecimal(2, value);
                        } else {
                            ps.setNull(2, Types.DECIMAL);
                        }
                        ps.setInt(3, scenes.get(i).sceneId());
                        ps.setInt(4, contentId);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                LogDao.insert(adminId, "asset_restored", "asset",
                        "Restored asset #" + contentId + " (" + title + ") as inactive.");
                c.commit();
                return true;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static List<SceneMedia> sceneMedia(Connection c, int contentId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT scene_id, difficulty_level, file_path FROM scene "
                        + "WHERE content_id = ? ORDER BY scene_id")) {
            ps.setInt(1, contentId);
            List<SceneMedia> scenes = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    scenes.add(new SceneMedia(rs.getInt(1), rs.getInt(2), rs.getString(3)));
                }
            }
            return scenes;
        }
    }

    public static boolean delete(int contentId, int adminId, String title) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            c.setAutoCommit(false);
            try {
                int changed;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE content SET deleted_at = NOW(), is_active = 0, updated_at = NOW() "
                                + "WHERE content_id = ? AND deleted_at IS NULL")) {
                    ps.setInt(1, contentId);
                    changed = ps.executeUpdate();
                }
                if (changed > 0) {
                    LogDao.insert(adminId, "asset_deleted", "asset",
                            "Archived asset #" + contentId + " (" + title
                                    + ") and retained game history.");
                }
                c.commit();
                return changed > 0;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    static void ensureDeletedAt(Connection connection) throws SQLException {
        if (deletedAtReady) {
            return;
        }
        synchronized (AssetAdminDao.class) {
            if (deletedAtReady) {
                return;
            }
            if (!columnExists(connection, "content", "deleted_at")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "ALTER TABLE content ADD COLUMN deleted_at TIMESTAMP NULL DEFAULT NULL")) {
                    ps.executeUpdate();
                }
            }
            if (columnExists(connection, "content", "is_deleted")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "UPDATE content SET deleted_at = COALESCE(updated_at, NOW()), is_active = 0 "
                                + "WHERE is_deleted = 1 AND deleted_at IS NULL")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "ALTER TABLE content DROP COLUMN is_deleted")) {
                    ps.executeUpdate();
                }
            }
            if (tableExists(connection, "admin_deleted_asset")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "UPDATE content c JOIN admin_deleted_asset d "
                                + "ON d.content_id = c.content_id "
                                + "SET c.deleted_at = COALESCE(d.deleted_at, NOW()), c.is_active = 0 "
                                + "WHERE c.deleted_at IS NULL")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "DROP TABLE admin_deleted_asset")) {
                    ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE scene SET file_path = REPLACE(file_path, "
                            + "'/assets/clips/LordOfTheRings/', "
                            + "'/assets/VideoFiles/LordOfTheRings/') "
                            + "WHERE file_path LIKE '/assets/clips/LordOfTheRings/%'")) {
                ps.executeUpdate();
            }
            deletedAtReady = true;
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

    private static boolean tableExists(Connection connection, String table) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM information_schema.TABLES "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }

    private static String capitalize(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        String lower = value.toLowerCase();
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String valueOrDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static String difficulties(String csv) {
        if (csv == null || csv.isBlank()) {
            return "—";
        }
        return csv.replace(",", " · ");
    }

    private static String duration(BigDecimal seconds) {
        if (seconds == null || seconds.doubleValue() <= 0) {
            return "—";
        }
        long total = Math.round(seconds.doubleValue());
        return (total / 60) + ":" + String.format("%02d", total % 60);
    }
}
