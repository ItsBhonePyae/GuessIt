package local_test_files.Admin_Test.dao;

import com.guessit.actualapp.util.DBUtil;
import local_test_files.Admin_Test.model.AssetRow;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Asset (content) browsing, activation and deletion for the admin console. */
public final class AssetAdminDao {

    private AssetAdminDao() {
    }

    public static List<AssetRow> list(String search, String type, String status)
            throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT c.content_id, c.content_type, c.title, c.category,
                       (SELECT h.hint_text FROM hint h WHERE h.content_id = c.content_id
                         ORDER BY h.hint_order, h.hint_id LIMIT 1) AS hint,
                       (SELECT GROUP_CONCAT(s.difficulty_level ORDER BY s.scene_id SEPARATOR ',')
                          FROM scene s WHERE s.content_id = c.content_id) AS difficulties,
                       (SELECT COALESCE(SUM(s.duration_seconds), 0)
                          FROM scene s WHERE s.content_id = c.content_id) AS duration,
                       c.is_active, c.created_at
                  FROM content c
                 WHERE 1 = 1
                """);
        if (has(search)) {
            sql.append(" AND (c.title LIKE ? OR c.category LIKE ?)");
        }
        if (has(type) && !"All types".equals(type)) {
            sql.append(" AND c.content_type = ?");
        }
        if (has(status) && !"Any status".equals(status)) {
            sql.append(" AND c.is_active = ?");
        }
        sql.append(" ORDER BY c.content_id DESC");

        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            if (has(search)) {
                String like = "%" + search.trim() + "%";
                ps.setString(i++, like);
                ps.setString(i++, like);
            }
            if (has(type) && !"All types".equals(type)) {
                ps.setString(i++, type.toLowerCase());
            }
            if (has(status) && !"Any status".equals(status)) {
                ps.setInt(i++, "Active".equals(status) ? 1 : 0);
            }
            List<AssetRow> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    boolean active = rs.getInt("is_active") == 1;
                    rows.add(new AssetRow(
                            rs.getInt("content_id"),
                            capitalize(rs.getString("content_type")),
                            rs.getString("title"),
                            capitalize(rs.getString("category")),
                            valueOrDash(rs.getString("hint")),
                            difficulties(rs.getString("difficulties")),
                            duration(rs.getBigDecimal("duration")),
                            active ? "Active" : "Inactive",
                            LogDao.text(rs.getTimestamp("created_at"))));
                }
            }
            return rows;
        }
    }

    public static boolean setActive(int contentId, boolean active, int adminId, String title)
            throws SQLException {
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE content SET is_active = ?, updated_at = NOW() WHERE content_id = ?")) {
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

    /** Deletes child rows first so foreign keys never block the operation. */
    public static boolean delete(int contentId, int adminId, String title) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM content_genre WHERE content_id = ?")) {
                    ps.setInt(1, contentId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM hint WHERE content_id = ?")) {
                    ps.setInt(1, contentId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM scene WHERE content_id = ?")) {
                    ps.setInt(1, contentId);
                    ps.executeUpdate();
                }
                int changed;
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM content WHERE content_id = ?")) {
                    ps.setInt(1, contentId);
                    changed = ps.executeUpdate();
                }
                c.commit();
                if (changed > 0) {
                    LogDao.insert(adminId, "asset_deleted", "asset",
                            "Deleted asset #" + contentId + " (" + title + ")");
                }
                return changed > 0;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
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
