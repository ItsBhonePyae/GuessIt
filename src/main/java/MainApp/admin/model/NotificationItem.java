package MainApp.admin.model;

/** A notification generated from live database state. */
public record NotificationItem(String title, String message, String createdAt) {
}
