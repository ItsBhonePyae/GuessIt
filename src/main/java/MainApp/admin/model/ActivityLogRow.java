package MainApp.admin.model;

/** One account_activity_log row. */
public record ActivityLogRow(long id, Integer userId, String email, String event,
                             String failureReason, String device, String createdAt) {
}
