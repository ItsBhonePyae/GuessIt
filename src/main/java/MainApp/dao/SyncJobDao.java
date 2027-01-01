package MainApp.dao;

import MainApp.model.SyncJob;
import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/** Queue and retry tracking for external provider synchronization jobs. */
public final class SyncJobDao {

    public static final int MAX_ATTEMPTS = 3;
    private static final Set<String> PROVIDERS = Set.of("tmdb", "genius", "itunes", "wikidata");

    private SyncJobDao() {
    }

    /** Enqueues a job, reusing an already pending/processing identical job. */
    public static long enqueue(Integer contentId, String provider, String jobType)
            throws SQLException {
        return enqueue(contentId, provider, jobType, true);
    }

    /**
     * Enqueues a fresh-pending job. An already pending identical job is reused,
     * but a job currently processing does not swallow a newer change: a new
     * pending row is appended so the latest saved state is processed next.
     */
    public static long enqueuePending(Integer contentId, String provider, String jobType)
            throws SQLException {
        return enqueue(contentId, provider, jobType, false);
    }

    private static long enqueue(Integer contentId, String provider, String jobType,
                                boolean reuseProcessing) throws SQLException {
        String p = normalizeProvider(provider);
        String type = jobType == null || jobType.isBlank() ? "enrich" : jobType.trim();
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            Long existing = findActive(c, contentId, p, type, reuseProcessing);
            if (existing != null) {
                return existing;
            }
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO api_sync_job
                        (content_id, provider, job_type, job_status, attempts, scheduled_at)
                    VALUES (?, ?, ?, 'pending', 0, NOW())
                    """, Statement.RETURN_GENERATED_KEYS)) {
                if (contentId == null) {
                    ps.setNull(1, Types.INTEGER);
                } else {
                    ps.setInt(1, contentId);
                }
                ps.setString(2, p);
                ps.setString(3, type);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        return keys.getLong(1);
                    }
                }
            }
        }
        throw new SQLException("Could not enqueue sync job.");
    }

    private static Long findActive(Connection c, Integer contentId, String provider,
                                   String jobType, boolean reuseProcessing)
            throws SQLException {
        String statuses = reuseProcessing
                ? "IN ('pending','processing')" : "= 'pending'";
        String sql = contentId == null
                ? "SELECT job_id FROM api_sync_job WHERE content_id IS NULL "
                + "AND provider = ? AND job_type = ? AND job_status " + statuses + " LIMIT 1"
                : "SELECT job_id FROM api_sync_job WHERE content_id = ? "
                + "AND provider = ? AND job_type = ? AND job_status " + statuses + " LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (contentId != null) {
                ps.setInt(i++, contentId);
            }
            ps.setString(i++, provider);
            ps.setString(i, jobType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    /** Atomically claims the next due pending job, marking it processing. */
    public static SyncJob claimNext() throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                SyncJob job = null;
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT job_id, content_id, provider, job_type, job_status,
                               attempts, error_message, scheduled_at
                          FROM api_sync_job
                         WHERE job_status = 'pending' AND scheduled_at <= NOW()
                         ORDER BY job_id
                         LIMIT 1
                           FOR UPDATE
                        """)) {
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            long id = rs.getLong(1);
                            Object content = rs.getObject(2);
                            job = new SyncJob(id,
                                    content == null ? null : rs.getInt(2),
                                    rs.getString(3), rs.getString(4), "processing",
                                    rs.getInt(6) + 1, rs.getString(7),
                                    toLocal(rs.getTimestamp(8)));
                        }
                    }
                }
                if (job == null) {
                    c.rollback();
                    return null;
                }
                try (PreparedStatement update = c.prepareStatement("""
                        UPDATE api_sync_job
                           SET job_status = 'processing', attempts = attempts + 1,
                               error_message = NULL
                         WHERE job_id = ?
                        """)) {
                    update.setLong(1, job.jobId());
                    update.executeUpdate();
                }
                c.commit();
                return job;
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public static void complete(long jobId) throws SQLException {
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                     UPDATE api_sync_job
                        SET job_status = 'completed', completed_at = NOW(), error_message = NULL
                      WHERE job_id = ?
                     """)) {
            ps.setLong(1, jobId);
            ps.executeUpdate();
        }
    }

    /**
     * Marks a job failed; retryable errors return to pending with exponential
     * backoff until {@link #MAX_ATTEMPTS} is reached.
     */
    public static void fail(long jobId, String error, boolean retryable) throws SQLException {
        String message = error == null ? "Unknown error" : error;
        if (message.length() > 4000) {
            message = message.substring(0, 4000);
        }
        try (Connection c = DBUtil.getConnection()) {
            int attempts = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT attempts FROM api_sync_job WHERE job_id = ?")) {
                ps.setLong(1, jobId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        attempts = rs.getInt(1);
                    }
                }
            }
            boolean willRetry = retryable && attempts < MAX_ATTEMPTS;
            if (willRetry) {
                int delayMinutes = 1 << Math.max(0, attempts - 1);
                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE api_sync_job
                           SET job_status = 'pending', error_message = ?,
                               scheduled_at = DATE_ADD(NOW(), INTERVAL ? MINUTE)
                         WHERE job_id = ?
                        """)) {
                    ps.setString(1, message);
                    ps.setInt(2, delayMinutes);
                    ps.setLong(3, jobId);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE api_sync_job
                           SET job_status = 'failed', error_message = ?,
                               completed_at = NOW()
                         WHERE job_id = ?
                        """)) {
                    ps.setString(1, message);
                    ps.setLong(2, jobId);
                    ps.executeUpdate();
                }
            }
        }
    }

    /** Puts jobs left in processing by a crashed process back in the queue. */
    public static int resetStaleProcessing(int olderThanMinutes) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE api_sync_job
                       SET job_status = 'pending', scheduled_at = NOW()
                     WHERE job_status = 'processing'
                       AND attempts < ?
                       AND scheduled_at < DATE_SUB(NOW(), INTERVAL ? MINUTE)
                    """)) {
                ps.setInt(1, MAX_ATTEMPTS);
                ps.setInt(2, Math.max(1, olderThanMinutes));
                return ps.executeUpdate();
            }
        }
    }

    /**
     * Resets jobs of one type left in {@code processing} by an earlier app
     * process back to pending with fresh attempts, so an interrupted cache
     * build is retried on the next app start.
     */
    public static int resetInterruptedJobs(String jobType) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE api_sync_job
                       SET job_status = 'pending', attempts = 0,
                           error_message = NULL, scheduled_at = NOW(),
                           completed_at = NULL
                     WHERE job_type = ? AND job_status = 'processing'
                    """)) {
                ps.setString(1, jobType);
                return ps.executeUpdate();
            }
        }
    }

    /** Removes terminal failed rows of one job type for a content row. */
    public static int deleteFailedJobs(int contentId, String jobType) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    DELETE FROM api_sync_job
                     WHERE content_id = ? AND job_type = ? AND job_status = 'failed'
                    """)) {
                ps.setInt(1, contentId);
                ps.setString(2, jobType);
                return ps.executeUpdate();
            }
        }
    }

    /** Removes all terminal failed rows of one job type before a fresh backfill. */
    public static int deleteFailedJobs(String jobType) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    DELETE FROM api_sync_job
                     WHERE job_type = ? AND job_status = 'failed'
                    """)) {
                ps.setString(1, jobType);
                return ps.executeUpdate();
            }
        }
    }

    public static boolean hasActiveJob(int contentId, String jobType) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT 1 FROM api_sync_job
                     WHERE content_id = ? AND job_type = ?
                       AND job_status IN ('pending','processing') LIMIT 1
                    """)) {
                ps.setInt(1, contentId);
                ps.setString(2, jobType);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
    }

    /** True when a job of this type completed successfully for the content row. */
    public static boolean hasCompletedJob(int contentId, String jobType) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT 1 FROM api_sync_job
                     WHERE content_id = ? AND job_type = ?
                       AND job_status = 'completed' LIMIT 1
                    """)) {
                ps.setInt(1, contentId);
                ps.setString(2, jobType);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
    }

    private static String normalizeProvider(String provider) {
        String p = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if (!PROVIDERS.contains(p)) {
            throw new IllegalArgumentException("Unknown provider: " + provider);
        }
        return p;
    }

    private static LocalDateTime toLocal(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
