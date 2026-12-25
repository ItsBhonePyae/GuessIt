package MainApp.dao;

import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The active Easter Egg clip shown on the page loader and the per-player
 * record of which eggs have already been opened.
 *
 * <p>Signed-in players get a row in {@code easter_egg_open}; guests keep the
 * opened state for the current run only. The table is created on first use so
 * existing databases keep working.</p>
 */
public final class EasterEggDao {

    /** One active Easter Egg with its first active scene file. */
    public record EasterEgg(int contentId, String title, String filePath, String posterFile,
                             boolean opened) {
    }

    private static final Set<String> OPENED_THIS_RUN =
            Collections.synchronizedSet(new HashSet<>());
    private static volatile boolean schemaReady;

    private EasterEggDao() {
    }

    /**
     * Finds the active Easter Egg to show. An unopened egg is preferred so it
     * keeps shaking; when every active egg is opened the first one is returned
     * so it can still be shown without the animation.
     */
    public static EasterEgg current(int userId) {
        int uid = Math.max(0, userId);
        try (Connection c = DBUtil.getConnection()) {
            ensureSchema(c);
            String sql = """
                    SELECT c.content_id, c.title, c.poster_file,
                           (SELECT s.file_path
                              FROM scene s
                             WHERE s.content_id = c.content_id
                               AND s.is_active = 1
                             ORDER BY s.scene_id
                             LIMIT 1) AS file_path,
                           EXISTS(SELECT 1
                                    FROM easter_egg_open e
                                   WHERE e.content_id = c.content_id
                                     AND e.user_id = ?) AS opened
                      FROM content c
                     WHERE LOWER(c.content_type) = ?
                       AND c.is_active = 1
                       AND c.deleted_at IS NULL
                       AND EXISTS(SELECT 1
                                    FROM scene s
                                   WHERE s.content_id = c.content_id
                                     AND s.is_active = 1)
                     ORDER BY c.content_id DESC
                    """;
            List<EasterEgg> active = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, uid);
                ps.setString(2, AssetTypes.EASTER_EGG);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String filePath = rs.getString("file_path");
                        if (filePath == null || filePath.isBlank()) {
                            continue;
                        }
                        int contentId = rs.getInt("content_id");
                        boolean opened = rs.getBoolean("opened")
                                || OPENED_THIS_RUN.contains(key(uid, contentId));
                        active.add(new EasterEgg(contentId, rs.getString("title"),
                                filePath, rs.getString("poster_file"), opened));
                    }
                }
            }
            if (active.isEmpty()) {
                return null;
            }
            for (EasterEgg egg : active) {
                if (!egg.opened()) {
                    return egg;
                }
            }
            return active.get(0);
        } catch (SQLException e) {
            return null;
        }
    }

    /**
     * Only one Easter Egg may be active at a time. Disables every other active
     * Easter Egg on the caller's connection (inside its transaction) so adding,
     * editing or enabling an egg never leaves an older one active too.
     */
    public static int deactivateOthers(Connection connection, int keepContentId)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE content
                   SET is_active = 0, updated_at = NOW()
                 WHERE LOWER(content_type) = ?
                   AND is_active = 1
                   AND content_id <> ?
                """)) {
            ps.setString(1, AssetTypes.EASTER_EGG);
            ps.setInt(2, keepContentId);
            return ps.executeUpdate();
        }
    }

    /** Records that the current player opened this egg. */
    public static void markOpened(int userId, int contentId) {
        if (contentId <= 0) {
            return;
        }
        int uid = Math.max(0, userId);
        OPENED_THIS_RUN.add(key(uid, contentId));
        if (uid == 0) {
            return;
        }
        try (Connection c = DBUtil.getConnection()) {
            ensureSchema(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO easter_egg_open (user_id, content_id) VALUES (?, ?)")) {
                ps.setInt(1, uid);
                ps.setInt(2, contentId);
                ps.executeUpdate();
            }
        } catch (SQLException ignored) {
            // The in-memory flag still stops the shake for this run.
        }
    }

    private static String key(int userId, int contentId) {
        return userId + ":" + contentId;
    }

    private static void ensureSchema(Connection connection) throws SQLException {
        if (schemaReady) {
            return;
        }
        synchronized (EasterEggDao.class) {
            if (schemaReady) {
                return;
            }
            try (PreparedStatement ps = connection.prepareStatement("""
                    CREATE TABLE IF NOT EXISTS easter_egg_open (
                        user_id int NOT NULL,
                        content_id int NOT NULL,
                        opened_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        PRIMARY KEY (user_id, content_id),
                        KEY easter_egg_open_content (content_id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                    """)) {
                ps.executeUpdate();
            }
            schemaReady = true;
        }
    }
}
