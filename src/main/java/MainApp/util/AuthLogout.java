package MainApp.util;

import MainApp.dao.AuthDao;

/** Shared logout: DB log + local token revoke + session clear. */
public final class AuthLogout {
    private AuthLogout() {
    }

    public static void run() {
        int user = Session.userId();
        if (user > 0) {
            AuthDao.activity(user, "logout", null);
        }
        AuthDao.revokeRememberToken();
        Session.signOut();
    }
}
