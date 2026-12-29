package MainApp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Set;

/** Database access for {@code content_relation}. */
public final class ContentRelationDao {

    public static final Set<String> TYPES = Set.of(
            "directed_by", "acted_in", "performed_by", "written_by",
            "featured_artist", "collaborated_with", "related_to");

    private ContentRelationDao() {
    }

    public static void add(Connection c, int sourceContentId, int targetContentId,
                           String relationType) throws SQLException {
        if (!TYPES.contains(relationType) || sourceContentId == targetContentId) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT IGNORE INTO content_relation
                    (source_content_id, target_content_id, relation_type)
                VALUES (?, ?, ?)
                """)) {
            ps.setInt(1, sourceContentId);
            ps.setInt(2, targetContentId);
            ps.setString(3, relationType);
            ps.executeUpdate();
        }
    }
}
