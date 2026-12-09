package com.guessit.actualapp.db;

import java.util.regex.Pattern;

/** Field rules shared by the login / register test controllers. */
public final class Validation {

    /** Screen name: 3-30 letters, digits, dot or underscore. Uniqueness is checked in the DB. */
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9._]{3,30}$");

    /** Pragmatic e-mail shape check (the DB column is the real gate). */
    private static final Pattern EMAIL =
        Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private static final int PASSWORD_MIN = 8;

    private Validation() {
    }

    public static boolean isUsername(String value) {
        return value != null && USERNAME.matcher(value.trim()).matches();
    }

    public static boolean isEmail(String value) {
        return value != null && EMAIL.matcher(value.trim()).matches();
    }

    /** Login identifier: either a screen name or an e-mail address. */
    public static boolean isIdentifier(String value) {
        return isEmail(value) || isUsername(value);
    }

    /**
     * Password policy: at least 8 characters, one uppercase letter and one digit.
     */
    public static boolean isPassword(String value) {
        return passwordProblem(value) == null;
    }

    /** Human readable reason the password is rejected, or {@code null} when it passes. */
    public static String passwordProblem(String value) {
        if (value == null || value.isEmpty()) {
            return "Enter a password.";
        }
        if (value.length() < PASSWORD_MIN) {
            return "Use at least " + PASSWORD_MIN + " characters.";
        }
        boolean upper = false;
        boolean digit = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isUpperCase(ch)) {
                upper = true;
            } else if (Character.isDigit(ch)) {
                digit = true;
            }
        }
        if (!upper) {
            return "Add at least one capital letter.";
        }
        if (!digit) {
            return "Add at least one number.";
        }
        return null;
    }
}
