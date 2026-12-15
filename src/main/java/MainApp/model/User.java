package MainApp.model;

public record User(int id, String username, String email, String status,
                   String role, int level, int totalExp, boolean twoFactorEnabled) {
    public User(int id, String username, String email, String status,
                String role, int level, int totalExp) {
        this(id, username, email, status, role, level, totalExp, false);
    }
}
