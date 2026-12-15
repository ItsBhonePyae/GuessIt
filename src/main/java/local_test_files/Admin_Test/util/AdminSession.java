package local_test_files.Admin_Test.util;

import local_test_files.Admin_Test.model.AdminUser;

import java.util.function.Consumer;

/** Holds the signed-in admin for the whole console (test module, no login screen). */
public final class AdminSession {
    private static AdminUser current;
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
        current = user;
    }

    public static AdminUser get() {
        return current;
    }

    public static int id() {
        return current == null ? 0 : current.id();
    }

    public static String name() {
        return current == null ? "Admin" : current.username();
    }
}
