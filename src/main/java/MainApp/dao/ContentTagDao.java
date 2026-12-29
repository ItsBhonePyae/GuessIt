package MainApp.dao;

import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Database access for {@code content_tag} and {@code content_tag_map}. */
public final class ContentTagDao {

    public static final Set<String> CATEGORIES =
            Set.of("theme", "mood", "keyword", "profession", "characteristic");

    private ContentTagDao() {
    }

    /** Replaces every tag of one content row in a single transaction. */
    public static void replaceTags(int contentId, String contentType,
                                   Map<String, Set<String>> tagsByCategory)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                replaceTags(c, contentId, contentType, tagsByCategory);
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Connection-scoped variant for callers that own the transaction. */
    public static void replaceTags(Connection c, int contentId, String contentType,
                                   Map<String, Set<String>> tagsByCategory)
            throws SQLException {
        String type = AssetTypes.normalize(contentType);
        if (!AssetTypes.MOVIE.equals(type) && !AssetTypes.SONG.equals(type)
                && !AssetTypes.CELEBRITY.equals(type)) {
            return;
        }
        try (PreparedStatement delete = c.prepareStatement(
                "DELETE FROM content_tag_map WHERE content_id = ?")) {
            delete.setInt(1, contentId);
            delete.executeUpdate();
        }
        if (tagsByCategory == null || tagsByCategory.isEmpty()) {
            return;
        }
        try (PreparedStatement insertTag = c.prepareStatement("""
                INSERT INTO content_tag (content_type, tag_name, tag_category)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE tag_id = LAST_INSERT_ID(tag_id)
                """);
             PreparedStatement lastId = c.prepareStatement("SELECT LAST_INSERT_ID()");
             PreparedStatement map = c.prepareStatement(
                     "INSERT IGNORE INTO content_tag_map (content_id, tag_id) VALUES (?, ?)")) {
            for (Map.Entry<String, Set<String>> entry : tagsByCategory.entrySet()) {
                String category = entry.getKey() == null
                        ? "" : entry.getKey().trim().toLowerCase(java.util.Locale.ROOT);
                if (!CATEGORIES.contains(category) || entry.getValue() == null) {
                    continue;
                }
                for (String rawName : entry.getValue()) {
                    if (rawName == null || rawName.isBlank()) {
                        continue;
                    }
                    String name = rawName.trim();
                    if (name.length() > 100) {
                        name = name.substring(0, 100);
                    }
                    insertTag.setString(1, type);
                    insertTag.setString(2, name);
                    insertTag.setString(3, category);
                    insertTag.executeUpdate();
                    int tagId;
                    try (ResultSet rs = lastId.executeQuery()) {
                        tagId = rs.next() ? rs.getInt(1) : 0;
                    }
                    if (tagId > 0) {
                        map.setInt(1, contentId);
                        map.setInt(2, tagId);
                        map.addBatch();
                    }
                }
            }
            map.executeBatch();
        }
    }

    public static Map<String, Set<String>> mapForContent(Connection c, int contentId)
            throws SQLException {
        return mapForContents(c, List.of(contentId)).getOrDefault(contentId,
                new LinkedHashMap<>());
    }

    /** Bulk tag load for content profiles and relation helpers. */
    public static Map<Integer, Map<String, Set<String>>> mapForContents(
            Connection c, List<Integer> contentIds) throws SQLException {
        Map<Integer, Map<String, Set<String>>> result = new LinkedHashMap<>();
        if (contentIds == null || contentIds.isEmpty()) {
            return result;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(contentIds.size(), "?"));
        String sql = """
                SELECT m.content_id, t.tag_category, t.tag_name
                  FROM content_tag_map m
                  JOIN content_tag t ON t.tag_id = m.tag_id
                 WHERE m.content_id IN (%s)
                 ORDER BY t.tag_category, t.tag_name
                """.formatted(placeholders);
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < contentIds.size(); i++) {
                ps.setInt(i + 1, contentIds.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt(1);
                    result.computeIfAbsent(id, key -> new LinkedHashMap<>())
                            .computeIfAbsent(rs.getString(2), key -> new LinkedHashSet<>())
                            .add(rs.getString(3));
                }
            }
        }
        return result;
    }
}
