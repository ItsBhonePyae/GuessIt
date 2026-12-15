package local_test_files.Admin_Test.model;

/** One account_activity_log row. */
public record ActivityLogRow(long id, Integer userId, String email, String event,
                             String failureReason, String device, String createdAt) {
}
