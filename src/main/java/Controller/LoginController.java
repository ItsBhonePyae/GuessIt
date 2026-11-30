package Controller;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.util.Duration;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.ResourceBundle;
import java.util.prefs.Preferences;

import static Controller.OtpController.hashOtp;

public class LoginController implements Initializable {

    // REMEMBER ME: a session stays valid for 30 days.
    private static final int SESSION_DAYS = 30;

    // REMEMBER ME: only the raw token is kept on this device (Preferences survive
    // restarts); the database stores the SHA-256 hash of that token, never the token.
    private static final String TOKEN_KEY = "rememberMeToken";
    private static final Preferences PREFS = Preferences.userNodeForPackage(LoginController.class);

    DataBaseConnection db=new DataBaseConnection();
    int countDown;
    int normal_count=300;
    int otp_attempts;
    Connection con;
    String dbMail="";
    String dbPwd="";
    ResultSet rs;
    int result;
    int fail_attempts;
    int uid;
    @FXML
    private Label lblLogin;

    @FXML
    private Label lblRegister;

    @FXML
    private TextField txtEmail;

    @FXML
    private PasswordField txtPassword;

    @FXML
    private CheckBox CbRememberme;

    @FXML
    private Hyperlink HLForgetPassword;

    @FXML
    private Button btnLogin;

    public static String email;
    String pwd;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        // REMEMBER ME: try the saved token on startup. runLater is important:
        // switching scenes while FXMLLoader is still building this view is unsafe.
        Platform.runLater(this::loginFromRememberMeToken);
    }

    @FXML
    void clickEmail(KeyEvent event) {
        if (!email.matches("[\\w.-]+@[\\w.-]+\\.[A-Za-z]{2,}")) {
            txtEmail.setStyle("-fx-border-color: red");
        }else{
            txtEmail.setStyle("-fx-border-color: red");
        }
    }

    @FXML
    void clickForgetPassword(ActionEvent event) {

    }

    @FXML
    void clickLogin(ActionEvent event) throws SQLException {
        email=txtEmail.getText();
        pwd=txtPassword.getText();
        con=db.getConnection();
        String status;
        PreparedStatement user=con.prepareStatement(
                "select user_id, password_hash, user_status from user_tbl where email=?");
        user.setString(1,email);
        rs=user.executeQuery();
        if(rs.next()){
            dbPwd=rs.getString("password_hash");
            status=rs.getString("user_status");
        } else{
            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Email is not Found!");
            alert.showAndWait();
            return;
        }
        if(!"active".equals(status)){
            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Can not log in to this account! Account is not active!");
            alert.showAndWait();
            return;
        }
        if( BCrypt.checkpw(pwd, dbPwd)){
            // REMEMBER ME: everything below only runs after a successful login.
            uid = rs.getInt("user_id");
            try {
                markLoginSuccess(uid);
                long sessionId;
                if (CbRememberme.isSelected()) {
                    // Create the 30-day session and save its raw token locally.
                    sessionId = createRememberMeSession(uid);
                } else {
                    // Box unchecked: invalidate any token saved by an earlier login.
                    revokeRememberMeSession();
                    sessionId = 0;
                }
                logActivity(uid, "login_success", sessionId);
                enterMainMenu();
            } catch (Exception e) {
                showError("Could not create the login session: " + e.getMessage());
            }
        } else{
            fail_attempts++;

            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Wrong Password! Try again!");
            alert.showAndWait();
            return;
        }

    }

    @FXML
    void clickPassword(KeyEvent event) {

    }

    @FXML
    void goToLogIn(MouseEvent event) throws IOException {
        SceneManager.switchScene("/fxml/Login.fxml");
    }

    @FXML
    void goToRegister(MouseEvent event) throws IOException {
        SceneManager.switchScene("/fxml/Register.fxml");
    }

    /** Recognizes a remembered user without asking for email or password. */
    private void loginFromRememberMeToken() {
        String raw = PREFS.get(TOKEN_KEY, null);
        if (raw == null || raw.isBlank()) {
            return;   // no remembered session on this device
        }
        try {
            int uid = findValidSessionUser(raw);
            if (uid == 0) {
                // Expired, revoked or unknown -> discard the local token.
                clearLocalToken();
                return;
            }
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "update user_session set last_used_at=? where token_hash=? and revoked_at is null")) {
                ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
                ps.setString(2, hashToken(raw));
                ps.executeUpdate();
            }
            logActivity(uid, "remember_me_login", 0);
            enterMainMenu();
        } catch (Exception e) {
            // A broken/expired token must never prevent the login screen from working.
            System.err.println("[GuessIt] remember-me login failed: " + e.getMessage());
            clearLocalToken();
        }
    }

    /** Returns 0 when no active, unexpired, unrevoked session matches the token. */
    private int findValidSessionUser(String rawToken) throws Exception {
        String sql = "select s.user_id from user_session s "
                + "join user_tbl u on u.user_id = s.user_id "
                + "where s.token_hash=? and s.revoked_at is null "
                + "and s.expired_at > now() and u.user_status='active'";
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, hashToken(rawToken));
            try (ResultSet r = ps.executeQuery()) {
                return r.next() ? r.getInt(1) : 0;
            }
        }
    }

    /** Inserts one 30-day session and stores the raw token on this device. */
    private long createRememberMeSession(int uid) throws Exception {
        String rawToken = newToken();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        Timestamp expires = Timestamp.valueOf(LocalDateTime.now().plusDays(SESSION_DAYS));

        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "insert into user_session(user_id,token_hash,device_name,last_used_at,expired_at) "
                             + "values (?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, uid);
            ps.setString(2, hashToken(rawToken));   // only a hash goes into the database
            ps.setString(3, deviceName());
            ps.setTimestamp(4, now);
            ps.setTimestamp(5, expires);
            ps.executeUpdate();

            long sessionId;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                sessionId = keys.next() ? keys.getLong(1) : 0;
            }
            saveLocalToken(rawToken);
            return sessionId;
        }
    }

    /** Revokes the previous remembered session when the checkbox is unchecked. */
    private void revokeRememberMeSession() {
        String raw = PREFS.get(TOKEN_KEY, null);
        if (raw == null || raw.isBlank()) {
            return;
        }
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "update user_session set revoked_at=? where token_hash=? and revoked_at is null")) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setString(2, hashToken(raw));
            ps.executeUpdate();
        } catch (Exception e) {
            System.err.println("[GuessIt] could not revoke session: " + e.getMessage());
        }
        clearLocalToken();
    }

    /** 32 random bytes, URL-safe -> 43 characters, no '+'/'/' to break transport. */
    private static String newToken() throws Exception {
        byte[] bytes = new byte[32];
        SecureRandom random = new SecureRandom();
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** SHA-256 -> 43 URL-safe characters, well within token_hash varchar(100). */
    private static String hashToken(String rawToken) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }

    private static void saveLocalToken(String rawToken) throws Exception {
        PREFS.put(TOKEN_KEY, rawToken);
        PREFS.flush();
    }

    private static void clearLocalToken() {
        PREFS.remove(TOKEN_KEY);
        try {
            PREFS.flush();
        } catch (Exception e) {
            System.err.println("[GuessIt] could not clear remembered token: " + e.getMessage());
        }
    }

    private static String deviceName() {
        String name = System.getProperty("os.name") + " / " + System.getProperty("user.name");
        return name.length() > 100 ? name.substring(0, 100) : name;
    }

    private void markLoginSuccess(int uid) {
        // Best effort: a failed stats update must not block a valid login.
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "update user_tbl set last_login_at=?, failed_login_attempts=0, "
                             + "locked_until=NULL where user_id=?")) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setInt(2, uid);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[GuessIt] could not update login stats: " + e.getMessage());
        }
    }

    private void logActivity(int uid, String event, long sessionId) {
        // Best effort: logging must not stop the login either.
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "insert into account_activity_log(user_id,email_attempted,event_type,session_id,device_info) "
                             + "values (?,?,?,?,?)")) {
            ps.setInt(1, uid);
            ps.setString(2, email);
            ps.setString(3, event);
            ps.setObject(4, sessionId > 0 ? sessionId : null);
            ps.setString(5, deviceName());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[GuessIt] could not write activity log: " + e.getMessage());
        }
    }

    private void enterMainMenu() {
        try {
            SceneManager.switchScene("/fxml/MainMenu.fxml");
        } catch (IOException e) {
            showError("Could not open the main menu: " + e.getMessage());
        }
    }

    private static void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void sendingOTPEmail(String otp_purpose) throws Exception {
        //sending OTP
        EmailSender sender=new EmailSender();
        String to=email;
        String otp=OTPGenerator.generateOTP();
        String hash_otp= hashOtp(otp);
        boolean b=sender.sendOTPEmail(to,otp);
        if(b){
            con=db.getConnection();
            PreparedStatement pstmt=con.prepareStatement("select user_id from user_tbl where email=?");
            pstmt.setString(1,email);
            rs= pstmt.executeQuery();
            if(rs.next()){
                uid=rs.getInt(1);
            } else {
                Alert alert=new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Email Verification");
                alert.setContentText("No account found for "+email);
                alert.showAndWait();
                return;
            }
            pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values (?,?,?)");
            pstmt.setInt(1,uid);
            pstmt.setString(2,email);
            pstmt.setString(3,"otp_sent");
            pstmt.executeUpdate();

            pstmt=con.prepareStatement("insert into user_otp(user_id,purpose,code_hash,sent_to,attempts,expires_at) values (?,?,?,?,?,?)");
            pstmt.setInt(1,uid);
            pstmt.setString(2,otp_purpose);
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

        countDown=normal_count;//reset to 300s after every fail
        int hours=countDown/60;
        int minutes=(countDown%60)/60;
        int seconds=(countDown%60)%60;
        countdownLabel.setText(String.format("%2d:%2d:%2d",hours,minutes,seconds));
        timeline=new Timeline(//repetitive task for expired otp
                new KeyFrame(Duration.seconds(1), event -> {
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
                    countdownLabel.setText(String.format("%2d:%2d",countDown/60,countDown%60));
                })
        );
        timeline.setCycleCount(300);
        timeline.play();

    }

}
