package com.guessit.actualapp.test_controller;

/** Holds the signed-in user for the test controllers. */
public final class AuthState {

    public static int userId = -1;
    public static String username;
    public static Long sessionId;

    private AuthState() {
    }

    public static void set(int userId, String username, Long sessionId) {
        AuthState.userId = userId;
        AuthState.username = username;
        AuthState.sessionId = sessionId;
    }

    public static void clear() {
        AuthState.userId = -1;
        AuthState.username = null;
        AuthState.sessionId = null;
    }

    public static boolean isSignedIn() {
        return AuthState.userId > 0;
    }
}
