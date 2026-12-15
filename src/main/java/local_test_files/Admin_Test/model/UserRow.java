package local_test_files.Admin_Test.model;

/** One row of user_tbl joined with its role name. */
public record UserRow(int id, String username, String email, String role, String status,
                      String lastLogin, String createdAt, String updatedAt) {
}
