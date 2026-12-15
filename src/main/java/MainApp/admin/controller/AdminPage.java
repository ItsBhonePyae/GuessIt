package MainApp.admin.controller;

/** Implemented by cached pages so the shell can refresh them instead of reloading FXML. */
public interface AdminPage {
    void refresh();
}
