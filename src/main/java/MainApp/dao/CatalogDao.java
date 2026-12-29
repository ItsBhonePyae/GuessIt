package MainApp.dao;

import MainApp.model.Celebrity;
import MainApp.model.Movie;
import MainApp.util.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Reads content/scene/hint rows — all paths are classpath paths stored in scene.file_path. */
public final class CatalogDao {
    private CatalogDao() {
    }

    public static List<Movie> movies(String contentType, int limit) throws SQLException {
        String sql = """
                SELECT c.content_id, c.title, c.content_type, c.category,
                       (SELECT s.file_path FROM scene s WHERE s.content_id = c.content_id
                         ORDER BY s.scene_id LIMIT 1) AS clip,
                       (SELECT COALESCE(SUM(s.duration_seconds), 0) FROM scene s
                         WHERE s.content_id = c.content_id) AS seconds
                  FROM content c
                 WHERE c.is_active = 1 AND (? = 'all' OR c.content_type = ?)
                 ORDER BY RAND()
                 LIMIT ?
                """;
        try (Connection c = Db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, contentType);
            ps.setString(2, contentType);
            ps.setInt(3, limit);
            List<Movie> movies = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String clip = rs.getString("clip");
                    if (("celebrity".equalsIgnoreCase(contentType)) == false
                            && (clip == null || clip.isBlank())) {
                        continue;
                    }
                    movies.add(new Movie(rs.getInt(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), clip, rs.getDouble("seconds")));
                }
            }
            return movies;
        }
    }

    public static List<Celebrity> celebrities(String contentType, int limit) throws SQLException {
        String sql = """
        SELECT content_id, title, content_type, category
          FROM content
         WHERE is_active = 1 AND (? = 'all' OR content_type = ?)
         ORDER BY RAND()
         LIMIT ?
        """;
        try (Connection c = Db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, contentType);
            ps.setString(2, contentType);
            ps.setInt(3, limit);
            List<Celebrity> celebrities = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    celebrities.add(new Celebrity(rs.getInt(1), rs.getString(2), rs.getString(3)));
                }
            }
            return celebrities;
        }
    }

}
