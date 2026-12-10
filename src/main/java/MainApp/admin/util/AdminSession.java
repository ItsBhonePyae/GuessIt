package MainApp.admin.util;

import MainApp.model.User;
import MainApp.util.Session;
import MainApp.admin.model.AdminUser;

import java.util.function.Consumer;

/** Admin-console adapter over MainApp's authenticated user session. */
public final class AdminSession {
    private static Consumer<String> navigator;
    private static String pendingSearch = "";

    private AdminSession() {
    }

    public static void setNavigator(Consumer<String> value) {
        navigator = value;
    }

    public static void navigate(String page) {
        if (navigator != null) {
            navigator.accept(page);
        }
    }

    public static void setPendingSearch(String value) {
        pendingSearch = value == null ? "" : value;
    }

    public static String consumePendingSearch() {
        String value = pendingSearch;
        pendingSearch = "";
        return value;
    }

    public static void set(AdminUser user) {
        User current = Session.user();
        if (user == null || current == null || current.id() != user.id()) {
            return;
        }
        Session.signIn(new User(current.id(), user.username(), user.email(), user.status(),
                user.role(), current.level(), current.totalExp(), current.twoFactorEnabled()));
    }

    public static AdminUser get() {
        User user = Session.user();
        return user == null || !Session.isAdmin() ? null
                : new AdminUser(user.id(), user.username(), user.email(), user.role(), user.status());
    }

    public static int id() {
        return Session.isAdmin() ? Session.userId() : 0;
    }

    public static String name() {
        AdminUser admin = get();
        return admin == null ? "Admin" : admin.username();
    }
}
