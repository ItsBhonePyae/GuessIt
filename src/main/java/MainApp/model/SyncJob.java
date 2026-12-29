package MainApp.model;

import java.time.LocalDateTime;

/** One queued or finished row of {@code api_sync_job}. */
public record SyncJob(long jobId, Integer contentId, String provider, String jobType,
                      String status, int attempts, String errorMessage,
                      LocalDateTime scheduledAt) {
}
