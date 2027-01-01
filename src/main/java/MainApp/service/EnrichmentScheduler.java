package MainApp.service;

import MainApp.dao.EnrichmentSchema;
import MainApp.dao.SyncJobDao;
import MainApp.model.SyncJob;
import MainApp.util.DBUtil;

import java.sql.Connection;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Admin-side background worker for provider enrichment jobs, relation storage
 * and live-search question-cache generation. Gameplay never runs these jobs;
 * it only reads the persistent content-scoped cache they produce.
 */
public final class EnrichmentScheduler {

    private static final int MAX_JOBS_PER_RUN = 5;
    private static final long INITIAL_DELAY_SECONDS = 4;
    private static final long JOB_INTERVAL_SECONDS = 15;
    private static final long BACKFILL_INITIAL_DELAY_SECONDS = 6;

    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static volatile ScheduledExecutorService executors;

    private EnrichmentScheduler() {
    }

    /** Starts the daemon workers once; repeated calls are no-ops. */
    public static void start() {
        if (!STARTED.compareAndSet(false, true)) {
            return;
        }
        ScheduledExecutorService pool = Executors.newScheduledThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "guessit-enrichment");
            thread.setDaemon(true);
            return thread;
        });
        executors = pool;
        pool.scheduleWithFixedDelay(EnrichmentScheduler::safeProcessPendingJobs,
                INITIAL_DELAY_SECONDS, JOB_INTERVAL_SECONDS, TimeUnit.SECONDS);
        // One-time backfill for assets saved before the enrichment and
        // content-scoped cache tables existed.
        pool.schedule(EnrichmentScheduler::safeBackfillExistingAssets,
                BACKFILL_INITIAL_DELAY_SECONDS, TimeUnit.SECONDS);
    }

    public static void shutdown() {
        STARTED.set(false);
        ScheduledExecutorService pool = executors;
        executors = null;
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    private static void safeProcessPendingJobs() {
        try {
            processPendingJobs();
        } catch (Exception ignored) {
            // The scheduler must keep running after a transient failure.
        }
    }

    private static void safeBackfillExistingAssets() {
        try {
            ContentImportService.cleanupQuestionCacheState();
        } catch (Exception ignored) {
            // Duplicate cleanup is best effort; backfill still runs below.
        }
        try {
            ContentImportService.enqueueExistingAssetBackfill();
        } catch (Exception ignored) {
            // Backfill is best effort; the next launch can retry missing rows.
        }
    }

    /** Public wrapper for an explicit admin/diagnostic backfill trigger. */
    public static int backfillExistingAssets() {
        try {
            ContentImportService.cleanupQuestionCacheState();
        } catch (Exception ignored) {
            // Continue with the backfill even if cleanup fails.
        }
        return ContentImportService.enqueueExistingAssetBackfill();
    }

    /**
     * Claims and executes up to {@link #MAX_JOBS_PER_RUN} due sync jobs.
     *
     * @return number of jobs processed
     */
    public static int processPendingJobs() {
        int processed = 0;
        try {
            SyncJobDao.resetStaleProcessing(15);
        } catch (Exception ignored) {
            // Fresh installation or temporarily unavailable database.
        }
        for (int i = 0; i < MAX_JOBS_PER_RUN; i++) {
            SyncJob job;
            try {
                job = SyncJobDao.claimNext();
            } catch (Exception e) {
                break;
            }
            if (job == null) {
                break;
            }
            processed++;
            try {
                execute(job);
                SyncJobDao.complete(job.jobId());
            } catch (Throwable error) {
                boolean retryable = ContentImportService.isRetryable(error);
                try {
                    SyncJobDao.fail(job.jobId(), messageOf(error), retryable);
                } catch (Exception ignored) {
                    // The job stays in processing and is reset after the stale window.
                }
            }
        }
        return processed;
    }

    private static void execute(SyncJob job) throws Exception {
        Integer contentId = job.contentId();
        if (contentId == null || contentId <= 0) {
            throw new IllegalArgumentException("Sync job has no content record.");
        }
        String type = job.jobType() == null ? "" : job.jobType().trim();
        switch (type) {
            case ContentImportService.JOB_ENRICH ->
                    ContentImportService.enrichContent(contentId, job.provider());
            case ContentImportService.JOB_BACKFILL_ENRICH ->
                    ContentImportService.backfillEnrichContent(contentId, job.provider());
            case ContentImportService.JOB_BUILD_QUESTION_CACHE ->
                    ContentImportService.buildQuestionCacheContent(contentId);
            case ContentImportService.JOB_REFRESH_CONTENT ->
                    ContentImportService.refreshContentAfterEdit(contentId, job.provider());
            default -> throw new IllegalArgumentException(
                    "Unknown sync job type: " + job.jobType());
        }
    }

    private static String messageOf(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        if (message == null || message.isBlank()) {
            message = root.getClass().getSimpleName();
        }
        return message;
    }

    /** Runs the migration once at application startup (outside UI thread work). */
    public static boolean ensureSchema() {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
