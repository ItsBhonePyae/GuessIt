package MainApp.dao;

import MainApp.model.MatchConfig;
import MainApp.util.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

/** Persists matches, rounds, guesses, reports and player stats. */
public final class MatchDao {
    private MatchDao() {
    }

    public static long startMatch(int userId, MatchConfig config, String mode)
            throws SQLException {
        String sql = """
                INSERT INTO game_match
                    (user_id, content_type, answer_mode, game_status, total_rounds,
                     correct_rounds, total_score, total_exp_earned, hints_used,
                     best_streak, started_at)
                VALUES (?, ?, ?, 'in_progress', ?, 0, 0, 0, 0, 0, NOW())
                """;
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, userId);
            ps.setString(2, config.contentType());
            ps.setString(3, mode);
            ps.setInt(4, config.rounds());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    public static long logRound(long matchId, int number, int contentId, Integer sceneId,
                                int scenesViewed, int hintsUsed, boolean correct,
                                int points, int exp, int timeMs) throws SQLException {
        String sql = """
                INSERT INTO game_round
                    (match_id, round_number, content_id, scene_id, scenes_viewed,
                     hints_used, is_correct, skipped, points_earned, exp_earned,
                     time_taken_ms, started_at, ended_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, NOW(), NOW())
                """;
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, matchId);
            ps.setInt(2, number);
            ps.setInt(3, contentId);
            if (sceneId == null) {
                ps.setNull(4, java.sql.Types.INTEGER);
            } else {
                ps.setInt(4, sceneId);
            }
            ps.setInt(5, scenesViewed);
            ps.setInt(6, hintsUsed);
            ps.setInt(7, correct ? 1 : 0);
            ps.setInt(8, points);
            ps.setInt(9, exp);
            ps.setInt(10, timeMs);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    public static void logGuess(long roundId, String guess, Integer guessContentId,
                                boolean correct) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO round_guess(round_id, guess_text, guess_content_id, "
                             + "is_correct, created_at) VALUES (?, ?, ?, ?, NOW())")) {
            ps.setLong(1, roundId);
            ps.setString(2, guess);
            if (guessContentId == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
            } else {
                ps.setInt(3, guessContentId);
            }
            ps.setInt(4, correct ? 1 : 0);
            ps.executeUpdate();
        }
    }

    public static void finishMatch(long matchId, int correctRounds, int score, int exp,
                                   int hints, int streak, int durationSeconds)
            throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE game_match SET game_status = 'completed', correct_rounds = ?, "
                             + "total_score = ?, total_exp_earned = ?, hints_used = ?, "
                             + "best_streak = ?, duration_seconds = ?, ended_at = NOW() "
                             + "WHERE match_id = ?")) {
            ps.setInt(1, correctRounds);
            ps.setInt(2, score);
            ps.setInt(3, exp);
            ps.setInt(4, hints);
            ps.setInt(5, streak);
            ps.setInt(6, durationSeconds);
            ps.setLong(7, matchId);
            ps.executeUpdate();
        }
    }

    public static void updateStats(int userId, int score, int correct, int rounds,
                                   int streak) throws SQLException {
        String sql = """
                INSERT INTO user_stats
                    (user_id, user_level, total_exp, matches_played, rounds_played,
                     rounds_correct, best_match_score, current_streak, best_streak, last_played_at)
                VALUES (?, 1, ?, 1, ?, ?, ?, ?, ?, NOW())
                ON DUPLICATE KEY UPDATE
                    total_exp = total_exp + VALUES(total_exp),
                    matches_played = matches_played + 1,
                    rounds_played = rounds_played + VALUES(rounds_played),
                    rounds_correct = rounds_correct + VALUES(rounds_correct),
                    best_match_score = GREATEST(best_match_score, VALUES(best_match_score)),
                    current_streak = VALUES(current_streak),
                    best_streak = GREATEST(best_streak, VALUES(best_streak)),
                    last_played_at = NOW()
                """;
        try (Connection c = Db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, score / 100);
            ps.setInt(3, rounds);
            ps.setInt(4, correct);
            ps.setInt(5, score);
            ps.setInt(6, streak);
            ps.setInt(7, streak);
            ps.executeUpdate();
        }
    }

    public static void report(int userId, int contentId, int sceneId, String type,
                              String message) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO user_report(user_id, content_id, scene_id, report_type, "
                             + "message, report_status, created_at) "
                             + "VALUES (?, ?, ?, ?, ?, 'pending', NOW())")) {
            ps.setInt(1, userId);
            ps.setInt(2, contentId);
            ps.setInt(3, sceneId);
            ps.setString(4, type);
            ps.setString(5, message);
            ps.executeUpdate();
        }
    }

    public static List<String> topScores(int limit) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT total_score FROM game_match WHERE game_status = 'completed' "
                             + "ORDER BY total_score DESC LIMIT ?")) {
            ps.setInt(1, limit);
            java.util.List<String> scores = new java.util.ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    scores.add(String.valueOf(rs.getInt(1)));
                }
            }
            return scores;
        }
    }
}
