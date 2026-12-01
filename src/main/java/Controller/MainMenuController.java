package Controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.net.URL;
import java.util.ResourceBundle;

public class MainMenuController implements Initializable {

    @FXML
    private Region rgMedium;

    @FXML
    private Label lblLogo;

    @FXML
    private Button btnAccount;

    @FXML
    private Button btnSetting;

    @FXML
    private VBox middleSection;

    @FXML
    private VBox vboxContent;

    @FXML
    private Label lblDescription;

    @FXML
    private Label lblMainHeadLine;

    @FXML
    private Label lblSubHeadline;

    @FXML
    private Label lblContent;

    @FXML
    private VBox vboxButton;

    @FXML
    private Button btnPlay;

    @FXML
    private Label lblFooterInfo;

    public static String userType="guest";
    // Remembered users are upgraded from "guest" to "Login_user" when their
    // stored session token is still valid.
    public static int currentUserId = 0;

    @FXML
    void goToGameSelection(ActionEvent event) throws IOException {
        // Button direction depends on the session:
        // guest -> login screen, logged-in user -> game menu.
        if(userType.equals("guest")){
            SceneManager.switchScene("/fxml/Login.fxml");
        }else if("Login_user".equals(userType)){
            SceneManager.switchScene("/fxml/Menu.fxml");
        }
    }

    @FXML
    void viewProfile(ActionEvent event) {
        // Guest: open login. Logged-in user: profile (not implemented yet).
        if ("guest".equals(userType)) {
            try { SceneManager.switchScene("/fxml/Login.fxml"); }
            catch (IOException e) { e.printStackTrace(); }
        }
    }

    @FXML
    void viewSetting(ActionEvent event) {
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        // Remember-me tick: if a valid 30-day session exists, treat this as a
        // logged-in user even though the app started on the main menu.
        if ("guest".equals(userType) && LoginController.hasValidRememberedSession()) {
            userType = "Login_user";
        }

        if(userType.equals("guest")){
            btnAccount.setText("LogIn");
            btnSetting.setVisible(false);
        } else if("Login_user".equals(userType)){
            btnAccount.setText("Account");
            btnSetting.setVisible(true);

        }



    }

}
