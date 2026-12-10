package MainApp.admin.model;

import java.time.LocalDate;

/** Search, account-status, role, and registration-date filters for admin users. */
public record UserFilterCriteria(String search, String role, String status,
                                 LocalDate registeredFrom, LocalDate registeredTo) {
    public static UserFilterCriteria empty() {
        return new UserFilterCriteria("", "All roles", "All statuses", null, null);
    }
}
