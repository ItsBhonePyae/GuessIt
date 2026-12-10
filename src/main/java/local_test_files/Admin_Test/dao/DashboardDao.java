package local_test_files.Admin_Test.dao;

import com.guessit.actualapp.util.DBUtil;
import local_test_files.Admin_Test.model.ActivityLogRow;
import local_test_files.Admin_Test.model.DashboardStats;
import local_test_files.Admin_Test.model.UserRow;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Dashboard counters and recent-activity feeds. */
public final class DashboardDao {

    private DashboardDao() {
    }

    public static DashboardStats stats() throws SQLException {
        String sql = """
                SELECT
                  (SELECT COUNT(*) FROM user_tbl),
                  (SELECT COUNT(*) FROM user_tbl WHERE user_status = 'active'),
                  (SELECT COUNT(*) FROM user_tbl WHERE role_id = 2),
                  (SELECT COUNT(*) FROM content),
                  (SELECT COUNT(*) FROM content WHERE is_active = 1),
                  (SELECT COUNT(*) FROM content WHERE content_type = 'movie'),
                  (SELECT COUNT(*) FROM content WHERE content_type = 'song'),
                  (SELECT COUNT(*) FROM game_match),
                  (SELECT COUNT(*) FROM user_report WHERE report_status = 'pending'),
                  (SELECT COUNT(*) FROM account_activity_log WHERE event_type = 'login_failed')
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return new DashboardStats(rs.getInt(1), rs.getInt(2), rs.getInt(3),
                        rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getInt(7),
                        rs.getInt(8), rs.getInt(9), rs.getInt(10));
            }
        }
        return new DashboardStats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public static List<ActivityLogRow> recentActivity(int limit) throws SQLException {
        return LogDao.activity("", "All events", limit);
    }

    public static List<UserRow> newestUsers(int limit) throws SQLException {
        String sql = """
                SELECT u.user_id, u.username, u.email, r.role_name, u.user_status,
                       u.last_login_at, u.created_at, u.updated_at
                  FROM user_tbl u JOIN role r ON r.role_id = u.role_id
                 ORDER BY u.created_at DESC, u.user_id DESC
                 LIMIT ?
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            List<UserRow> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new UserRow(
                            rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), LogDao.text(rs.getTimestamp(6)),
                            LogDao.text(rs.getTimestamp(7)), LogDao.text(rs.getTimestamp(8))));
                }
            }
            return rows;
        }
    }

    public static List<ActivityLogRow> recentFailedLogins(int limit) throws SQLException {
        return LogDao.activity("", "login_failed", limit);
    }
}
