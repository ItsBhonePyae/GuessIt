package MainApp.admin.dao;

import MainApp.dao.EasterEggDao;
import MainApp.dao.EnrichmentSchema;
import MainApp.dao.QuestionCacheDao;
import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;
import MainApp.admin.model.AssetRow;
import MainApp.admin.model.AssetStats;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Asset (content) browsing, activation and deletion for the admin console. */
public final class AssetAdminDao {

    private static volatile boolean deletedAtReady;

    private AssetAdminDao() {
    }

    public static List<AssetRow> list(String search, String type, String status)
            throws SQLException {
        return list(search, type, status, null, null);
    }

    public static List<AssetRow> list(String search, String type, String status,
                                      LocalDate createdFrom, LocalDate createdTo)
            throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT c.content_id, c.content_type, c.title, c.category,
                       (SELECT h.hint_text FROM hint h WHERE h.content_id = c.content_id
                         ORDER BY h.hint_order, h.hint_id LIMIT 1) AS hint,
                       (SELECT GROUP_CONCAT(s.difficulty_level ORDER BY s.scene_id SEPARATOR ',')
                          FROM scene s WHERE s.content_id = c.content_id) AS difficulties,
                       (SELECT COALESCE(SUM(s.duration_seconds), 0)
                          FROM scene s WHERE s.content_id = c.content_id) AS duration,
                       (SELECT g.genre_name
                          FROM content_genre cg JOIN genre g ON g.genre_id = cg.genre_id
                         WHERE cg.content_id = c.content_id
                         ORDER BY g.genre_id LIMIT 1) AS genre,
                       c.poster_file, c.release_year, c.overview,
                       c.is_active, c.deleted_at, c.created_at
                  FROM content c
                 WHERE 1 = 1
                """);
        if (has(search)) {
            sql.append(" AND (c.title LIKE ? OR c.category LIKE ?)");
        }

        String typeFilter = AssetTypes.filterValue(type);
        if (typeFilter != null) {
            sql.append(" AND LOWER(c.content_type) = ?");
        }
        boolean deletedOnly = has(status) && "Deleted".equalsIgnoreCase(status.trim());
        if (deletedOnly) {
            sql.append(" AND c.deleted_at IS NOT NULL AND c.cleared_at IS NULL");
        } else {
            // Removed assets stay out of the normal views and only appear under Removed.
            sql.append(" AND c.deleted_at IS NULL AND c.cleared_at IS NULL");
            if (has(status) && !"Any status".equalsIgnoreCase(status.trim())) {
                sql.append(" AND c.is_active = ?");
            }
        }
        if (createdFrom != null) {
            sql.append(" AND c.created_at >= ?");
        }
        if (createdTo != null) {
            sql.append(" AND c.created_at < ?");
        }
        sql.append(" ORDER BY c.content_id DESC");

        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            ContentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                int i = 1;
                if (has(search)) {
                    String like = "%" + search.trim() + "%";
                    ps.setString(i++, like);
                    ps.setString(i++, like);
                }
                if (typeFilter != null) {
                    ps.setString(i++, typeFilter);
                }
                if (has(status) && !"Any status".equalsIgnoreCase(status.trim())
                        && !deletedOnly) {
                    ps.setInt(i++, "Active".equalsIgnoreCase(status.trim()) ? 1 : 0);
                }
                if (createdFrom != null) {
                    ps.setDate(i++, java.sql.Date.valueOf(createdFrom));
                }
                if (createdTo != null) {
                    ps.setDate(i++, java.sql.Date.valueOf(createdTo.plusDays(1)));
                }
                List<AssetRow> rows = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        boolean deleted = rs.getTimestamp("deleted_at") != null;
                        boolean active = rs.getInt("is_active") == 1;
                        rows.add(new AssetRow(
                                rs.getInt("content_id"),
                                AssetTypes.displayName(rs.getString("content_type")),
                                rs.getString("title"),
                                capitalize(rs.getString("category")),
                                valueOrDash(rs.getString("hint")),
                                difficulties(rs.getString("difficulties")),
                                duration(rs.getBigDecimal("duration")),
                                deleted ? "Deleted" : active ? "Active" : "Inactive",
                                LogDao.text(rs.getTimestamp("created_at")),
                                rs.getString("poster_file"),
                                rs.getString("genre"),
                                rs.getObject("release_year") == null
                                        ? 0 : rs.getInt("release_year"),
                                rs.getString("overview")));
                    }
                }
                return rows;
            }
        }
    }

    public static AssetStats stats() throws SQLException {
        String sql = """
                SELECT COUNT(*),
                       COALESCE(SUM(LOWER(c.content_type) = 'movie'), 0),
                       COALESCE(SUM(LOWER(c.content_type) = 'song'), 0),
                       COALESCE(SUM(LOWER(c.content_type) = 'celebrity'), 0),
                       COALESCE(SUM(LOWER(c.content_type) = 'ester_egg'), 0)
                  FROM content c
                 WHERE c.deleted_at IS NULL AND c.cleared_at IS NULL
                """;
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            try (PreparedStatement ps = c.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new AssetStats(rs.getInt(2), rs.getInt(3), rs.getInt(4),
                            rs.getInt(5), rs.getInt(1));
                }
            }
        }
        return new AssetStats(0, 0, 0, 0, 0);
    }

    public static boolean setActive(int contentId, boolean active, int adminId, String title)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            c.setAutoCommit(false);
            try {
                String type = null;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT content_type FROM content "
                                + "WHERE content_id = ? AND deleted_at IS NULL")) {
                    ps.setInt(1, contentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            type = rs.getString(1);
                        }
                    }
                }
                if (type == null) {
                    c.rollback();
                    return false;
                }
                if (active && AssetTypes.EASTER_EGG.equals(AssetTypes.normalize(type))) {
                    EasterEggDao.deactivateOthers(c, contentId);
                }
                int changed;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE content c SET is_active = ?, updated_at = NOW() "
                                + "WHERE c.content_id = ? AND c.deleted_at IS NULL")) {
                    ps.setInt(1, active ? 1 : 0);
                    ps.setInt(2, contentId);
                    changed = ps.executeUpdate();
                }
                if (changed > 0) {
                    QuestionCacheDao.setEnabledForContent(c, contentId, active);
                    LogDao.insert(adminId, active ? "asset_enabled" : "asset_disabled", "asset",
                            "Asset #" + contentId + " (" + title + ") set to "
                                    + (active ? "Active" : "Inactive"));
                }
                c.commit();
                if (changed > 0 && active) {
                    try {
                        MainApp.service.ContentImportService
                                .ensureQuestionCacheForContent(contentId);
                    } catch (RuntimeException ignored) {
                        // Background cache generation is best effort.
                    }
                }
                return changed > 0;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public record SceneMedia(int sceneId, int difficulty, String filePath) { }

    /** An asset that still has no poster downloaded. */
    public record PosterTarget(int id, String title) { }

    /** Every live asset without a poster, oldest first. */
    public static List<PosterTarget> missingPosters() throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            ContentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT content_id, title
                      FROM content
                     WHERE deleted_at IS NULL
                       AND cleared_at IS NULL
                       AND LOWER(content_type) IN ('movie', 'song')
                       AND (poster_file IS NULL OR poster_file = '')
                     ORDER BY content_id
                    """);
                 ResultSet rs = ps.executeQuery()) {
                List<PosterTarget> targets = new ArrayList<>();
                while (rs.next()) {
                    targets.add(new PosterTarget(rs.getInt(1), rs.getString(2)));
                }
                return targets;
            }
        }
    }

    /**
     * Writes the TMDB artwork and metadata onto an existing content row. An
     * existing poster (including an admin upload) is never overwritten.
     */
    public static void savePoster(int contentId, String posterFile, int tmdbId,
                                  int releaseYear, String overview) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            ContentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE content
                       SET poster_file = ?, tmdb_id = ?, release_year = ?, overview = ?,
                           updated_at = updated_at
                     WHERE content_id = ?
                       AND (poster_file IS NULL OR poster_file = '')
                    """)) {
                ps.setString(1, posterFile);
                if (tmdbId > 0) {
                    ps.setInt(2, tmdbId);
                } else {
                    ps.setNull(2, Types.INTEGER);
                }
                if (releaseYear > 0) {
                    ps.setInt(3, releaseYear);
                } else {
                    ps.setNull(3, Types.SMALLINT);
                }
                if (overview == null || overview.isBlank()) {
                    ps.setNull(4, Types.LONGVARCHAR);
                } else {
                    ps.setString(4, overview);
                }
                ps.setInt(5, contentId);
                ps.executeUpdate();
            }
        }
    }

    public record RestoreData(String type, String title, String category, String genre,
                              List<String> hints, List<SceneMedia> scenes,
                              String posterFile, List<String> manualDistractors) {
        public RestoreData {
            manualDistractors = manualDistractors == null
                    ? List.of() : List.copyOf(manualDistractors);
        }
    }

    /** A replacement media file for one scene in the edit form. */
    public record SceneReplacement(int sceneId, String filePath, Double durationSeconds) { }

    /** Outcome of comparing an edit form submission with its original row. */
    public record EditChanges(boolean contentChanged, boolean activeChanged) {
        public boolean refreshNeeded() {
            return contentChanged;
        }
    }

    /**
     * Compares the edit form values with the asset as it was loaded. Only
     * meaningful content changes require provider/tag/cache refresh; toggling
     * active state is handled separately as a cache lifecycle change.
     */
    public static EditChanges detectChanges(EditData original, String title, String category,
                                            List<String> genres, boolean active,
                                            List<String> hints, List<Integer> difficulties,
                                            String posterFile, int tmdbId, int releaseYear,
                                            String overview, List<String> manualDistractors,
                                            List<SceneReplacement> replacements,
                                            boolean providerSelected) {
        if (original == null) {
            return new EditChanges(true, false);
        }
        boolean contentChanged = providerSelected;
        if (!text(original.title()).equals(text(title))) {
            contentChanged = true;
        }
        if (!text(original.category()).equalsIgnoreCase(text(category))) {
            contentChanged = true;
        }
        if (!normalizedGenres(original.genres()).equals(normalizedGenres(genres))) {
            contentChanged = true;
        }
        if (!cleanedList(original.hints()).equals(cleanedList(hints))) {
            contentChanged = true;
        }
        if (!cleanedList(original.manualDistractors())
                .equals(cleanedList(manualDistractors))) {
            contentChanged = true;
        }
        if (difficultiesChanged(original.scenes(), difficulties)) {
            contentChanged = true;
        }
        if (replacements != null && !replacements.isEmpty()) {
            contentChanged = true;
        }
        if (posterFile != null) {
            if (!text(original.posterFile()).equals(text(posterFile))) {
                contentChanged = true;
            }
            if (original.tmdbId() != Math.max(0, tmdbId)) {
                contentChanged = true;
            }
            if (original.releaseYear() != Math.max(0, releaseYear)) {
                contentChanged = true;
            }
            if (!Objects.equals(blankToNull(original.overview()),
                    blankToNull(overview))) {
                contentChanged = true;
            }
        }
        boolean activeChanged = original.active() != active;
        return new EditChanges(contentChanged, activeChanged);
    }

    private static boolean difficultiesChanged(List<SceneMedia> scenes,
                                               List<Integer> difficulties) {
        if (difficulties == null || difficulties.isEmpty()) {
            return false;
        }
        if (scenes == null || scenes.size() != difficulties.size()) {
            return true;
        }
        for (int i = 0; i < scenes.size(); i++) {
            int oldLevel = clampDifficulty(scenes.get(i).difficulty());
            int newLevel = clampDifficulty(difficulties.get(i));
            if (oldLevel != newLevel) {
                return true;
            }
        }
        return false;
    }

    private static int clampDifficulty(Integer level) {
        return level == null || level < 1 ? 1 : Math.min(level, 5);
    }

    private static Set<String> normalizedGenres(List<String> genres) {
        Set<String> out = new LinkedHashSet<>();
        if (genres == null) {
            return out;
        }
        for (String genre : genres) {
            String value = text(genre);
            if (!value.isEmpty()) {
                out.add(value.toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    private static List<String> cleanedList(List<String> values) {
        List<String> out = new ArrayList<>();
        if (values == null) {
            return out;
        }
        for (String value : values) {
            String cleaned = text(value);
            if (!cleaned.isEmpty()) {
                out.add(cleaned);
            }
        }
        return out;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        String cleaned = text(value);
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** Everything the edit form shows for one asset. */
    public record EditData(int id, String type, String title, String category,
                           List<String> genres, boolean active, List<String> hints,
                           List<SceneMedia> scenes, String posterFile, int tmdbId,
                           int releaseYear, String overview,
                           List<String> manualDistractors) {
        public EditData {
            manualDistractors = manualDistractors == null
                    ? List.of() : List.copyOf(manualDistractors);
        }
    }

    public static EditData editData(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            ContentSchema.ensure(c);
            EnrichmentSchema.ensure(c);
            String sql = """
                    SELECT c.content_type, c.title, c.category, c.is_active,
                           c.poster_file, c.tmdb_id, c.release_year, c.overview
                      FROM content c
                     WHERE c.content_id = ? AND c.deleted_at IS NULL
                       AND c.cleared_at IS NULL
                    """;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("This asset is no longer available for editing.");
                    }
                    List<String> hints = new ArrayList<>();
                    try (PreparedStatement hintQuery = c.prepareStatement(
                            "SELECT hint_text FROM hint WHERE content_id = ? ORDER BY hint_order")) {
                        hintQuery.setInt(1, contentId);
                        try (ResultSet hintRows = hintQuery.executeQuery()) {
                            while (hintRows.next()) {
                                hints.add(hintRows.getString(1));
                            }
                        }
                    }
                    return new EditData(
                            contentId,
                            rs.getString("content_type"),
                            rs.getString("title"),
                            capitalize(rs.getString("category")),
                            genres(c, contentId),
                            rs.getInt("is_active") == 1,
                            hints,
                            sceneMedia(c, contentId),
                            rs.getString("poster_file"),
                            rs.getObject("tmdb_id") == null ? 0 : rs.getInt("tmdb_id"),
                            rs.getObject("release_year") == null ? 0 : rs.getInt("release_year"),
                            rs.getString("overview"),
                            QuestionCacheDao.findManualDistractors(c, contentId));
                }
            }
        }
    }

    /** Every genre linked to the asset, in link order. */
    private static List<String> genres(Connection c, int contentId) throws SQLException {
        List<String> genres = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT g.genre_name
                  FROM content_genre cg JOIN genre g ON g.genre_id = cg.genre_id
                 WHERE cg.content_id = ?
                 ORDER BY g.genre_id
                """)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    genres.add(rs.getString(1));
                }
            }
        }
        return genres;
    }

    /**
     * Saves the editable fields of one asset: title, category, genre, status,
     * hints and scene difficulty. Media files are never touched here.
     *
     * @param posterFile {@code null} keeps the stored poster; any other value
     *                   replaces the poster and its TMDB metadata
     */
    public static void update(int contentId, int adminId, String title, String category,
                              List<String> genres, boolean active, List<String> hints,
                              List<Integer> difficulties, String posterFile, int tmdbId,
                              int releaseYear, String overview,
                              List<String> manualDistractors,
                              List<SceneReplacement> replacements) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            ContentSchema.ensure(c);
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                String type;
                boolean wasActive;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT content_type, is_active FROM content WHERE content_id = ? "
                                + "AND deleted_at IS NULL AND cleared_at IS NULL")) {
                    ps.setInt(1, contentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("This asset is no longer available for editing.");
                        }
                        type = rs.getString(1);
                        wasActive = rs.getInt(2) == 1;
                    }
                }

                if (posterFile == null) {
                    try (PreparedStatement ps = c.prepareStatement("""
                            UPDATE content
                               SET title = ?, category = ?, is_active = ?, updated_at = NOW()
                             WHERE content_id = ?
                            """)) {
                        ps.setString(1, title);
                        ps.setString(2, category);
                        ps.setInt(3, active ? 1 : 0);
                        ps.setInt(4, contentId);
                        ps.executeUpdate();
                    }
                } else {
                    try (PreparedStatement ps = c.prepareStatement("""
                            UPDATE content
                               SET title = ?, category = ?, is_active = ?, poster_file = ?,
                                   tmdb_id = ?, release_year = ?, overview = ?, updated_at = NOW()
                             WHERE content_id = ?
                            """)) {
                        ps.setString(1, title);
                        ps.setString(2, category);
                        ps.setInt(3, active ? 1 : 0);
                        ps.setString(4, posterFile);
                        if (tmdbId > 0) {
                            ps.setInt(5, tmdbId);
                        } else {
                            ps.setNull(5, Types.INTEGER);
                        }
                        if (releaseYear > 0) {
                            ps.setInt(6, releaseYear);
                        } else {
                            ps.setNull(6, Types.SMALLINT);
                        }
                        if (overview == null || overview.isBlank()) {
                            ps.setNull(7, Types.LONGVARCHAR);
                        } else {
                            ps.setString(7, overview);
                        }
                        ps.setInt(8, contentId);
                        ps.executeUpdate();
                    }
                }

                if (AssetTypes.EASTER_EGG.equals(AssetTypes.normalize(type))) {
                    if (active) {
                        EasterEggDao.deactivateOthers(c, contentId);
                    }
                }

                replaceGenres(c, contentId, type, genres);
                replaceHints(c, contentId, hints);
                List<String> previousDistractors =
                        QuestionCacheDao.findManualDistractors(c, contentId);
                List<String> nextDistractors = manualDistractors == null
                        ? List.of() : manualDistractors;
                if (!previousDistractors.equals(nextDistractors)) {
                    QuestionCacheDao.replaceManualDistractors(c, contentId, nextDistractors);
                }
                updateDifficulties(c, contentId, difficulties);
                updateSceneMedia(c, contentId, replacements);
                if (wasActive != active) {
                    QuestionCacheDao.setEnabledForContent(c, contentId, active);
                }
                LogDao.insert(adminId, "asset_updated", "asset",
                        "Updated asset #" + contentId + " (" + title + ")");
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static void replaceGenres(Connection c, int contentId, String contentType,
                                      List<String> genres) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM content_genre WHERE content_id = ?")) {
            ps.setInt(1, contentId);
            ps.executeUpdate();
        }
        if (genres == null || genres.isEmpty()) {
            return;
        }
        for (String genre : genres) {
            if (genre == null || genre.isBlank()) {
                continue;
            }
            String name = genre.trim();
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO genre (content_type, genre_name) VALUES (?, ?)")) {
                ps.setString(1, contentType);
                ps.setString(2, name);
                ps.executeUpdate();
            }
            int genreId = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT genre_id FROM genre WHERE content_type = ? AND genre_name = ? "
                            + "ORDER BY genre_id LIMIT 1")) {
                ps.setString(1, contentType);
                ps.setString(2, name);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        genreId = rs.getInt(1);
                    }
                }
            }
            if (genreId > 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT IGNORE INTO content_genre (content_id, genre_id) VALUES (?, ?)")) {
                    ps.setInt(1, contentId);
                    ps.setInt(2, genreId);
                    ps.executeUpdate();
                }
            }
        }
    }

    private static void replaceHints(Connection c, int contentId, List<String> hints)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM hint WHERE content_id = ?")) {
            ps.setInt(1, contentId);
            ps.executeUpdate();
        }
        if (hints == null || hints.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO hint (content_id, hint_order, hint_text, created_at)
                VALUES (?, ?, ?, NOW())
                """)) {
            int order = 1;
            for (String hint : hints) {
                if (hint == null || hint.isBlank()) {
                    continue;
                }
                ps.setInt(1, contentId);
                ps.setInt(2, order++);
                ps.setString(3, hint.trim());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void updateDifficulties(Connection c, int contentId, List<Integer> difficulties)
            throws SQLException {
        if (difficulties == null || difficulties.isEmpty()) {
            return;
        }
        List<SceneMedia> scenes = sceneMedia(c, contentId);
        if (scenes.size() != difficulties.size()) {
            throw new SQLException("This asset's scene layout changed. Reopen the edit form.");
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE scene SET difficulty_level = ? WHERE scene_id = ? AND content_id = ?")) {
            for (int i = 0; i < scenes.size(); i++) {
                Integer level = difficulties.get(i);
                ps.setInt(1, level == null || level < 1 ? 1 : Math.min(level, 5));
                ps.setInt(2, scenes.get(i).sceneId());
                ps.setInt(3, contentId);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void updateSceneMedia(Connection c, int contentId,
                                         List<SceneReplacement> replacements)
            throws SQLException {
        if (replacements == null || replacements.isEmpty()) {
            return;
        }
        List<SceneMedia> scenes = sceneMedia(c, contentId);
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE scene SET file_path = ?, duration_seconds = ? "
                        + "WHERE scene_id = ? AND content_id = ?")) {
            for (SceneReplacement replacement : replacements) {
                boolean belongs = false;
                for (SceneMedia scene : scenes) {
                    if (scene.sceneId() == replacement.sceneId()) {
                        belongs = true;
                        break;
                    }
                }
                if (!belongs || replacement.filePath() == null
                        || replacement.filePath().isBlank()) {
                    throw new SQLException(
                            "This asset's scene layout changed. Reopen the edit form.");
                }
                ps.setString(1, replacement.filePath());
                Double duration = replacement.durationSeconds();
                if (duration != null && duration > 0) {
                    BigDecimal value = BigDecimal.valueOf(duration)
                            .setScale(1, RoundingMode.HALF_UP)
                            .min(BigDecimal.valueOf(999.9));
                    ps.setBigDecimal(2, value);
                } else {
                    ps.setNull(2, Types.DECIMAL);
                }
                ps.setInt(3, replacement.sceneId());
                ps.setInt(4, contentId);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public static RestoreData restoreData(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            EnrichmentSchema.ensure(c);
            String sql = """
                    SELECT c.content_type, c.title, c.category, c.poster_file,
                           (SELECT g.genre_name
                              FROM content_genre cg JOIN genre g ON g.genre_id = cg.genre_id
                             WHERE cg.content_id = c.content_id
                             ORDER BY g.genre_id LIMIT 1) AS genre
                      FROM content c
                     WHERE c.content_id = ? AND c.deleted_at IS NOT NULL
                       AND c.cleared_at IS NULL
                    """;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("This asset is not marked as deleted.");
                    }
                    List<String> hints = new ArrayList<>();
                    try (PreparedStatement hintQuery = c.prepareStatement(
                            "SELECT hint_text FROM hint WHERE content_id = ? ORDER BY hint_order")) {
                        hintQuery.setInt(1, contentId);
                        try (ResultSet hintRows = hintQuery.executeQuery()) {
                            while (hintRows.next()) {
                                hints.add(hintRows.getString(1));
                            }
                        }
                    }
                    return new RestoreData(rs.getString("content_type"), rs.getString("title"),
                            rs.getString("category"), rs.getString("genre"), hints,
                            sceneMedia(c, contentId), rs.getString("poster_file"),
                            QuestionCacheDao.findManualDistractors(c, contentId));
                }
            }
        }
    }

    public static List<SceneMedia> sceneMedia(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            return sceneMedia(c, contentId);
        }
    }

    public static boolean restore(int contentId, int adminId, String title,
                                  List<String> replacementPaths, List<Double> durations)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            c.setAutoCommit(false);
            try {
                List<SceneMedia> scenes = sceneMedia(c, contentId);
                if (scenes.size() != replacementPaths.size()
                        || scenes.size() != durations.size()) {
                    throw new SQLException("Select a replacement file for every existing scene.");
                }
                int restored;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE content SET deleted_at = NULL, is_active = 0, updated_at = NOW() "
                                + "WHERE content_id = ? AND deleted_at IS NOT NULL "
                                + "AND cleared_at IS NULL")) {
                    ps.setInt(1, contentId);
                    restored = ps.executeUpdate();
                }
                if (restored == 0) {
                    c.rollback();
                    return false;
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE scene SET file_path = ?, duration_seconds = ? "
                                + "WHERE scene_id = ? AND content_id = ?")) {
                    for (int i = 0; i < scenes.size(); i++) {
                        ps.setString(1, replacementPaths.get(i));
                        Double duration = durations.get(i);
                        if (duration != null && duration > 0) {
                            BigDecimal value = BigDecimal.valueOf(duration)
                                    .setScale(1, RoundingMode.HALF_UP)
                                    .min(BigDecimal.valueOf(999.9));
                            ps.setBigDecimal(2, value);
                        } else {
                            ps.setNull(2, Types.DECIMAL);
                        }
                        ps.setInt(3, scenes.get(i).sceneId());
                        ps.setInt(4, contentId);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                QuestionCacheDao.restoreForContent(c, contentId, false);
                LogDao.insert(adminId, "asset_restored", "asset",
                        "Restored asset #" + contentId + " (" + title + ") as inactive.");
                c.commit();
                return true;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static List<SceneMedia> sceneMedia(Connection c, int contentId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT scene_id, difficulty_level, file_path FROM scene "
                        + "WHERE content_id = ? ORDER BY scene_id")) {
            ps.setInt(1, contentId);
            List<SceneMedia> scenes = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    scenes.add(new SceneMedia(rs.getInt(1), rs.getInt(2), rs.getString(3)));
                }
            }
            return scenes;
        }
    }

    /**
     * Clears a removed asset from the admin console and the system while
     * keeping its database row. Cleared rows no longer appear in the Removed
     * view or any normal asset view.
     */
    public static boolean clear(int contentId, int adminId, String title) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            c.setAutoCommit(false);
            try {
                int changed;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE content SET cleared_at = NOW(), is_active = 0, updated_at = NOW() "
                                + "WHERE content_id = ? AND deleted_at IS NOT NULL "
                                + "AND cleared_at IS NULL")) {
                    ps.setInt(1, contentId);
                    changed = ps.executeUpdate();
                }
                if (changed > 0) {
                    QuestionCacheDao.softDeleteForContent(c, contentId);
                    LogDao.insert(adminId, "asset_cleared", "asset",
                            "Cleared removed asset #" + contentId + " (" + title
                                    + ") from the admin console and system");
                }
                c.commit();
                return changed > 0;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public static boolean delete(int contentId, int adminId, String title) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            ensureDeletedAt(c);
            c.setAutoCommit(false);
            try {
                int changed;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE content SET deleted_at = NOW(), is_active = 0, updated_at = NOW() "
                                + "WHERE content_id = ? AND deleted_at IS NULL "
                                + "AND cleared_at IS NULL")) {
                    ps.setInt(1, contentId);
                    changed = ps.executeUpdate();
                }
                if (changed > 0) {
                    QuestionCacheDao.softDeleteForContent(c, contentId);
                    LogDao.insert(adminId, "asset_deleted", "asset",
                            "Archived asset #" + contentId + " (" + title
                                    + ") and retained game history.");
                }
                c.commit();
                return changed > 0;
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    static void ensureDeletedAt(Connection connection) throws SQLException {
        if (deletedAtReady) {
            return;
        }
        synchronized (AssetAdminDao.class) {
            if (deletedAtReady) {
                return;
            }
            if (!columnExists(connection, "content", "deleted_at")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "ALTER TABLE content ADD COLUMN deleted_at TIMESTAMP NULL DEFAULT NULL")) {
                    ps.executeUpdate();
                }
            }
            if (!columnExists(connection, "content", "cleared_at")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "ALTER TABLE content ADD COLUMN cleared_at TIMESTAMP NULL DEFAULT NULL")) {
                    ps.executeUpdate();
                }
            }
            if (columnExists(connection, "content", "is_deleted")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "UPDATE content SET deleted_at = COALESCE(updated_at, NOW()), is_active = 0 "
                                + "WHERE is_deleted = 1 AND deleted_at IS NULL")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "ALTER TABLE content DROP COLUMN is_deleted")) {
                    ps.executeUpdate();
                }
            }
            if (tableExists(connection, "admin_deleted_asset")) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "UPDATE content c JOIN admin_deleted_asset d "
                                + "ON d.content_id = c.content_id "
                                + "SET c.deleted_at = COALESCE(d.deleted_at, NOW()), c.is_active = 0 "
                                + "WHERE c.deleted_at IS NULL")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement(
                        "DROP TABLE admin_deleted_asset")) {
                    ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE scene SET file_path = REPLACE(file_path, "
                            + "'/assets/clips/LordOfTheRings/', "
                            + "'/assets/VideoFiles/LordOfTheRings/') "
                            + "WHERE file_path LIKE '/assets/clips/LordOfTheRings/%'")) {
                ps.executeUpdate();
            }
            deletedAtReady = true;
        }
    }

    private static boolean columnExists(Connection connection, String table, String column)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? "
                        + "AND COLUMN_NAME = ?")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean tableExists(Connection connection, String table) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM information_schema.TABLES "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }

    private static String capitalize(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        String lower = value.toLowerCase();
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String valueOrDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static String difficulties(String csv) {
        if (csv == null || csv.isBlank()) {
            return "—";
        }
        return csv.replace(",", " · ");
    }

    private static String duration(BigDecimal seconds) {
        if (seconds == null || seconds.doubleValue() <= 0) {
            return "—";
        }
        long total = Math.round(seconds.doubleValue());
        return (total / 60) + ":" + String.format("%02d", total % 60);
    }
}
