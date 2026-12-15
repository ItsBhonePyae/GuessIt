package MainApp.util;

import java.util.regex.Pattern;

/** Shared password rules for sign-up, password recovery, and account settings. */
public final class PasswordPolicy {
    private static final Pattern STRONG_PASSWORD = Pattern.compile(
            "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[!@#$%^&*]).{8,}$");

    private PasswordPolicy() {
    }

    public static boolean isValid(String password) {
        return password != null && STRONG_PASSWORD.matcher(password).matches();
    }

    public static String requirements() {
        return "Use at least 8 characters, including an uppercase letter, a lowercase "
                + "letter, a number, and one of !@#$%^&*.";
    }
}
