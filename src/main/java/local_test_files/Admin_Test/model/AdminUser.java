package local_test_files.Admin_Test.model;

/** The admin account currently driving the console. */
public record AdminUser(int id, String username, String email, String role, String status) {
}
