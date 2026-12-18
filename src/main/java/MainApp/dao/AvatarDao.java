package MainApp.dao;

import MainApp.model.AvatarOption;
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

    private AvatarDao() {
    }

    /** Every avatar the picker offers: the bundled set plus uploaded images. */
    public static List<AvatarOption> list() throws SQLException {
        ensureCatalog();
        List<AvatarOption> options = new ArrayList<>();
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement("""
                     SELECT avatar_id, avatar_name, avatar_file
                       FROM avatar
                      ORDER BY avatar_id
                     """);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                options.add(new AvatarOption(rs.getInt(1), rs.getString(2), rs.getString(3)));
            }
        }
        return options;
    }

    /** Adds any bundled avatar that is missing from the table. Safe to repeat. */
    public static void ensureCatalog() throws SQLException {
        try (Connection c = Db.open()) {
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
    }

    /** Looks up one avatar row, or null when the id is unknown. */
    public static AvatarOption find(int avatarId) throws SQLException {
        if (avatarId <= 0) {
            return null;
        }
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT avatar_id, avatar_name, avatar_file FROM avatar WHERE avatar_id = ?")) {
            ps.setInt(1, avatarId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? new AvatarOption(rs.getInt(1), rs.getString(2), rs.getString(3))
                        : null;
            }
        }
    }

    public static int userAvatarId(int userId) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT avatar_id FROM user_tbl WHERE user_id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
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

    /** Stores an uploaded picture in the avatar table and returns its new id. */
    public static int addCustom(String name, String absolutePath) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO avatar (avatar_name, avatar_file) VALUES (?, ?)",
                     java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, absolutePath);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getInt(1) : 0;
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
