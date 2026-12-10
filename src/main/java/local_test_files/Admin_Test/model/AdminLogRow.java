package local_test_files.Admin_Test.model;

/** One admin_log row joined with the admin's username. */
public record AdminLogRow(int id, int adminId, String adminName, String action,
                          String entityType, String details, String createdAt) {
}
