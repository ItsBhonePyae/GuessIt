package MainApp.dao;

import MainApp.model.ContentProfile;
import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Loads stored genres/tags/relations for enrichment and admin metadata helpers. */
public final class ContentProfileDao {

    private ContentProfileDao() {
    }

    public static ContentProfile loadProfile(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return loadProfiles(c, List.of(contentId)).get(contentId);
        }
    }

    private static Map<Integer, ContentProfile> loadProfiles(Connection c,
                                                             Collection<Integer> contentIds)
            throws SQLException {
        List<Integer> ids = new ArrayList<>(new LinkedHashSet<>(contentIds));
        Map<Integer, ContentProfile> result = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));

        Map<Integer, String[]> basics = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT content_id, content_type, title, release_year
                  FROM content
                 WHERE content_id IN (%s)
                """.formatted(placeholders))) {
            for (int i = 0; i < ids.size(); i++) {
                ps.setInt(i + 1, ids.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Object year = rs.getObject("release_year");
                    basics.put(rs.getInt(1), new String[]{
                            AssetTypes.normalize(rs.getString(2)),
                            rs.getString(3),
                            year == null ? "" : String.valueOf(rs.getInt(4))
                    });
                }
            }
        }

        Map<Integer, Set<String>> genres = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT cg.content_id, g.genre_name
                  FROM content_genre cg
                  JOIN genre g ON g.genre_id = cg.genre_id
                 WHERE cg.content_id IN (%s)
                """.formatted(placeholders))) {
            for (int i = 0; i < ids.size(); i++) {
                ps.setInt(i + 1, ids.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String genre = rs.getString(2);
                    if (genre != null && !genre.isBlank()) {
                        genres.computeIfAbsent(rs.getInt(1), key -> new LinkedHashSet<>())
                                .add(genre.trim());
                    }
                }
            }
        }

        Map<Integer, Map<String, Set<String>>> tags =
                ContentTagDao.mapForContents(c, ids);

        for (Map.Entry<Integer, String[]> entry : basics.entrySet()) {
            int id = entry.getKey();
            String[] basic = entry.getValue();
            Integer year = basic[2].isEmpty() ? null : Integer.parseInt(basic[2]);
            result.put(id, new ContentProfile(id, basic[0], basic[1], year,
                    genres.getOrDefault(id, Set.of()),
                    tags.getOrDefault(id, Map.of())));
        }
        return result;
    }
}
