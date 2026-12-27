package MainApp.dao;

import MainApp.util.DBUtil;
import MainApp.util.Levels;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * All database access for a movie match.
 *
 * <p>Reads the playable catalogue ({@code content}/{@code scene}/{@code hint})
 * and writes the match log ({@code game_match}, {@code game_round},
 * {@code round_guess}), the user statistics and problem reports.</p>
 */
public final class GameDao {

    public static final String MODE_SEARCH = "search";
    public static final String MODE_CHOICE = "multiple_choice";

    /** A scene/clip that belongs to a movie. */
    public record SceneInfo(int sceneId, int difficulty, String filePath, double durationSeconds) {
        public String fileName() {
            if (filePath == null) return "";
            int slash = Math.max(filePath.lastIndexOf('/'), filePath.lastIndexOf('\\'));
            return slash >= 0 ? filePath.substring(slash + 1) : filePath;
        }
    }

    /** A movie the player can be shown, with its ordered scenes and hints. */
    public record MovieInfo(int contentId, String title, String genre, String posterFile,
                            List<SceneInfo> scenes, List<String> hints) {
        public SceneInfo sceneAt(int index) {
            return scenes.get(Math.max(0, Math.min(index, scenes.size() - 1)));
        }
    }

    private GameDao() {
    }

    // ------------------------------------------------------------------
    //  Catalogue
    // ------------------------------------------------------------------

    /** First registered user, used as the demo player until login is wired in. */
    public static int currentUserId() {
        String sql = "SELECT user_id FROM user_tbl ORDER BY user_id LIMIT 1";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 1;
        } catch (SQLException e) {
            return 1;
        }
    }

    /** Movies that are active and have at least one active scene. */
    public static List<MovieInfo> loadPlayableMovies(String contentType) {
        return loadPlayableMovies(contentType, "all");
    }

    /** Same catalogue, optionally limited to international or domestic content. */
    public static List<MovieInfo> loadPlayableMovies(String contentType, String category) {
        boolean filtered = isCategory(category);
        boolean celebrity = "celebrity".equalsIgnoreCase(contentType);
        String sql = """
                SELECT c.content_id, c.title, c.poster_file,
                       (SELECT g.genre_name
                          FROM content_genre cg JOIN genre g ON g.genre_id = cg.genre_id
                         WHERE cg.content_id = c.content_id
                         ORDER BY g.genre_id LIMIT 1) AS genre_name
                  FROM content c
                 WHERE c.content_type = ? AND c.is_active = 1
                """ + (celebrity
                        ? " AND c.poster_file IS NOT NULL AND c.poster_file <> '' "
                        : " AND EXISTS (SELECT 1 FROM scene s WHERE s.content_id = c.content_id AND s.is_active = 1) ")
                + (filtered ? " AND c.category = ? " : "")
                + " ORDER BY c.title";
        List<MovieInfo> movies = new ArrayList<>();
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, contentType);
            if (filtered) {
                ps.setString(2, category.toLowerCase(Locale.ROOT));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("content_id");
                    String title = rs.getString("title");
                    String genre = rs.getString("genre_name");
                    movies.add(new MovieInfo(id, title, genre, rs.getString("poster_file"),
                            loadScenes(c, id), loadHints(c, id)));
                }
            }
        } catch (SQLException e) {
            System.err.println("Could not load movies: " + e.getMessage());
        }
        return movies;
    }

    /** How many playable items one category has, without loading their scenes. */
    public static int countPlayableMovies(String contentType, String category) {
        boolean filtered = isCategory(category);
        boolean celebrity = "celebrity".equalsIgnoreCase(contentType);
        String sql = """
                SELECT COUNT(*)
                  FROM content c
                 WHERE c.content_type = ? AND c.is_active = 1
                """ + (celebrity
                        ? " AND c.poster_file IS NOT NULL AND c.poster_file <> '' "
                        : " AND EXISTS (SELECT 1 FROM scene s WHERE s.content_id = c.content_id AND s.is_active = 1) ")
                + (filtered ? " AND c.category = ? " : "");
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, contentType);
            if (filtered) {
                ps.setString(2, category.toLowerCase(Locale.ROOT));
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            System.err.println("Could not count movies: " + e.getMessage());
            return 0;
        }
    }

    private static boolean isCategory(String category) {
        return "international".equalsIgnoreCase(category)
                || "domestic".equalsIgnoreCase(category);
    }

    private static List<SceneInfo> loadScenes(Connection c, int contentId) throws SQLException {
        String sql = """
                SELECT scene_id, difficulty_level, file_path, duration_seconds
                  FROM scene
                 WHERE content_id = ? AND is_active = 1
                 ORDER BY difficulty_level DESC, scene_id
                """;
        List<SceneInfo> scenes = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    scenes.add(new SceneInfo(
                            rs.getInt("scene_id"),
                            rs.getInt("difficulty_level"),
                            rs.getString("file_path"),
                            rs.getDouble("duration_seconds")));
                }
            }
        }
        return scenes;
    }

    private static List<String> loadHints(Connection c, int contentId) throws SQLException {
        String sql = "SELECT hint_text FROM hint WHERE content_id = ? ORDER BY hint_order";
        List<String> hints = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String text = rs.getString(1);
                    if (text != null && !text.isBlank()) hints.add(text.trim());
                }
            }
        }
        return hints;
    }

    /**
     * Titles used as wrong answers in multiple-choice mode. The database comes
     * first; when there are not enough rows yet, poster file names fill the gap
     * so the mode still works with a small catalogue.
     */
    public static List<String> loadChoiceTitles(String contentType, int minimum) {
        Set<String> titles = new LinkedHashSet<>();
        String sql = "SELECT title FROM content WHERE content_type = ? AND is_active = 1 ORDER BY title";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, contentType);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String t = rs.getString(1);
                    if (t != null && !t.isBlank()) titles.add(t.trim());
                }
            }
        } catch (SQLException e) {
            System.err.println("Could not load choice titles: " + e.getMessage());
        }

        if (titles.size() < minimum && "movie".equals(contentType)) {
            titles.addAll(posterTitles());
        }
        return new ArrayList<>(titles);
    }

    private static List<String> posterTitles() {
        List<String> out = new ArrayList<>();
        for (String folder : new String[]{"/assets/posters", "/assets/the movie posters"}) {
            for (String name : listResourceNames(folder)) {
                String title = prettyTitle(name);
                if (!title.isBlank() && !out.contains(title)) out.add(title);
            }
        }
        return out;
    }

    private static List<String> listResourceNames(String folder) {
        List<String> names = new ArrayList<>();
        URL url = GameDao.class.getResource(folder);
        if (url != null && "file".equalsIgnoreCase(url.getProtocol())) {
            try (Stream<Path> files = Files.list(Path.of(url.toURI()))) {
                files.filter(Files::isRegularFile)
                        .map(p -> p.getFileName().toString())
                        .sorted()
                        .forEach(names::add);
                return names;
            } catch (Exception ignored) {
                // fall through to the source-tree lookup
            }
        }
        Path source = Path.of("src/main/resources" + folder);
        if (Files.isDirectory(source)) {
            try (Stream<Path> files = Files.list(source)) {
                files.filter(Files::isRegularFile)
                        .map(p -> p.getFileName().toString())
                        .sorted()
                        .forEach(names::add);
            } catch (Exception ignored) {
                // nothing else we can do
            }
        }
        return names;
    }

    private static String prettyTitle(String fileName) {
        String base = fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.replaceAll("_ver\\d+$", "");
        base = base.replace('_', ' ').replace('-', ' ').trim();
        if (base.isEmpty()) return "";
        String[] words = base.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.substring(0, 1).toUpperCase(Locale.ROOT))
              .append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    //  Match / round log
    // ------------------------------------------------------------------

    public static long startMatch(int userId, String mode, int totalRounds, String contentType)
            throws SQLException {
        String sql = """
                INSERT INTO game_match
                    (user_id, content_type, answer_mode, game_status, total_rounds,
                     correct_rounds, total_score, total_exp_earned, hints_used, best_streak,
                     session_id)
                VALUES (?, ?, ?, 'in_progress', ?, 0, 0, 0, 0, 0, ?)
                """;
        try (Connection c = DBUtil.getConnection()) {
            GameSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                long sessionId = createMatchSession(c, userId);
                try (PreparedStatement ps = c.prepareStatement(sql,
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, userId);
                    ps.setString(2, normalizeContentType(contentType));
                    ps.setString(3, mode);
                    ps.setInt(4, totalRounds);
                    ps.setLong(5, sessionId);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            long matchId = keys.getLong(1);
                            c.commit();
                            return matchId;
                        }
                    }
                }
                c.rollback();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        throw new SQLException("Could not create the match row");
    }

    private static String normalizeContentType(String contentType) {
        if ("song".equalsIgnoreCase(contentType)) return "song";
        if ("celebrity".equalsIgnoreCase(contentType)) return "celebrity";
        if ("daily".equalsIgnoreCase(contentType)) return "daily";
        return "movie";
    }

    /** A user_session row of type 'match'; its token is opaque and never reused. */
    private static long createMatchSession(Connection c, int userId) throws SQLException {
        byte[] bytes = new byte[24];
        new java.security.SecureRandom().nextBytes(bytes);
        String opaque = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bytes);
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO user_session(user_id, token_hash, device_name, last_used_at, "
                        + "expired_at, session_type) VALUES (?, ?, ?, NOW(), "
                        + "DATE_ADD(NOW(), INTERVAL 1 DAY), 'match')",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, userId);
            ps.setString(2, opaque);
            ps.setString(3, "GuessIt desktop");
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    /** Ends the previous match session and starts a fresh one for a resumed run. */
    public static void rotateMatchSession(long matchId, int userId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            GameSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                try (PreparedStatement revoke = c.prepareStatement(
                        "UPDATE user_session SET revoked_at = NOW() "
                                + "WHERE session_id = (SELECT session_id FROM game_match "
                                + "WHERE match_id = ?) AND revoked_at IS NULL")) {
                    revoke.setLong(1, matchId);
                    revoke.executeUpdate();
                }
                long sessionId = createMatchSession(c, userId);
                try (PreparedStatement update = c.prepareStatement(
                        "UPDATE game_match SET session_id = ? WHERE match_id = ?")) {
                    update.setLong(1, sessionId);
                    update.setLong(2, matchId);
                    update.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Stores the progress needed to continue this match after a restart. */
    public static void saveResumeState(long matchId, String state) throws SQLException {
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE game_match SET resume_state = ? WHERE match_id = ?")) {
            ps.setString(1, state);
            ps.setLong(2, matchId);
            ps.executeUpdate();
        }
    }

    /** An unfinished match belonging to the account, or null. */
    public record ResumableMatch(long matchId, String contentType, String resumeState) {
    }

    public static ResumableMatch resumableMatch(int userId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            GameSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT match_id, content_type, resume_state
                      FROM game_match
                     WHERE user_id = ? AND game_status = 'in_progress'
                       AND resume_state IS NOT NULL
                     ORDER BY started_at DESC LIMIT 1
                    """)) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next()
                            ? new ResumableMatch(rs.getLong(1), rs.getString(2), rs.getString(3))
                            : null;
                }
            }
        }
    }

    public static long startRound(long matchId, int roundNumber, int contentId, int sceneId)
            throws SQLException {
        String sql = """
                INSERT INTO game_round
                    (match_id, round_number, content_id, scene_id, scenes_viewed,
                     hints_used, is_correct, skipped, points_earned, exp_earned)
                VALUES (?, ?, ?, ?, 1, 0, 0, 0, 0, 0)
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, matchId);
            ps.setInt(2, roundNumber);
            ps.setInt(3, contentId);
            if (sceneId > 0) ps.setInt(4, sceneId); else ps.setNull(4, Types.INTEGER);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getLong(1);
            }
        }
        throw new SQLException("Could not create the round row");
    }

    /**
     * The unfinished row of a round, or 0. Resuming a match reuses it instead
     * of logging the same round twice.
     */
    public static long openRound(long matchId, int roundNumber) throws SQLException {
        String sql = """
                SELECT round_id FROM game_round
                 WHERE match_id = ? AND round_number = ? AND ended_at IS NULL
                 ORDER BY round_id DESC LIMIT 1
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, matchId);
            ps.setInt(2, roundNumber);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public static void finishRound(long roundId, int sceneId, int scenesViewed, int hintsUsed,
                                   boolean correct, boolean skipped, int points, int exp,
                                   int timeTakenMs) throws SQLException {
        String sql = """
                UPDATE game_round
                   SET scene_id = ?, scenes_viewed = ?, hints_used = ?, is_correct = ?,
                       skipped = ?, points_earned = ?, exp_earned = ?, time_taken_ms = ?,
                       ended_at = NOW()
                 WHERE round_id = ?
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            if (sceneId > 0) ps.setInt(1, sceneId); else ps.setNull(1, Types.INTEGER);
            ps.setInt(2, scenesViewed);
            ps.setInt(3, hintsUsed);
            ps.setBoolean(4, correct);
            ps.setBoolean(5, skipped);
            ps.setInt(6, points);
            ps.setInt(7, exp);
            if (timeTakenMs > 0) ps.setInt(8, timeTakenMs); else ps.setNull(8, Types.INTEGER);
            ps.setLong(9, roundId);
            ps.executeUpdate();
        }
    }

    public static void saveGuess(long roundId, String guessText, Integer guessContentId,
                                 boolean correct) throws SQLException {
        String sql = """
                INSERT INTO round_guess (round_id, guess_text, guess_content_id, is_correct)
                VALUES (?, ?, ?, ?)
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, roundId);
            if (guessText == null || guessText.isBlank()) ps.setNull(2, Types.VARCHAR);
            else ps.setString(2, guessText.trim());
            if (guessContentId == null) ps.setNull(3, Types.INTEGER);
            else ps.setInt(3, guessContentId);
            ps.setBoolean(4, correct);
            ps.executeUpdate();
        }
    }

    public static void finishMatch(long matchId, int correctRounds, int totalScore, int totalExp,
                                   int hintsUsed, int bestStreak, int durationSeconds)
            throws SQLException {
        String sql = """
                UPDATE game_match
                   SET game_status = 'completed', correct_rounds = ?, total_score = ?,
                       total_exp_earned = ?, hints_used = ?, best_streak = ?,
                       duration_seconds = ?, ended_at = NOW(), resume_state = NULL
                 WHERE match_id = ?
                """;
        try (Connection c = DBUtil.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, correctRounds);
                ps.setInt(2, totalScore);
                ps.setInt(3, totalExp);
                ps.setInt(4, hintsUsed);
                ps.setInt(5, bestStreak);
                ps.setInt(6, durationSeconds);
                ps.setLong(7, matchId);
                ps.executeUpdate();
            }
            revokeMatchSession(c, matchId);
        }
    }

    public static void abandonMatch(long matchId) {
        String sql = "UPDATE game_match SET game_status = 'abandoned', resume_state = NULL, "
                + "ended_at = NOW() WHERE match_id = ?";
        try (Connection c = DBUtil.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setLong(1, matchId);
                ps.executeUpdate();
            }
            revokeMatchSession(c, matchId);
        } catch (SQLException e) {
            System.err.println("Could not abandon match: " + e.getMessage());
        }
    }

    /** Ends the 'match' user_session that belongs to this match. */
    private static void revokeMatchSession(Connection c, long matchId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE user_session SET revoked_at = NOW() "
                        + "WHERE session_id = (SELECT session_id FROM game_match "
                        + "WHERE match_id = ?) AND revoked_at IS NULL")) {
            ps.setLong(1, matchId);
            ps.executeUpdate();
        }
    }

    /** Updates the aggregate row in {@code user_stats} after a finished match. */
    public static void updateUserStats(int userId, int roundsPlayed, int roundsCorrect,
                                       int bestMatchScore, int finalStreak, int bestStreak,
                                       int totalExp) throws SQLException {
        String sql = """
                INSERT INTO user_stats
                    (user_id, matches_played, rounds_played, rounds_correct, best_match_score,
                     current_streak, best_streak, user_level, total_exp, last_played_at)
                VALUES (?, 1, ?, ?, ?, ?, ?, ?, ?, NOW())
                ON DUPLICATE KEY UPDATE
                    matches_played = matches_played + 1,
                    rounds_played = rounds_played + VALUES(rounds_played),
                    rounds_correct = rounds_correct + VALUES(rounds_correct),
                    best_match_score = GREATEST(best_match_score, VALUES(best_match_score)),
                    current_streak = VALUES(current_streak),
                    best_streak = GREATEST(best_streak, VALUES(best_streak)),
                    user_level = GREATEST(1, (total_exp + VALUES(total_exp)) DIV 10000),
                    total_exp = total_exp + VALUES(total_exp),
                    last_played_at = NOW()
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, roundsPlayed);
            ps.setInt(3, roundsCorrect);
            ps.setInt(4, bestMatchScore);
            ps.setInt(5, finalStreak);
            ps.setInt(6, bestStreak);
            ps.setInt(7, Levels.levelFor(totalExp));
            ps.setInt(8, totalExp);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------
    //  Reports
    // ------------------------------------------------------------------

    public static void insertReport(int userId, Integer contentId, Integer sceneId,
                                    String reportType, String message) throws SQLException {
        String sql = """
                INSERT INTO user_report
                    (user_id, content_id, scene_id, report_type, message, report_status)
                VALUES (?, ?, ?, ?, ?, 'pending')
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            if (contentId == null) ps.setNull(2, Types.INTEGER); else ps.setInt(2, contentId);
            if (sceneId == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, sceneId);
            ps.setString(4, reportType);
            ps.setString(5, message == null ? "" : message.trim());
            ps.executeUpdate();
        }
    }
}
