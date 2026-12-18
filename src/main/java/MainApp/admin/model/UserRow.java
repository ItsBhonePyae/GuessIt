package MainApp.admin.model;

/** One row of user_tbl joined with its role name and avatar picture. */
public record UserRow(int id, String username, String email, String role, String status,
                      String lastLogin, String createdAt, String updatedAt,
                      String avatarFile) {
}
