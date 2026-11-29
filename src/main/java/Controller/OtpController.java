package Controller;

import com.almasb.fxgl.time.LocalTimer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.util.Duration;

import java.net.URL;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ResourceBundle;
import java.util.Timer;
import java.util.TimerTask;

public class OtpController implements Initializable {
    int countDown=60;
    int minutes=0;
    int seconds=0;
    Timeline timeline;
    @FXML
    private Label emailLabel;

    @FXML
    private TextField otp1;

    @FXML
    private TextField otp2;

    @FXML
    private TextField otp3;

    @FXML
    private TextField otp4;

    @FXML
    private TextField otp5;

    @FXML
    private TextField otp6;

    @FXML
    private Button verifyButton;

    @FXML
    private Label countdownLabel;

    @FXML
    private Hyperlink resendLink;

    String email=RegisterController.email;
    String otpInput="";
    String realOTP=RegisterController.otp;
    @FXML
    void verifyOTP(ActionEvent event) {
        otpInput=otpInput.concat(otp1.getText()).concat(otp2.getText()).concat(otp3.getText()).concat(otp4.getText()).concat(otp5.getText()).concat(otp6.getText());
        if(otpInput.matches(realOTP)){
            Alert alert=new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("Email Verification");
            alert.setContentText("Verify Email Successsfully");
        } else{
            Alert alert=new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("Email Verification");
            alert.setContentText("Varify Email Failed, Wrong OTP!");
        }
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        emailLabel.setText(email);
        settingTimer();

    }
    public void settingTimer(){
        countdownLabel.setText(String.format("%2d:%2d",countDown/60,countDown%60));
        timeline=new Timeline(
                new KeyFrame(Duration.seconds(1),event -> {
                    countDown--;

                    if(countDown<0){
                        timeline.stop();
                    }
                    countdownLabel.setText(String.format("%s:%s",countDown/60,countDown%60));
                })
        );

        timeline.setCycleCount(60);
        timeline.play();

    }
}
