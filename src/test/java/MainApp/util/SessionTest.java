package MainApp.util;

import MainApp.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionTest {
    @AfterEach
    void clearSession() {
        Session.signOut();
    }

    @Test
    void recognizesAdminRoleWithoutTreatingPlayersOrGuestsAsAdmins() {
        Session.signIn(new User(1, "admin", "admin@example.com", "active",
                "ADMIN", 1, 0));
        assertTrue(Session.isAdmin());

        Session.signIn(new User(2, "player", "player@example.com", "active",
                "player", 1, 0));
        assertFalse(Session.isAdmin());

        Session.asGuest();
        assertFalse(Session.isAdmin());
    }
}
