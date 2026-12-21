package MainApp.admin.util;

import MainApp.admin.dao.AdminDao;
import MainApp.admin.model.NotificationItem;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Session-scoped read/cleared state for the admin notification popover.
 * Notifications themselves are generated from live database counters; this
 * store only remembers which of them the admin has already seen or dismissed.
 */
public final class AdminNotifications {

    private static final Set<String> READ = new HashSet<>();
    private static final Set<String> CLEARED = new HashSet<>();

    private AdminNotifications() {
    }

    /** All live alerts, excluding the "All clear" placeholder when there are none. */
    public static List<NotificationItem> alerts() throws SQLException {
        List<NotificationItem> result = new ArrayList<>();
        for (NotificationItem item : AdminDao.notifications()) {
            if (!"All clear".equals(item.title())) {
                result.add(item);
            }
        }
        return result;
    }

    /** Alerts still shown in the popover (not cleared). */
    public static List<NotificationItem> visible() throws SQLException {
        List<NotificationItem> result = new ArrayList<>();
        for (NotificationItem item : alerts()) {
            if (!CLEARED.contains(key(item))) {
                result.add(item);
            }
        }
        return result;
    }

    public static boolean hasUnread() throws SQLException {
        for (NotificationItem item : visible()) {
            if (!READ.contains(key(item))) {
                return true;
            }
        }
        return false;
    }

    public static void markAllRead() throws SQLException {
        for (NotificationItem item : visible()) {
            READ.add(key(item));
        }
    }

    public static void clearAll() throws SQLException {
        for (NotificationItem item : alerts()) {
            CLEARED.add(key(item));
        }
    }

    /** Clears remembered state when a new admin console session starts. */
    public static void reset() {
        READ.clear();
        CLEARED.clear();
    }

    private static String key(NotificationItem item) {
        return item.title() + "\u0000" + item.message();
    }
}
