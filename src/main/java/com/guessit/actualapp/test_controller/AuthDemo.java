package com.guessit.actualapp.test_controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.net.URL;

/**
 * Small entry point for trying the auth screens without touching the real app.
 *
 * <p>Run from IntelliJ by clicking Run on this file, or from a terminal with
 * {@code mvnw javafx:run@auth-test}.</p>
 */
public class AuthDemo extends Application {

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) throws Exception {
        URL url = LoginController.locate("Login.fxml");
        if (url == null) {
            throw new IllegalStateException("Login.fxml not found");
        }
        Parent root = new FXMLLoader(url).load();
        stage.setTitle("GuessIt - login / register test");
        stage.setScene(new Scene(root, 1320, 860));
        stage.show();
    }
}
