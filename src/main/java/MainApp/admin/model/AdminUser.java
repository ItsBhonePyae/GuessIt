package MainApp.admin.model;

/** The admin account currently driving the console. */
public record AdminUser(int id, String username, String email, String role, String status) {
}
