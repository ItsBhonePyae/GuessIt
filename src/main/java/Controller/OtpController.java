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

    public static String eventType = "otp_verified";
    private static final int RESEND_COOLDOWN_SECONDS = 2 * 60 * 60;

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

    String email;

    String otp;

    @FXML
    void verifyOTP(ActionEvent event) throws Exception {
        String input = otp1.getText() + otp2.getText() + otp3.getText()
                + otp4.getText() + otp5.getText() + otp6.getText();

        if(hashOtp(input).equals(hash_otp)){
            otp_attempts++;
            con=db.getConnection();
            pstmt=con.prepareStatement("update user_otp set attempts=?, used_at=? where user_id=?");
            pstmt.setInt(1,otp_attempts);
            pstmt.setTimestamp(2,Timestamp.valueOf(LocalDateTime.now()));
            pstmt.setInt(3,userid);
            pstmt.executeUpdate();

            pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values (?,?,?)");
            pstmt.setInt(1,userid);
            pstmt.setString(2,email);
            pstmt.setString(3,"otp_verified");
            pstmt.executeUpdate();

            pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values (?,?,?)");
            pstmt.setInt(1,userid);
            pstmt.setString(2,email);
            pstmt.setString(3,eventType);
            pstmt.executeUpdate();

            if("email_verified".equals(eventType)) {
                pstmt = con.prepareStatement("update user_tbl set email_verified_at=?, user_status=? where user_id=?");
                pstmt.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
                pstmt.setString(2,"active");
                pstmt.setInt(3, userid);
                pstmt.executeUpdate();
            }

            pstmt=con.prepareStatement("update user_otp set used_at=? where code_hash=?");
            pstmt.setTimestamp(1,Timestamp.valueOf(LocalDateTime.now()));
            pstmt.setString(2,hashOtp(input));
            pstmt.executeUpdate();
                    String purpose = usedOtpPurpose();
                    if ("password_reset".equals(purpose)) {
                        try {
                            SceneManager.switchScene("/fxml/ForgetPassword.fxml");
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    } else if ("two_factor".equals(purpose)) {
                        completeTwoFactorLogin(userid);
                    } else {
                        try {
                            SceneManager.switchScene("/fxml/Login.fxml");
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    }


        } else{
            otp_attempts++;
            con=db.getConnection();
            pstmt=con.prepareStatement("select max_attempts from user_otp where code_hash=?");
            pstmt.setString(1,hashOtp(input));
            rs=pstmt.executeQuery();
            int max_atmpt=0;
            if (rs.next()){
                max_atmpt=rs.getInt(1);
            }

            if(otp_attempts>max_atmpt){
                pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values(?,?,?)");
                pstmt.setInt(1,userid);
                pstmt.setString(2,email);
                pstmt.setString(3,"otp_failed");
                pstmt.executeUpdate();
                Alert alert=new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Email Verification");
                alert.setContentText("Wrong OTP. New OTP is sent");
                alert.showAndWait();
            }

        }
    }
    private String currentPurpose() {

        if ("password_reset_requested".equals(eventType)) {
            return "password_reset";
        }
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "select two_factor_enabled from user_tbl where email=?")) {
            ps.setString(1, email);
            try (ResultSet r = ps.executeQuery()) {
                if (r.next() && r.getInt(1) == 1) {
                    return "two_factor";
                }
            }
        } catch (Exception e) {
            System.err.println("[GuessIt] could not read two_factor_enabled: " + e.getMessage());
        }
        return "email_verify";
    }

    /** TWO-FACTOR: read the purpose that was stored with the code that was just used. */
    private String usedOtpPurpose() {
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "select purpose from user_otp where code_hash=?")) {
            ps.setString(1, hash_otp);
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? r.getString(1) : "email_verify";
            }
        } catch (Exception e) {
            return "email_verify";
        }
    }

    /** TWO-FACTOR: the OTP was for login, so finish the login without a password retry. */
    private void completeTwoFactorLogin(int uid) {
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "update user_tbl set last_login_at=?, failed_login_attempts=0, "
                             + "locked_until=NULL where user_id=?")) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setInt(2, uid);
            ps.executeUpdate();
        } catch (Exception e) {
            System.err.println("[GuessIt] could not update login stats: " + e.getMessage());
        }
        logActivity(uid, "login_success", 0);
        MainMenuController.userType = "Login_user";
        try {
            SceneManager.switchScene("/fxml/MainMenu.fxml");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void logActivity(int uid, String event, long sessionId) {
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "insert into account_activity_log(user_id,email_attempted,event_type,session_id,device_info) "
                             + "values (?,?,?,?,?)")) {
            ps.setInt(1, uid);
            ps.setString(2, email);
            ps.setString(3, event);
            ps.setObject(4, sessionId > 0 ? sessionId : null);
            ps.setString(5, System.getProperty("os.name"));
            ps.executeUpdate();
        } catch (Exception e) {
            System.err.println("[GuessIt] could not write activity log: " + e.getMessage());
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
            } else {
                Alert alert=new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Email Verification");
                alert.setContentText("No account found for "+email);
                alert.showAndWait();
                return;
            }
            pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values (?,?,?)");
            pstmt.setInt(1,userid);
            pstmt.setString(2,email);
            pstmt.setString(3,"otp_sent");
            pstmt.executeUpdate();

            pstmt=con.prepareStatement("insert into user_otp(user_id,purpose,code_hash,sent_to,attempts,expires_at) values (?,?,?,?,?,?)");
            pstmt.setInt(1,userid);
            // TWO-FACTOR: use the DB flag on the account instead of a caller flag.
            pstmt.setString(2, currentPurpose());
            pstmt.setString(3,hash_otp);
            pstmt.setString(4,email);
            pstmt.setInt(5,otp_attempts);
            pstmt.setTimestamp(6,Timestamp.valueOf(LocalDateTime.now().plusMinutes(5)));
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
                                // COOLDOWN: allow 3 resends, then wait 2 hours.
                                if (response == ButtonType.OK && differentOtp_attempts<=3) {
                                    try {
                                        sendingOTPWithTimer();
                                    } catch (Exception e) {
                                        throw new RuntimeException(e);
                                    }
                                }else if(differentOtp_attempts>3){
                                    startResendCooldown();
                                }
                            });});
                        differentOtp_attempts++;
                    }
                    countdownLabel.setText(String.format("%2d:%2d",countDown/60,countDown%60));
                })
        );
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();

    }


    private void startResendCooldown() {
        if (timeline != null) {
            timeline.stop();
        }
        countDown = RESEND_COOLDOWN_SECONDS;
        updateCooldownLabel();

        timeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
            countDown--;
            updateCooldownLabel();
            if (countDown <= 0) {
                timeline.stop();
                differentOtp_attempts = 0;
                try {
                    sendingOTPWithTimer();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        }));
        timeline.setCycleCount(RESEND_COOLDOWN_SECONDS);
        timeline.playFromStart();
    }

    private void updateCooldownLabel() {
        int seconds = Math.max(countDown, 0);
        countdownLabel.setText(String.format("%02d:%02d:%02d",
                seconds / 3600, (seconds / 60) % 60, seconds % 60));
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        if(eventType.equals("password_reset_requested")){
            email=LoginController.email;
        }else{
            email=RegisterController.email;
        }
            emailLabel.setText(email);
        try {
            sendingOTPWithTimer();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

    }

}
