package MainApp.admin.controller;

import MainApp.util.PageLifecycle;

/**
 * Implemented by cached pages so the shell can refresh them instead of reloading
 * FXML, and can release animations/listeners when hidden or evicted.
 */
public interface AdminPage extends PageLifecycle {
    void refresh();
}
