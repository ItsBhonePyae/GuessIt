package local_test_files.Login_Test;

import Model.User;
import javafx.animation.PauseTransition;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.util.Duration;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.net.URL;
import java.sql.*;
import java.time.LocalDate;
import java.util.Properties;
import java.util.ResourceBundle;

import Controller.DataBaseConnection;
import Controller.SceneManager;

public class RegisterController implements Initializable {
    User user=new User();
    DataBaseConnection db=new DataBaseConnection();
    Connection con;
    PreparedStatement pstmt;
    int result;
    ResultSet rs;
    boolean isUniqueEmail, validPwd, isUniqueUName;

    @FXML
    private Label lblLogin;

    @FXML
    private Label lblRegister;

    @FXML
    private HBox usernameWrap;

    @FXML
    private TextField usernameField;

    @FXML
    private HBox emailWrap;

    @FXML
    private TextField emailField;

    @FXML
    private HBox passwordWrap;

    @FXML
    private PasswordField passwordField;

    @FXML
    private HBox confirmWrap;

    @FXML
    private PasswordField confirmField;

    @FXML
    private Label statusLabel;

    @FXML
    private Button createButton;
    int userid=0;
    public static String name="";
    public static String email="";
    public static String otp="";
    private String raw_pwd="";
    String hash_pwd;
    String emailFormat="^[\\w.-]+@[\\w.-]+\\.[A-Za-z]{2,}$";

    @FXML
    void goToLogIn(MouseEvent event) throws IOException {
        SceneManager.switchScene("/fxml/Login.fxml");
    }

    @FXML
    void goToRegister(MouseEvent event) throws IOException {
        SceneManager.switchScene("/fxml/Register.fxml");
    }
    @FXML
    void validatingConfirmPassword(KeyEvent event) {

        /*if(!raw_pwd.equals(confirmField)){
            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Password is wrong");
            alert.showAndWait();
            return;
        }*/

    }

    @FXML
    void validatingEmail(KeyEvent event) {
        email = emailField.getText();

        if (!email.matches("^[\\w.-]+@[\\w.-]+\\.[A-Za-z]{2,}$")) {
            emailField.setStyle("-fx-border-color: red");

        } else {
            try {
                con = db.getConnection();
                pstmt = con.prepareStatement("SELECT * FROM user_tbl WHERE email=?");
                pstmt.setString(1, email);
                rs = pstmt.executeQuery();

                if (rs.next()) {
                    Alert alert = new Alert(Alert.AlertType.ERROR);
                    alert.setContentText("Email is already exist!");

                    alert.showAndWait();
                    return;
                } else {
                    emailField.setStyle("-fx-border-color: none");
                    isUniqueEmail = true;
                }
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
            emailField.setStyle("-fx-border-color: none");

        }
    }
    @FXML
    void validatingPassword(KeyEvent event) {
        raw_pwd=passwordField.getText();
            if(raw_pwd.length()>=8 && raw_pwd.matches(".*[A-Za-z].*")
                    && raw_pwd.matches(".*\\d.*") && raw_pwd.matches(".*[!@#$%^&*].*")) {
                hash_pwd=BCrypt.hashpw(raw_pwd, BCrypt.gensalt(10));
                passwordField.setStyle("-fx-border-color: none");
                validPwd=true;
            } else {
                passwordField.setStyle("-fx-border-color: red");
            }
    }

    @FXML
    void validatingUserName(KeyEvent event) throws SQLException, IOException {
        name=usernameField.getText();
                try {
                    con=db.getConnection();
                    pstmt=con.prepareStatement("SELECT * FROM user_tbl WHERE username=?");
                    pstmt.setString(1,name);
                    rs=pstmt.executeQuery();

                    if(rs.next()){
                        Alert alert = new Alert(Alert.AlertType.ERROR);
                        alert.setContentText("UserName is already exist!");

                        alert.showAndWait();
                        return;
                    } else{
                        isUniqueUName=true;
                    }
                } catch (SQLException e) {
                    throw new RuntimeException(e);
                }



}
    @FXML
    void handleRegister(ActionEvent event) throws SQLException, IOException {


        con=db.getConnection();
        pstmt=con.prepareStatement("SELECT * FROM user_tbl WHERE username=?");
        pstmt.setString(1,name);
        rs=pstmt.executeQuery();

        if(rs.next()){
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setContentText("UserName is already exist!");

            alert.showAndWait();
            return;
        }

        //put record in the user_tbl table
        pstmt=con.prepareStatement("INSERT INTO user_tbl(username,email,password_hash,role_id) VALUES (?,?,?,?)");
        pstmt.setString(1,name);
        pstmt.setString(2,email);
        pstmt.setString(3,hash_pwd);
        pstmt.setInt(4,1);
        result=pstmt.executeUpdate();

        if(result<=0) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Unknow error appears, Try register again!");

            alert.showAndWait();

            return;
        }
        con=db.getConnection();
        pstmt=con.prepareStatement("select user_id from user_tbl where email=?");
        pstmt.setString(1,email);
        rs= pstmt.executeQuery();
        if(rs.next()){
            userid=rs.getInt(1);
        }

        pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type) values (?,?,?)");
        pstmt.setInt(1,userid);
        pstmt.setString(2,email);
        pstmt.setString(3,"register");
        pstmt.executeUpdate();

        // Reset the static flow flag so a previous "Forget Password" request
        // cannot send a registration user to the password-change screen.
        OtpController.eventType = "email_verified";
        SceneManager.switchScene("/fxml/OTP.fxml");




    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {

    }
}
