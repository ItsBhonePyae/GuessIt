package MainApp;

import javafx.application.Application;
import MainApp.app.GuessItApp;

/** Run with: .\mvnw.cmd javafx:run@main-app */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(GuessItApp.class, args);
    }
}
 