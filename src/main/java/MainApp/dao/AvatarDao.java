package MainApp.dao;

import MainApp.model.AvatarOption;
import MainApp.util.AvatarImages;
import MainApp.util.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Avatar catalogue and the avatar picked by each account. */
public final class AvatarDao {

    /** Bundled animal avatars, in the order they appear in the picker. */
    private static final String[] BUNDLED = {
            "monkey", "cat", "raccoon", "tiger",
            "fox", "chipmunk", "dog", "pig",
            "deer", "bear", "orange-fox", "panda",
            "zebra", "donkey", "elephant", "rabbit"
    };
    private static final String RESOURCE_DIR = "/assets/Avatar/";

    private static volatile boolean ownerColumnReady;
    private static volatile boolean uploadsMigrated;
    private static volatile boolean catalogReady;

    private AvatarDao() {
    }

    /** Every avatar the picker offers: bundled pictures plus this account's uploads. */
    public static List<AvatarOption> list(int userId) throws SQLException {
        ensureCatalog();
        List<AvatarOption> options = new ArrayList<>();
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement("""
                     SELECT avatar_id, avatar_name, avatar_file
                       FROM avatar
                      WHERE (owner_user_id IS NULL AND avatar_file LIKE '/assets/Avatar/%'
                             AND avatar_file NOT LIKE '/assets/Avatar/Users_Uploaded/%')
                         OR owner_user_id = ?
                      ORDER BY avatar_id
                     """)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    options.add(new AvatarOption(rs.getInt(1), rs.getString(2), rs.getString(3)));
                }
            }
        }
        return options;
    }

    /** Adds any bundled avatar that is missing from the table. Safe to repeat. */
    public static void ensureCatalog() throws SQLException {
        if (catalogReady) {
            return;
        }
        synchronized (AvatarDao.class) {
            if (catalogReady) {
                return;
            }
            try (Connection c = Db.open()) {
                ensureReady(c);
                for (String name : BUNDLED) {
                    String file = RESOURCE_DIR + name + ".png";
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO avatar (avatar_name, avatar_file) "
                                    + "SELECT ?, ? FROM DUAL WHERE NOT EXISTS "
                                    + "(SELECT 1 FROM avatar WHERE avatar_file = ?)")) {
                        ps.setString(1, pretty(name));
                        ps.setString(2, file);
                        ps.setString(3, file);
                        ps.executeUpdate();
                    }
                }
            }
            catalogReady = true;
        }
    }

    private static void ensureReady(Connection connection) throws SQLException {
        ensureOwnerColumn(connection);
        ensureUploadsMigrated(connection);
    }

    /**
     * Uploaded pictures belong to one account; the bundled animal avatars stay
     * shared. The column is added on first use so existing databases keep
     * working without a manual migration.
     */
    private static void ensureOwnerColumn(Connection connection) throws SQLException {
        if (ownerColumnReady) {
            return;
        }
        synchronized (AvatarDao.class) {
            if (ownerColumnReady) {
                return;
            }
            boolean added = false;
            try (PreparedStatement check = connection.prepareStatement(
                    "SELECT 1 FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'avatar' "
                            + "AND COLUMN_NAME = 'owner_user_id'");
                 ResultSet rs = check.executeQuery()) {
                added = !rs.next();
            }
            if (added) {
                try (PreparedStatement alter = connection.prepareStatement(
                        "ALTER TABLE avatar ADD COLUMN owner_user_id INT NULL DEFAULT NULL")) {
                    alter.executeUpdate();
                }
            }
            // Uploads made before this column existed become personal to the
            // account named in their file (user-<id>-<time>.png), or to an
            // account that already uses them. Runs once, then matches nothing.
            try (PreparedStatement backfill = connection.prepareStatement(
                    "UPDATE avatar SET owner_user_id = CAST(SUBSTRING_INDEX("
                            + "SUBSTRING_INDEX(avatar_file, 'user-', -1), '-', 1) AS UNSIGNED) "
                            + "WHERE owner_user_id IS NULL AND avatar_file IS NOT NULL "
                            + "AND avatar_file NOT LIKE '/assets/%' "
                            + "AND avatar_file LIKE '%user-%' "
                            + "AND SUBSTRING_INDEX(SUBSTRING_INDEX(avatar_file, 'user-', -1), "
                            + "'-', 1) REGEXP '^[0-9]+$'")) {
                backfill.executeUpdate();
            }
            try (PreparedStatement backfill = connection.prepareStatement(
                    "UPDATE avatar a JOIN user_tbl u ON u.avatar_id = a.avatar_id "
                            + "SET a.owner_user_id = u.user_id "
                            + "WHERE a.owner_user_id IS NULL "
                            + "AND a.avatar_file IS NOT NULL "
                            + "AND a.avatar_file NOT LIKE '/assets/%'")) {
                backfill.executeUpdate();
            }
            ownerColumnReady = true;
        }
    }

    /**
     * Moves avatar uploads that used to live in the user's home folder into
     * {@code src/main/resources/assets/Avatar/Users_Uploaded} (mirrored to
     * {@code target/classes}) and updates their database paths to classpath
     * references. Runs once per process and is safe to repeat.
     */
    private static void ensureUploadsMigrated(Connection connection) throws SQLException {
        if (uploadsMigrated) {
            return;
        }
        synchronized (AvatarDao.class) {
            if (uploadsMigrated) {
                return;
            }
            List<Integer> ids = new ArrayList<>();
            List<String> files = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT avatar_id, avatar_file FROM avatar "
                            + "WHERE avatar_file IS NOT NULL AND avatar_file <> '' "
                            + "AND avatar_file NOT LIKE '/assets/Avatar/Users_Uploaded/%' "
                            + "AND (owner_user_id IS NOT NULL "
                            + "OR avatar_file NOT LIKE '/assets/Avatar/%')");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getInt(1));
                    files.add(rs.getString(2));
                }
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE avatar SET avatar_file = ? WHERE avatar_id = ?")) {
                for (int i = 0; i < ids.size(); i++) {
                    String stored = files.get(i);
                    String migrated = AvatarImages.migrateUpload(stored);
                    if (migrated != null && !migrated.equals(stored)) {
                        update.setString(1, migrated);
                        update.setInt(2, ids.get(i));
                        update.addBatch();
                    }
                }
                update.executeBatch();
            }
            uploadsMigrated = true;
        }
    }

    /** Looks up one avatar row, or null when the id is unknown. */
    public static AvatarOption find(int avatarId) throws SQLException {
        if (avatarId <= 0) {
            return null;
        }
        try (Connection c = Db.open()) {
            ensureReady(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT avatar_id, avatar_name, avatar_file FROM avatar WHERE avatar_id = ?")) {
                ps.setInt(1, avatarId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next()
                            ? new AvatarOption(rs.getInt(1), rs.getString(2), rs.getString(3))
                            : null;
                }
            }
        }
    }

    public static int userAvatarId(int userId) throws SQLException {
        try (Connection c = Db.open()) {
            ensureReady(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT avatar_id FROM user_tbl WHERE user_id = ?")) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        }
    }

    public static boolean setUserAvatar(int userId, int avatarId) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_tbl SET avatar_id = ?, updated_at = NOW() WHERE user_id = ?")) {
            if (avatarId > 0) {
                ps.setInt(1, avatarId);
            } else {
                ps.setNull(1, java.sql.Types.INTEGER);
            }
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    /** Stores an uploaded picture for one account and returns its new id. */
    public static int addCustom(String name, String absolutePath, int ownerUserId)
            throws SQLException {
        ensureCatalog();
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO avatar (avatar_name, avatar_file, owner_user_id) "
                             + "VALUES (?, ?, ?)",
                     java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, absolutePath);
            ps.setInt(3, ownerUserId);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Bundled avatars are classpath resources; uploaded ones use the upload resource folder. */
    public static boolean isCustomFile(String file) {
        return file != null && !file.isBlank()
                && (file.startsWith(AvatarImages.UPLOAD_DIR_RESOURCE)
                || !file.startsWith("/assets/"));
    }

    /**
     * Removes an uploaded avatar owned by this account and detaches any
     * account still pointing at it. Bundled default avatars are never deleted,
     * and one account cannot delete another account's upload.
     */
    public static boolean deleteCustom(int avatarId, int ownerUserId) throws SQLException {
        ensureCatalog();
        try (Connection c = Db.open()) {
            String file;
            int owner;
            try (PreparedStatement find = c.prepareStatement(
                    "SELECT avatar_file, owner_user_id FROM avatar WHERE avatar_id = ?")) {
                find.setInt(1, avatarId);
                try (ResultSet rs = find.executeQuery()) {
                    if (!rs.next()) {
                        return false;
                    }
                    file = rs.getString(1);
                    owner = rs.getInt(2);
                    if (rs.wasNull() || owner != ownerUserId || !isCustomFile(file)) {
                        return false;
                    }
                }
            }
            c.setAutoCommit(false);
            try (PreparedStatement detach = c.prepareStatement(
                         "UPDATE user_tbl SET avatar_id = NULL, updated_at = NOW() "
                                 + "WHERE avatar_id = ?");
                 PreparedStatement delete = c.prepareStatement(
                         "DELETE FROM avatar WHERE avatar_id = ? AND owner_user_id = ?")) {
                detach.setInt(1, avatarId);
                detach.executeUpdate();
                delete.setInt(1, avatarId);
                delete.setInt(2, ownerUserId);
                boolean removed = delete.executeUpdate() > 0;
                c.commit();
                return removed;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static String pretty(String name) {
        StringBuilder out = new StringBuilder();
        for (String part : name.split("-")) {
            if (part.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return out.toString();
    }
}
