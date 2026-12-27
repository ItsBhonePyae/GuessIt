package MainApp.dao;

import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Read-only queries behind the lobby history page. */
public final class MatchHistoryDao {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.ENGLISH);

    /** One played round: which movie, how it went and what it earned. */
    public record RoundRow(int roundNumber, int contentId, String title, String posterFile,
                           boolean correct, boolean skipped, int points, int hintsUsed,
                           int scenesViewed, Integer timeTakenMs) {
    }

    /** One finished match with all of its rounds. */
    public record MatchRow(long matchId, String contentType, String answerMode, String status,
                           int totalRounds, int correctRounds, int totalScore,
                           String startedAt, String endedAt, List<RoundRow> rounds) {
    }

    private MatchHistoryDao() {
    }

    /**
     * The newest finished matches of one player, each with its rounds.
     * Two queries in total (matches + rounds), never one query per match.
     */
    public static List<MatchRow> recentMatches(int userId, int limit) throws SQLException {
        return recentMatches(userId, limit, null);
    }

    /**
     * Same as {@link #recentMatches(int, int)}, optionally narrowed to one
     * content type ({@code movie} or {@code song}). A null/blank type or
     * {@code all} keeps every mode.
     */
    public static List<MatchRow> recentMatches(int userId, int limit, String contentType)
            throws SQLException {
        boolean filterType = contentType != null && !contentType.isBlank()
                && !"all".equalsIgnoreCase(contentType);
        String matchSql = """
                SELECT match_id, content_type, answer_mode, game_status, total_rounds,
                       correct_rounds, total_score, started_at, ended_at
                  FROM game_match
                 WHERE user_id = ? AND ended_at IS NOT NULL AND game_status = 'completed'
                   AND content_type <> 'daily'
                   AND NOT (content_type = 'movie' AND EXISTS (
                        SELECT 1
                          FROM game_round gr
                          JOIN content gc ON gc.content_id = gr.content_id
                         WHERE gr.match_id = game_match.match_id
                           AND gc.content_type <> 'movie'))
                """
                + (filterType ? "   AND content_type = ?\n" : "")
                + """
                 ORDER BY ended_at DESC
                 LIMIT ?
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(matchSql)) {
            int param = 1;
            ps.setInt(param++, userId);
            if (filterType) {
                ps.setString(param++, contentType.trim().toLowerCase(Locale.ROOT));
            }
            ps.setInt(param, Math.max(1, limit));

            List<MatchRow> matches = new ArrayList<>();
            List<Long> matchIds = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long matchId = rs.getLong("match_id");
                    matchIds.add(matchId);
                    matches.add(new MatchRow(matchId,
                            rs.getString("content_type"), rs.getString("answer_mode"),
                            rs.getString("game_status"), rs.getInt("total_rounds"),
                            rs.getInt("correct_rounds"), rs.getInt("total_score"),
                            stamp(rs.getTimestamp("started_at")),
                            stamp(rs.getTimestamp("ended_at")), List.of()));
                }
            }
            if (matches.isEmpty()) {
                return matches;
            }

            Map<Long, List<RoundRow>> rounds = loadRounds(c, matchIds);
            List<MatchRow> result = new ArrayList<>(matches.size());
            for (MatchRow match : matches) {
                result.add(new MatchRow(match.matchId(), match.contentType(),
                        match.answerMode(), match.status(), match.totalRounds(),
                        match.correctRounds(), match.totalScore(), match.startedAt(),
                        match.endedAt(),
                        List.copyOf(rounds.getOrDefault(match.matchId(), List.of()))));
            }
            return result;
        }
    }

    private static Map<Long, List<RoundRow>> loadRounds(Connection c, List<Long> matchIds)
            throws SQLException {
        String placeholders = String.join(",",
                Collections.nCopies(matchIds.size(), "?"));
        String sql = "SELECT r.match_id, r.round_number, r.content_id, c.title, c.poster_file, "
                + "r.is_correct, r.skipped, r.points_earned, r.hints_used, r.scenes_viewed, "
                + "r.time_taken_ms "
                + "FROM game_round r "
                + "LEFT JOIN content c ON c.content_id = r.content_id "
                + "WHERE r.match_id IN (" + placeholders + ") "
                // One row per round: an interrupted round can have an older
                // unfinished row next to the finished one, so prefer the row
                // that ended (newest first as the tie-breaker).
                + "AND r.round_id = (SELECT r2.round_id FROM game_round r2 "
                + "WHERE r2.match_id = r.match_id AND r2.round_number = r.round_number "
                + "ORDER BY (r2.ended_at IS NOT NULL) DESC, r2.round_id DESC LIMIT 1) "
                + "ORDER BY r.match_id, r.round_number";

        Map<Long, List<RoundRow>> rounds = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < matchIds.size(); i++) {
                ps.setLong(i + 1, matchIds.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rounds.computeIfAbsent(rs.getLong("match_id"),
                            key -> new ArrayList<>()).add(new RoundRow(
                            rs.getInt("round_number"), rs.getInt("content_id"),
                            rs.getString("title"), rs.getString("poster_file"),
                            rs.getBoolean("is_correct"), rs.getBoolean("skipped"),
                            rs.getInt("points_earned"), rs.getInt("hints_used"),
                            rs.getInt("scenes_viewed"),
                            (Integer) rs.getObject("time_taken_ms")));
                }
            }
        }
        return rounds;
    }

    private static String stamp(Timestamp timestamp) {
        return timestamp == null ? "" : STAMP.format(timestamp.toLocalDateTime());
    }
}
