package MainApp.dao;

import MainApp.model.PlayerNotification;
import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Notifications a player receives about their own submitted reports. */
public final class NotificationDao {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private NotificationDao() {
    }

    /**
     * Resolved reports of one player, newest first. A report appears here as
     * soon as an admin resolves it, and disappears again if it is reopened.
     */
    public static List<PlayerNotification> resolvedReports(int userId) throws SQLException {
        if (userId <= 0) {
            return List.of();
        }
        String sql = """
                SELECT r.report_id, r.report_type,
                       COALESCE(c.title, ''),
                       r.resolved_at
                  FROM user_report r
                  LEFT JOIN content c ON c.content_id = r.content_id
                 WHERE r.user_id = ?
                   AND r.report_status = 'resolved'
                   AND r.resolved_at IS NOT NULL
                 ORDER BY r.resolved_at DESC, r.report_id DESC
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            List<PlayerNotification> items = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt(1);
                    String type = typeLabel(rs.getString(2));
                    String content = rs.getString(3);
                    Timestamp resolvedAt = rs.getTimestamp(4);
                    String message = "Your " + type.toLowerCase(Locale.ROOT) + " report"
                            + (content == null || content.isBlank() ? "" : " on " + content)
                            + " was resolved.";
                    items.add(new PlayerNotification(id, "Report resolved", message,
                            resolvedAt == null ? "" : resolvedAt.toLocalDateTime().format(TIME)));
                }
            }
            return items;
        }
    }

    private static String typeLabel(String type) {
        if (type == null) {
            return "Problem";
        }
        return switch (type) {
            case "broken_file" -> "Broken file";
            case "wrong_answer" -> "Wrong answer";
            case "bad_hint" -> "Bad hint";
            case "inappropriate" -> "Inappropriate content";
            default -> "Problem";
        };
    }
}
