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

    static DataBaseConnection db=new DataBaseConnection();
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
        email=txtEmail.getText();
        if (!email.matches("[\\w.-]+@[\\w.-]+\\.[A-Za-z]{2,}")) {
            txtEmail.setStyle("-fx-border-color: red");
        }else{
            txtEmail.setStyle("-fx-border-color: none");
        }
    }

    @FXML
    void clickForgetPassword(ActionEvent event) throws IOException {
        email = txtEmail.getText();
        RegisterController.email = email;
        OtpController.eventType = "password_reset_requested";
        SceneManager.switchScene("/fxml/OTP.fxml");
    }

    @FXML
    void clickLogin(ActionEvent event) throws SQLException {
        email=txtEmail.getText();
        pwd=txtPassword.getText();
        con=db.getConnection();
        String status;
        int twoFactorEnabled = 0;
        PreparedStatement user=con.prepareStatement(
                "select user_id, password_hash, user_status, two_factor_enabled "
                        + "from user_tbl where email=?");
        user.setString(1,email);
        rs=user.executeQuery();
        if(rs.next()){
            dbPwd=rs.getString("password_hash");
            status=rs.getString("user_status");
            twoFactorEnabled=rs.getInt("two_factor_enabled");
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
            uid = rs.getInt("user_id");
            if (twoFactorEnabled == 1) {
                OtpController.eventType = "otp_verified";
                try {
                    SceneManager.switchScene("/fxml/OTP.fxml");
                } catch (IOException e) {
                    showError("Could not open the verification screen: " + e.getMessage());
                }
                return;
            }
            // REMEMBER ME: everything below only runs after a successful login.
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
                user=con.prepareStatement("update user_tbl set failed_login_attempts=? where user_id=?");
                user.setInt(1,0);
                user.setInt(2,uid);
                user.executeUpdate();
                logActivity(uid, "login_success", sessionId);
                enterMainMenu();
            } catch (Exception e) {
                showError("Could not create the login session: " + e.getMessage());
            }
        } else{
            fail_attempts++;
            user=con.prepareStatement("update user_tbl set failed_login_attempts=? where user_id=?");
            user.setInt(1,fail_attempts);
            user.setInt(2,uid);
            user.executeUpdate();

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
    public void loginFromRememberMeToken() {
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
    public int findValidSessionUser(String rawToken) throws Exception {
        String sql = "select s.user_id from user_session s "
                + "join user_tbl u on u.user_id = s.user_id "
                + "where s.token_hash=? and s.revoked_at is null "
                + "and s.expired_at > now() and u.user_status='active' "
                // TWO-FACTOR: a remembered token must not bypass the OTP step.
                + "and coalesce(u.two_factor_enabled,0)=0";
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
            MainMenuController.userType="Login_user";
            SceneManager.switchScene("/fxml/Menu.fxml");
        } catch (IOException e) {
            showError("Could not open the main menu: " + e.getMessage());
        }
    }

    /** Used by MainMenuController to check a saved 30-day session. */
    public static boolean hasValidRememberedSession() {
        String raw = PREFS.get(TOKEN_KEY, null);
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            return new LoginController().findValidSessionUser(raw) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Returns the user_id behind a valid remembered session, or 0. */
    public static int rememberedUserId() {
        String raw = PREFS.get(TOKEN_KEY, null);
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return new LoginController().findValidSessionUser(raw);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Logout: revokes the saved session (best effort) and deletes the local token. */
    public static void logoutRememberedSession() {
        new LoginController().revokeRememberMeSession();
    }

    private static void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }



}
