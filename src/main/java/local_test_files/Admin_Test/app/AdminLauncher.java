package local_test_files.Admin_Test.app;

import javafx.application.Application;

/** Wrapper so the console can be launched without going through Application.launch directly. */
public final class AdminLauncher {
    private AdminLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(AdminApp.class, args);
    }
}
