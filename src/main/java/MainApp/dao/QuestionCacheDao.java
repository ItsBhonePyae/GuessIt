package MainApp.dao;

import MainApp.util.DBUtil;
import MainApp.util.Normalization;
import MainApp.util.OptionOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Persistent, content-scoped live-search question cache. Each content row owns
 * one or more reusable question variants; rows are generated only on the admin
 * side and are never deleted after a player answers. Content lifecycle changes
 * enable, disable or soft-delete the rows instead.
 */
public final class QuestionCacheDao {

    public static final int OPTION_COUNT = 6;
    public static final int MANUAL_DISTRACTOR_COUNT = 5;
    public static final String PROVIDER_MANUAL = "manual";

    private static final Set<String> PROVIDERS =
            Set.of("tmdb", "genius", "itunes", "wikidata", PROVIDER_MANUAL);

    private QuestionCacheDao() {
    }

    /** One option saved with its (server-only) provider identity. */
    public record OptionRow(int position, String title, String subtitle,
                            String provider, String externalValue) {
    }

    /** One question variant ready to be saved for a content row. */
    public record VariantInput(String difficulty, int correctPosition,
                               List<OptionRow> options) {
    }

    /** Loaded cached question including server-only provider identities. */
    public record CachedQuestion(long cacheId, int contentId, int variantNumber,
                                 String difficulty, int correctPosition,
                                 boolean active, boolean deleted,
                                 List<OptionRow> options) {
        public CachedQuestion {
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    /** Outcome of one answer transaction. */
    public record AnswerOutcome(boolean applied, boolean correct, int correctPosition,
                                int pointsAwarded, int expAwarded, String message) {
        public static AnswerOutcome rejected(String message) {
            return new AnswerOutcome(false, false, 0, 0, 0,
                    message == null ? "" : message);
        }
    }

    /**
     * Replaces the active cache variants of one content row in a single
     * transaction. Previous variants are soft-deleted (not removed) so rounds
     * already bound to them can still be answered and audited.
     */
    public static int replaceVariants(int contentId, List<VariantInput> variants)
            throws SQLException {
        if (contentId <= 0) {
            throw new IllegalArgumentException("A cached question needs a content row.");
        }
        if (variants == null || variants.isEmpty()) {
            throw new IllegalArgumentException("At least one question variant is required.");
        }
        for (VariantInput variant : variants) {
            validateVariant(variant);
        }

        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                boolean contentActive;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT is_active FROM content WHERE content_id = ? "
                                + "AND deleted_at IS NULL AND cleared_at IS NULL FOR UPDATE")) {
                    ps.setInt(1, contentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("Content row no longer exists.");
                        }
                        contentActive = rs.getInt(1) == 1;
                    }
                }
                try (PreparedStatement softDelete = c.prepareStatement("""
                        UPDATE question_cache
                           SET is_active = 0, deleted_at = NOW()
                         WHERE content_id = ? AND deleted_at IS NULL
                        """)) {
                    softDelete.setInt(1, contentId);
                    softDelete.executeUpdate();
                }
                int inserted = 0;
                for (int i = 0; i < variants.size(); i++) {
                    VariantInput variant = variants.get(i);
                    long cacheId = insertVariant(c, contentId, i + 1, variant, contentActive);
                    insertOptions(c, cacheId, variant.options());
                    inserted++;
                }
                c.commit();
                return inserted;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /**
     * Canonical identity of one question variant: the correct answer identity
     * plus the unordered set of six option identities. Two rows with the same
     * signature ask the same question even if their option order differs.
     */
    public static String variantSignature(List<OptionRow> options, int correctPosition) {
        if (options == null) {
            return "";
        }
        List<String> identities = new ArrayList<>();
        String answer = "";
        for (OptionRow option : options) {
            if (option == null || option.provider() == null || option.externalValue() == null) {
                continue;
            }
            String provider = normalizeProvider(option.provider());
            if (provider == null) {
                continue;
            }
            String id = provider + "|" + option.externalValue().trim();
            identities.add(id);
            if (option.position() == correctPosition) {
                answer = id;
            }
        }
        Collections.sort(identities);
        return answer + "::" + String.join(",", identities);
    }

    /**
     * Cleans duplicate active question variants across all content rows. Only
     * the lowest cache id per content/signature is kept. Unreferenced
     * duplicates are deleted; rows already bound to a round are soft-deleted
     * so that the bound round remains answerable.
     *
     * @return number of duplicate rows removed or soft-deleted
     */
    public static int deduplicateActiveVariants() throws SQLException {
        return deduplicateActiveVariants(null);
    }

    /** Cleans duplicate active variants for one content row. */
    public static int deduplicateActiveVariants(int contentId) throws SQLException {
        return deduplicateActiveVariants(Integer.valueOf(contentId));
    }

    private static int deduplicateActiveVariants(Integer contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                Map<Long, VariantRow> rows = new LinkedHashMap<>();
                String sql = contentId == null ? """
                        SELECT q.cache_id, q.content_id, q.correct_position,
                               o.option_position, o.provider, o.external_value
                          FROM question_cache q
                          JOIN question_cache_option o ON o.cache_id = q.cache_id
                         WHERE q.is_active = 1 AND q.deleted_at IS NULL
                         ORDER BY q.content_id, q.cache_id, o.option_position
                        """ : """
                        SELECT q.cache_id, q.content_id, q.correct_position,
                               o.option_position, o.provider, o.external_value
                          FROM question_cache q
                          JOIN question_cache_option o ON o.cache_id = q.cache_id
                         WHERE q.content_id = ?
                           AND q.is_active = 1 AND q.deleted_at IS NULL
                         ORDER BY q.content_id, q.cache_id, o.option_position
                        """;
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    if (contentId != null) {
                        ps.setInt(1, contentId);
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            long cacheId = rs.getLong("cache_id");
                            VariantRow row = rows.computeIfAbsent(cacheId,
                                    ignored -> new VariantRow(cacheId, 0));
                            row.contentId = rs.getInt("content_id");
                            row.correctPosition = rs.getInt("correct_position");
                            row.options.add(new OptionRow(
                                    rs.getInt("option_position"),
                                    null, null,
                                    rs.getString("provider"),
                                    rs.getString("external_value")));
                        }
                    }
                }
                Set<String> seen = new HashSet<>();
                List<Long> duplicates = new ArrayList<>();
                for (VariantRow row : rows.values()) {
                    String signature = variantSignature(row.options, row.correctPosition);
                    String key = row.contentId + "|" + signature;
                    if (!seen.add(key)) {
                        duplicates.add(row.cacheId);
                    }
                }
                int cleaned = 0;
                for (long duplicateId : duplicates) {
                    boolean bound;
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT 1 FROM game_round WHERE cache_id = ? LIMIT 1")) {
                        ps.setLong(1, duplicateId);
                        try (ResultSet rs = ps.executeQuery()) {
                            bound = rs.next();
                        }
                    }
                    if (bound) {
                        try (PreparedStatement ps = c.prepareStatement("""
                                UPDATE question_cache
                                   SET is_active = 0, deleted_at = NOW()
                                 WHERE cache_id = ?
                                """)) {
                            ps.setLong(1, duplicateId);
                            cleaned += ps.executeUpdate();
                        }
                    } else {
                        try (PreparedStatement ps = c.prepareStatement(
                                "DELETE FROM question_cache WHERE cache_id = ?")) {
                            ps.setLong(1, duplicateId);
                            cleaned += ps.executeUpdate();
                        }
                    }
                }
                c.commit();
                return cleaned;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static final class VariantRow {
        final long cacheId;
        int contentId;
        int correctPosition;
        final List<OptionRow> options = new ArrayList<>();

        VariantRow(long cacheId, int contentId) {
            this.cacheId = cacheId;
            this.contentId = contentId;
        }
    }

    private static void validateVariant(VariantInput variant) {
        if (variant == null) {
            throw new IllegalArgumentException("A question variant is required.");
        }
        if (variant.options() == null || variant.options().size() != OPTION_COUNT) {
            throw new IllegalArgumentException("A cached question needs exactly 6 options.");
        }
        if (variant.correctPosition() < 1 || variant.correctPosition() > OPTION_COUNT) {
            throw new IllegalArgumentException("Correct position must be between 1 and 6.");
        }
        Set<Integer> positions = new HashSet<>();
        Set<String> providersPerOption = new HashSet<>();
        for (OptionRow option : variant.options()) {
            if (option == null || option.position() < 1 || option.position() > OPTION_COUNT
                    || !positions.add(option.position())) {
                throw new IllegalArgumentException("Option positions must be 1..6 exactly once.");
            }
            String provider = normalizeProvider(option.provider());
            if (provider == null || option.externalValue() == null
                    || option.externalValue().isBlank()
                    || option.title() == null || option.title().isBlank()
                    || Normalization.isWikidataId(option.title())) {
                throw new IllegalArgumentException("Option provider/title is invalid.");
            }
            if (!providersPerOption.add(provider + "|" + option.externalValue().trim())) {
                throw new IllegalArgumentException("Duplicate provider identity in options.");
            }
        }
    }

    private static long insertVariant(Connection c, int contentId, int variantNumber,
                                      VariantInput variant, boolean active)
            throws SQLException {
        try (PreparedStatement insert = c.prepareStatement("""
                INSERT INTO question_cache
                    (content_id, variant_number, difficulty, correct_position,
                     generator_version, is_active, deleted_at)
                VALUES (?, ?, ?, ?, 'live-search-v1', ?, NULL)
                """, Statement.RETURN_GENERATED_KEYS)) {
            insert.setInt(1, contentId);
            insert.setInt(2, variantNumber);
            insert.setString(3, normalizeDifficulty(variant.difficulty()));
            insert.setInt(4, variant.correctPosition());
            insert.setInt(5, active ? 1 : 0);
            insert.executeUpdate();
            try (ResultSet keys = insert.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Could not insert question cache row.");
                }
                return keys.getLong(1);
            }
        }
    }

    private static void insertOptions(Connection c, long cacheId, List<OptionRow> options)
            throws SQLException {
        try (PreparedStatement insert = c.prepareStatement("""
                INSERT INTO question_cache_option
                    (cache_id, option_position, title, subtitle, provider, external_value)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            for (OptionRow option : options) {
                insert.setLong(1, cacheId);
                insert.setInt(2, option.position());
                insert.setString(3, Normalization.truncate(option.title().trim(), 255));
                String subtitle = option.subtitle() == null ? "" : option.subtitle().trim();
                if (subtitle.isEmpty()) {
                    insert.setNull(4, Types.VARCHAR);
                } else {
                    insert.setString(4, Normalization.truncate(subtitle, 255));
                }
                insert.setString(5, normalizeProvider(option.provider()));
                insert.setString(6, Normalization.truncate(
                        option.externalValue().trim(), 64));
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    /**
     * Returns the five admin-entered distractors for one content row, or an
     * empty list when the asset uses normal provider/tag question generation.
     */
    public static List<String> findManualDistractors(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return findManualDistractors(c, contentId);
        }
    }

    public static List<String> findManualDistractors(Connection c, int contentId)
            throws SQLException {
        List<String> distractors = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT title
                  FROM content_manual_distractor
                 WHERE content_id = ?
                 ORDER BY position
                """)) {
            ps.setInt(1, contentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String title = rs.getString(1);
                    if (title != null && !title.isBlank()) {
                        distractors.add(title.trim());
                    }
                }
            }
        }
        return distractors;
    }

    public static boolean hasManualDistractors(int contentId) throws SQLException {
        return !findManualDistractors(contentId).isEmpty();
    }

    /**
     * Replaces the manual distractor rows of one content row. An empty/null
     * list disables manual distractors and restores normal provider cache mode.
     */
    public static void replaceManualDistractors(Connection c, int contentId,
                                                List<String> distractors)
            throws SQLException {
        try (PreparedStatement delete = c.prepareStatement(
                "DELETE FROM content_manual_distractor WHERE content_id = ?")) {
            delete.setInt(1, contentId);
            delete.executeUpdate();
        }
        if (distractors == null || distractors.isEmpty()) {
            return;
        }
        if (distractors.size() != MANUAL_DISTRACTOR_COUNT) {
            throw new IllegalArgumentException("A manual question needs exactly 5 distractors.");
        }
        try (PreparedStatement insert = c.prepareStatement("""
                INSERT INTO content_manual_distractor (content_id, position, title)
                VALUES (?, ?, ?)
                """)) {
            for (int i = 0; i < distractors.size(); i++) {
                String title = distractors.get(i) == null ? "" : distractors.get(i).trim();
                if (title.isEmpty()) {
                    throw new IllegalArgumentException("Manual distractor " + (i + 1) + " is blank.");
                }
                insert.setInt(1, contentId);
                insert.setInt(2, i + 1);
                insert.setString(3, Normalization.truncate(title, 255));
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    /**
     * Picks a random enabled, non-deleted variant whose content is active and
     * question-eligible. No provider is ever called here.
     */
    public static CachedQuestion findServeableForContent(int contentId)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT q.cache_id, q.content_id, q.variant_number, q.difficulty,
                           q.correct_position, q.is_active, q.deleted_at
                      FROM question_cache q
                      JOIN content ct ON ct.content_id = q.content_id
                     WHERE q.content_id = ?
                       AND q.is_active = 1
                       AND q.deleted_at IS NULL
                       AND ct.is_active = 1
                       AND ct.is_question_eligible = 1
                       AND ct.deleted_at IS NULL
                       AND ct.cleared_at IS NULL
                     ORDER BY RAND()
                     LIMIT 1
                    """)) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    CachedQuestion head = readHead(rs);
                    return withOptions(c, head);
                }
            }
        }
    }

    /** Loads one cached question by id (regardless of active/deleted state). */
    public static CachedQuestion findById(long cacheId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT cache_id, content_id, variant_number, difficulty,
                           correct_position, is_active, deleted_at
                      FROM question_cache WHERE cache_id = ?
                    """)) {
                ps.setLong(1, cacheId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    CachedQuestion head = readHead(rs);
                    return withOptions(c, head);
                }
            }
        }
    }

    private static CachedQuestion readHead(ResultSet rs) throws SQLException {
        return new CachedQuestion(
                rs.getLong("cache_id"),
                rs.getInt("content_id"),
                rs.getInt("variant_number"),
                rs.getString("difficulty"),
                rs.getInt("correct_position"),
                rs.getInt("is_active") == 1,
                rs.getTimestamp("deleted_at") != null,
                List.of());
    }

    private static CachedQuestion withOptions(Connection c, CachedQuestion head)
            throws SQLException {
        List<OptionRow> options = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT option_position, title, subtitle, provider, external_value
                  FROM question_cache_option
                 WHERE cache_id = ?
                 ORDER BY option_position
                """)) {
            ps.setLong(1, head.cacheId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    options.add(new OptionRow(
                            rs.getInt("option_position"),
                            rs.getString("title"),
                            rs.getString("subtitle"),
                            rs.getString("provider"),
                            rs.getString("external_value")));
                }
            }
        }
        return new CachedQuestion(head.cacheId(), head.contentId(), head.variantNumber(),
                head.difficulty(), head.correctPosition(), head.active(), head.deleted(),
                options);
    }

    /**
     * Server-authoritative answer transaction. The round must be bound to the
     * same shared cache row; the row is verified and locked for reading but is
     * never deleted, so future matches reuse it.
     */
    public static AnswerOutcome answer(long matchId, int userId, long roundId, long cacheId,
                                       Integer selectedPosition, String guessText,
                                       boolean skipped, int sceneId, int scenesViewed,
                                       int hintsUsed, int pointsIfCorrect, int expIfCorrect,
                                       int timeTakenMs) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                Long owner;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT user_id FROM game_match WHERE match_id = ? FOR UPDATE")) {
                    ps.setLong(1, matchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        owner = rs.next() ? rs.getLong(1) : null;
                    }
                }
                if (owner == null || owner != userId) {
                    c.rollback();
                    return AnswerOutcome.rejected("Match does not belong to this player.");
                }

                int roundContentId;
                Long boundCacheId;
                String presentedOrder;
                boolean alreadyEnded;
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT content_id, cache_id, presented_order, ended_at
                          FROM game_round
                         WHERE round_id = ? AND match_id = ?
                           FOR UPDATE
                        """)) {
                    ps.setLong(1, roundId);
                    ps.setLong(2, matchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.rollback();
                            return AnswerOutcome.rejected("Round was not found.");
                        }
                        roundContentId = rs.getInt("content_id");
                        Object bound = rs.getObject("cache_id");
                        boundCacheId = bound == null ? null : rs.getLong("cache_id");
                        presentedOrder = rs.getString("presented_order");
                        alreadyEnded = rs.getTimestamp("ended_at") != null;
                    }
                }
                if (alreadyEnded) {
                    c.rollback();
                    return AnswerOutcome.rejected("Round was already answered.");
                }
                if (boundCacheId == null || boundCacheId != cacheId) {
                    c.rollback();
                    return AnswerOutcome.rejected("Question belongs to a different round.");
                }

                int cacheContentId;
                int correctPosition;
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT content_id, correct_position
                          FROM question_cache
                         WHERE cache_id = ?
                           FOR SHARE
                        """)) {
                    ps.setLong(1, cacheId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.rollback();
                            return AnswerOutcome.rejected("Question is no longer available.");
                        }
                        cacheContentId = rs.getInt("content_id");
                        correctPosition = rs.getInt("correct_position");
                    }
                }
                if (cacheContentId != roundContentId) {
                    c.rollback();
                    return AnswerOutcome.rejected("Question belongs to different content.");
                }

                boolean positionValid = selectedPosition != null
                        && selectedPosition >= 1 && selectedPosition <= OPTION_COUNT;
                int storedSelectedPosition = positionValid
                        ? OptionOrder.storedPosition(
                                presentedOrder, selectedPosition, OPTION_COUNT)
                        : -1;
                boolean correct = positionValid && storedSelectedPosition == correctPosition;
                String chosenTitle = guessText == null ? "" : guessText.trim();
                if (chosenTitle.isEmpty() && storedSelectedPosition > 0) {
                    try (PreparedStatement ps = c.prepareStatement("""
                            SELECT title FROM question_cache_option
                             WHERE cache_id = ? AND option_position = ?
                            """)) {
                        ps.setLong(1, cacheId);
                        ps.setInt(2, storedSelectedPosition);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                chosenTitle = rs.getString(1);
                            }
                        }
                    }
                }
                int awardedPoints = correct ? Math.max(0, pointsIfCorrect) : 0;
                int awardedExp = correct ? Math.max(0, expIfCorrect) : 0;

                int updated;
                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE game_round
                           SET scene_id = ?, scenes_viewed = ?, hints_used = ?,
                               is_correct = ?, skipped = ?, points_earned = ?,
                               exp_earned = ?, time_taken_ms = ?, ended_at = NOW()
                         WHERE round_id = ? AND match_id = ? AND ended_at IS NULL
                        """)) {
                    if (sceneId > 0) ps.setInt(1, sceneId);
                    else ps.setNull(1, Types.INTEGER);
                    ps.setInt(2, Math.max(1, scenesViewed));
                    ps.setInt(3, Math.max(0, hintsUsed));
                    ps.setBoolean(4, correct);
                    ps.setBoolean(5, skipped);
                    ps.setInt(6, awardedPoints);
                    ps.setInt(7, awardedExp);
                    if (timeTakenMs > 0) ps.setInt(8, timeTakenMs);
                    else ps.setNull(8, Types.INTEGER);
                    ps.setLong(9, roundId);
                    ps.setLong(10, matchId);
                    updated = ps.executeUpdate();
                }
                if (updated != 1) {
                    c.rollback();
                    return AnswerOutcome.rejected("Round was already answered.");
                }

                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO round_guess
                            (round_id, guess_text, guess_content_id, is_correct)
                        VALUES (?, ?, ?, ?)
                        """)) {
                    ps.setLong(1, roundId);
                    if (chosenTitle.isEmpty()) ps.setNull(2, Types.VARCHAR);
                    else ps.setString(2, Normalization.truncate(chosenTitle, 255));
                    if (correct) ps.setInt(3, roundContentId);
                    else ps.setNull(3, Types.INTEGER);
                    ps.setBoolean(4, correct);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE game_match
                           SET total_score = total_score + ?,
                               total_exp_earned = total_exp_earned + ?,
                               correct_rounds = correct_rounds + ?
                         WHERE match_id = ? AND user_id = ?
                        """)) {
                    ps.setInt(1, awardedPoints);
                    ps.setInt(2, awardedExp);
                    ps.setInt(3, correct ? 1 : 0);
                    ps.setLong(4, matchId);
                    ps.setInt(5, userId);
                    ps.executeUpdate();
                }

                c.commit();
                return new AnswerOutcome(true, correct, correctPosition,
                        awardedPoints, awardedExp, "");
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Enables or disables the non-deleted cache rows of one content row. */
    public static int setEnabledForContent(Connection c, int contentId, boolean enabled)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE question_cache
                   SET is_active = ?
                 WHERE content_id = ? AND deleted_at IS NULL
                """)) {
            ps.setInt(1, enabled ? 1 : 0);
            ps.setInt(2, contentId);
            return ps.executeUpdate();
        }
    }

    public static int setEnabledForContent(int contentId, boolean enabled)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return setEnabledForContent(c, contentId, enabled);
        }
    }

    /** Soft-deletes every cache row of a removed/cleared content row. */
    public static int softDeleteForContent(Connection c, int contentId)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE question_cache
                   SET is_active = 0, deleted_at = NOW()
                 WHERE content_id = ? AND deleted_at IS NULL
                """)) {
            ps.setInt(1, contentId);
            return ps.executeUpdate();
        }
    }

    public static int softDeleteForContent(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return softDeleteForContent(c, contentId);
        }
    }

    /** Restores soft-deleted cache rows after an asset restore. */
    public static int restoreForContent(Connection c, int contentId, boolean enabled)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                UPDATE question_cache
                   SET deleted_at = NULL, is_active = ?
                 WHERE content_id = ? AND deleted_at IS NOT NULL
                """)) {
            ps.setInt(1, enabled ? 1 : 0);
            ps.setInt(2, contentId);
            return ps.executeUpdate();
        }
    }

    public static int restoreForContent(int contentId, boolean enabled)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return restoreForContent(c, contentId, enabled);
        }
    }

    public static int countActiveForContent(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*) FROM question_cache
                     WHERE content_id = ? AND is_active = 1 AND deleted_at IS NULL
                    """)) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        }
    }

    public static int countUndeletedForContent(int contentId) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*) FROM question_cache
                     WHERE content_id = ? AND deleted_at IS NULL
                    """)) {
                ps.setInt(1, contentId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        }
    }

    private static String normalizeProvider(String provider) {
        if (provider == null) {
            return null;
        }
        String p = provider.trim().toLowerCase(Locale.ROOT);
        return PROVIDERS.contains(p) ? p : null;
    }

    public static String normalizeDifficulty(String difficulty) {
        String value = difficulty == null ? "" : difficulty.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "easy", "hard" -> value;
            default -> "medium";
        };
    }
}
