package Controller;


import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.util.Duration;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.net.URL;
import java.security.MessageDigest;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.ResourceBundle;


public class OtpController implements Initializable {
    int countDown;
    Timeline timeline;
    int differentOtp_attempts=0;
    int otp_attempts=0;
    DataBaseConnection db=new DataBaseConnection();
    Connection con;
    PreparedStatement pstmt;
    int result;
    ResultSet rs;
    int userid;
    String hash_otp="";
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
    String otp="";
    @FXML
    void verifyOTP(ActionEvent event) throws Exception {
        otpInput=otpInput.concat(otp1.getText()).concat(otp2.getText()).concat(otp3.getText()).concat(otp4.getText()).concat(otp5.getText()).concat(otp6.getText());
        if(hashOtp(otpInput).matches(hash_otp)){
            con=db.getConnection();
            pstmt=con.prepareStatement("update user_otp set attempts=?, used_at=? where user_id=?");
            pstmt.setInt(1,otp_attempts);
            pstmt.setTimestamp(2,Timestamp.valueOf(LocalDateTime.now()));
            pstmt.setInt(3,userid);
            pstmt.executeUpdate();

            pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values (?,?,?)");
            pstmt.setInt(1,userid);
            pstmt.setString(2,email);
            pstmt.setString(3,"email_verified");
            pstmt.executeUpdate();

            Alert alert=new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("Email Verification");
            alert.setContentText("Verify Email Successsfully. Go to LogIn");
            alert.showAndWait().ifPresent(response->{
                if(response==ButtonType.OK){
                    try {
                        SceneManager.switchScene("/fxml/Login.fxml");
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                }
            });

        } else{
            otp_attempts++;
            if(otp_attempts>=5){
                Alert alert=new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Email Verification");
                alert.setContentText("Wrong OTP. New OTP is sent");
                alert.showAndWait();
            }else{
                Alert alert=new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Email Verification");
                alert.setContentText("Wrong OTP. Try Again!");
                alert.showAndWait();
            }
        }
    }
    public static String hashOtp(String otp) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(otp.getBytes("UTF-8"));
        return Base64.getEncoder().encodeToString(hash);
    }
    public void sendingOTPWithTimer() throws Exception {
        //sending OTP
        EmailSender sender=new EmailSender();
        String to=email;
        otp=OTPGenerator.generateOTP();
        hash_otp= hashOtp(otp);
        boolean b=sender.sendOTPEmail(to,otp);
        if(b){
            con=db.getConnection();
            pstmt=con.prepareStatement("select user_id from user_tbl where email=?");
            pstmt.setString(1,email);
            rs= pstmt.executeQuery();
            if(rs.next()){
                userid=rs.getInt(1);
            }
            pstmt=con.prepareStatement("insert into user_otp(user_id,purpose,code_hash,sent_to,attempts,expires_at,used_at) values (?,?,?,?,?,?,?)");
            pstmt.setInt(1,userid);
            pstmt.setString(2,"email_verify");
            pstmt.setString(3,hash_otp);
            pstmt.setString(4,email);
            pstmt.setInt(5,otp_attempts);
            pstmt.setTimestamp(6,Timestamp.valueOf(LocalDateTime.now().plusMinutes(3)));
            pstmt.executeUpdate();

            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setContentText("Email sent successfully!");
            alert.showAndWait();
        } else{

        }

        countDown=300;//reset to 60s after every fail
        countdownLabel.setText(String.format("%2d:%2d",countDown/60,countDown%60));
        timeline=new Timeline(//repetitive task for expired otp
                new KeyFrame(Duration.seconds(1),event -> {
                    countDown--;
                    if(countDown<=0){
                        timeline.stop();
                        Platform.runLater(()->{
                            Alert alert=new Alert(Alert.AlertType.CONFIRMATION);
                            alert.setContentText("OTP Expired");
                            alert.showAndWait().ifPresent(response -> {
                                if (response == ButtonType.OK && differentOtp_attempts<3) {
                                    try {
                                        sendingOTPWithTimer();
                                    } catch (Exception e) {
                                        throw new RuntimeException(e);
                                    }
                                }else if(differentOtp_attempts>=3){
                                    alert.setAlertType(Alert.AlertType.ERROR);
                                    alert.setContentText("Resend in 2:00:00");
                                    alert.show();
                                }
                            });});
                        differentOtp_attempts++;
                    }
                    countdownLabel.setText(String.format("%s:%s",countDown/60,countDown%60));
                })
        );
        timeline.setCycleCount(300);
        timeline.play();

    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        emailLabel.setText(email);
        try {
            sendingOTPWithTimer();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

    }

}
