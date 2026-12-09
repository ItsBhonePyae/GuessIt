package local_test_files.Admin_Test.model;

/** A notification generated from live database state. */
public record NotificationItem(String title, String message, String createdAt) {
}
