package MainApp.model;

/** One notification shown to a signed-in player. */
public record PlayerNotification(int id, String title, String message, String createdAt) {
}
