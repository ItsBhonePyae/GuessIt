package MainApp.util;

import MainApp.model.User;

/** Signed-in user for the whole app (guest when null). */
public final class Session {
    private static User current;
    private static boolean guest;

    private Session() {
    }

    public static void signIn(User user) {
        current = user;
        guest = false;
    }

    public static void signOut() {
        current = null;
        guest = false;
    }

    public static void asGuest() {
        current = null;
        guest = true;
    }

    public static User user() {
        return current;
    }

    public static boolean isGuest() {
        return guest;
    }

    public static int userId() {
        return current == null ? 0 : current.id();
    }

    public static String displayName() {
        return current == null ? (guest ? "Guest" : "Player") : current.username();
    }

    public static boolean signedIn() {
        return current != null;
    }

    public static boolean isAdmin() {
        return current != null && current.role() != null
                && "admin".equalsIgnoreCase(current.role().trim());
    }
}
