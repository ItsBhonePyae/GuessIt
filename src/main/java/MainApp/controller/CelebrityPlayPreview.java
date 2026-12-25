package MainApp.controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;

import java.util.List;

/**
 * TEMPORARY preview launcher: opens the celebrity round screen with one
 * sample round so the layout can be checked without the game host.
 */
public class CelebrityPlayPreview extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/MainApp/PlayCelebrity.fxml"));
        Parent root = loader.load();
        CelebrityPlay play = loader.getController();

        // Stand-in for the image your database code will set.
        play.setGuessImage(new Image(getClass().getResource(
                "/assets/Celebrity posters/BlackPink.jpg").toExternalForm()));

        play.setListener(new CelebrityPlay.RoundListener() {
            @Override
            public void onRoundComplete(GameRoundResult result) {
                System.out.println("Round complete: correct=" + result.correct()
                        + " points=" + result.points());
            }
        });
        play.startRound(new CelebrityPlay.RoundConfig(
                1, 1, 3, "multiple_choice",
                List.of("KPOP group", "Debuted under YG"),
                List.of("BlackPink", "Bruno Mars", "Rihanna", "Taylor Swift"),
                List.of("BlackPink", "Bruno Mars", "Rihanna", "Taylor Swift"),
                "BlackPink", 1, 60, 0));

        stage.setTitle("Celebrity Play (preview)");
        stage.setScene(new Scene(root, 1280, 800));
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
