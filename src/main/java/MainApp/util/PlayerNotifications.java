package MainApp.util;

import MainApp.dao.NotificationDao;
import MainApp.model.PlayerNotification;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Read/cleared state for the player notification bell, stored per account so
 * the red dot stays gone after signing out and back in.
 */
public final class PlayerNotifications {

    private static final Preferences PREFS =
            Preferences.userNodeForPackage(PlayerNotifications.class);

    private PlayerNotifications() {
    }

    /** Every resolved-report notification of the signed-in player. */
    public static List<PlayerNotification> alerts() throws SQLException {
        if (!Session.signedIn()) {
            return List.of();
        }
        return NotificationDao.resolvedReports(Session.userId());
    }

    /** Alerts still shown in the popover (not cleared or individually deleted). */
    public static List<PlayerNotification> visible() throws SQLException {
        int cleared = pref("clearedUpTo");
        List<PlayerNotification> result = new ArrayList<>();
        for (PlayerNotification item : alerts()) {
            if (item.id() > cleared && !isDismissed(item)) {
                result.add(item);
            }
        }
        return result;
    }

    public static boolean hasUnread() throws SQLException {
        int read = pref("readUpTo");
        for (PlayerNotification item : visible()) {
            if (item.id() > read) {
                return true;
            }
        }
        return false;
    }

    /** Deletes one notification for the signed-in account only. */
    public static void dismiss(PlayerNotification item) {
        if (item == null) {
            return;
        }
        String token = token(item);
        List<String> tokens = dismissedTokens();
        if (!tokens.contains(token)) {
            tokens.add(token);
            setDismissedTokens(tokens);
        }
    }

    private static boolean isDismissed(PlayerNotification item) {
        return dismissedTokens().contains(token(item));
    }

    private static String token(PlayerNotification item) {
        return item.id() + "@" + item.createdAt();
    }

    private static List<String> dismissedTokens() {
        String raw = PREFS.get("dismissed." + Session.userId(), "");
        List<String> tokens = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return tokens;
        }
        for (String token : raw.split(";")) {
            if (!token.isBlank()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static void setDismissedTokens(List<String> tokens) {
        PREFS.put("dismissed." + Session.userId(), String.join(";", tokens));
    }

    public static void markAllRead() throws SQLException {
        int newest = newestId(visible());
        if (newest > pref("readUpTo")) {
            setPref("readUpTo", newest);
        }
    }

    public static void clearAll() throws SQLException {
        int newest = newestId(alerts());
        if (newest > pref("clearedUpTo")) {
            setPref("clearedUpTo", newest);
        }
    }

    private static int newestId(List<PlayerNotification> items) {
        int newest = 0;
        for (PlayerNotification item : items) {
            newest = Math.max(newest, item.id());
        }
        return newest;
    }

    private static int pref(String name) {
        return PREFS.getInt(name + "." + Session.userId(), 0);
    }

    private static void setPref(String name, int value) {
        PREFS.putInt(name + "." + Session.userId(), value);
    }
}
