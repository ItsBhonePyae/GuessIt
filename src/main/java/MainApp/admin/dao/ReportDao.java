package MainApp.admin.dao;

import MainApp.util.DBUtil;
import MainApp.admin.model.ReportRow;
import MainApp.admin.model.ReportStats;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads and resolves the player-submitted {@code user_report} rows.
 * Reports are written from the game by {@code GameDao.insertReport}.
 */
public final class ReportDao {

    private ReportDao() {
    }

    private static final String BASE = """
            SELECT r.report_id, r.user_id,
                   COALESCE(u.username, CONCAT('#', r.user_id)) AS reporter,
                   u.email,
                   r.content_id,
                   COALESCE(c.title, CONCAT('#', r.content_id)) AS content_title,
                   r.scene_id, r.report_type, r.message, r.report_status,
                   r.created_at, r.resolved_at,
                   COALESCE(a.username, CONCAT('#', r.resolved_by)) AS resolver,
                   av.avatar_file
              FROM user_report r
              LEFT JOIN user_tbl u ON u.user_id = r.user_id
              LEFT JOIN avatar av ON av.avatar_id = u.avatar_id
              LEFT JOIN content c ON c.content_id = r.content_id
              LEFT JOIN user_tbl a ON a.user_id = r.resolved_by
             WHERE 1 = 1
            """;

    /** Lists reports for the Pending or Resolved tab, newest first. */
    public static List<ReportRow> list(String search, String status, int limit)
            throws SQLException {
        StringBuilder sql = new StringBuilder(BASE);
        if (has(search)) {
            sql.append(" AND (u.username LIKE ? OR u.email LIKE ? OR c.title LIKE ?")
               .append(" OR r.message LIKE ? OR r.report_type LIKE ?)");
        }
        if ("Pending".equalsIgnoreCase(status)) {
            sql.append(" AND r.report_status IN ('pending', 'reviewing')");
        } else if ("Resolved".equalsIgnoreCase(status)) {
            sql.append(" AND r.report_status IN ('resolved', 'dismissed')");
        }
        sql.append(" ORDER BY r.created_at DESC, r.report_id DESC LIMIT ?");

        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            if (has(search)) {
                String like = "%" + search.trim() + "%";
                for (int n = 0; n < 5; n++) {
                    ps.setString(i++, like);
                }
            }
            ps.setInt(i, Math.max(1, limit));
            List<ReportRow> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new ReportRow(
                            rs.getInt(1),
                            (Integer) rs.getObject(2),
                            rs.getString(3),
                            rs.getString(4),
                            (Integer) rs.getObject(5),
                            rs.getString(6),
                            (Integer) rs.getObject(7),
                            rs.getString(8),
                            rs.getString(9),
                            rs.getString(10),
                            shortTime(rs.getTimestamp(11)),
                            shortTime(rs.getTimestamp(12)),
                            rs.getString(13),
                            rs.getString(14)));
                }
            }
            return rows;
        }
    }

    /** Pending / resolved / total counts, matching the two page tabs. */
    public static ReportStats stats() throws SQLException {
        String sql = """
                SELECT
                  COALESCE(SUM(report_status IN ('pending', 'reviewing')), 0),
                  COALESCE(SUM(report_status IN ('resolved', 'dismissed')), 0),
                  COUNT(*)
                  FROM user_report
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return new ReportStats(rs.getInt(1), rs.getInt(2), rs.getInt(3));
            }
        }
        return new ReportStats(0, 0, 0);
    }

    /** Marks a pending report as resolved by the given admin. */
    public static boolean resolve(int reportId, int adminId) throws SQLException {
        String sql = "UPDATE user_report SET report_status = 'resolved', "
                + "resolved_at = NOW(), resolved_by = ? "
                + "WHERE report_id = ? AND report_status IN ('pending', 'reviewing')";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, adminId);
            ps.setInt(2, reportId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "report_resolved", "report",
                        "Resolved player report #" + reportId);
            }
            return changed > 0;
        }
    }

    /** Sends a resolved report back to the pending queue. */
    public static boolean reopen(int reportId, int adminId) throws SQLException {
        String sql = "UPDATE user_report SET report_status = 'pending', "
                + "resolved_at = NULL, resolved_by = NULL "
                + "WHERE report_id = ? AND report_status IN ('resolved', 'dismissed')";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, reportId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "report_reopened", "report",
                        "Reopened player report #" + reportId);
            }
            return changed > 0;
        }
    }

    /** Human-readable label for the report_type enum. */
    public static String typeLabel(String type) {
        if (type == null) {
            return "Other";
        }
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "broken_file" -> "Broken file";
            case "wrong_answer" -> "Wrong answer";
            case "bad_hint" -> "Bad hint";
            case "inappropriate" -> "Inappropriate content";
            default -> "Other";
        };
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }

    /** Full "yyyy-MM-dd HH:mm:ss" stamp; the table shows the date part. */
    private static String shortTime(java.sql.Timestamp timestamp) {
        return timestamp == null ? "—" : timestamp.toLocalDateTime()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
