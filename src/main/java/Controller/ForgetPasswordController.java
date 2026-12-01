package Controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.input.KeyEvent;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class ForgetPasswordController {
    DataBaseConnection db=new DataBaseConnection();
    Connection con;
    int result;
    ResultSet rs;
    @FXML
    private PasswordField newPwdField;

    @FXML
    private Label lblErrorNewPwd;

    @FXML
    private PasswordField confirmPwdField;

    @FXML
    private Label lblErrorConfirmPwd;

    @FXML
    private Button btnBack;

    @FXML
    private Button btnChange;

    String email=LoginController.email;
    String password;
    String hash_pwd;
    int uid;
    int sessionId;
    String deviceName;
    String error_message;
    boolean correct_pwd=false;//check if confirm password is the same as new password
    @FXML
    void ChangePassword(ActionEvent event) throws SQLException {
        if(password.equals(null)){
            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Password Field can't be null!");
            alert.showAndWait();
            return;
        }
        if(password.equals(confirmPwdField.getText())){
            con=db.getConnection();
            PreparedStatement pstmt=con.prepareStatement("select user_id from user_tbl where email=?");
            pstmt.setString(1,email);
            rs=pstmt.executeQuery();
            if(rs.next()){
                uid=rs.getInt(1);
            }
            pstmt=con.prepareStatement("select session_id, device_name from user_session where user_id=? AND expired_at<=?");
            pstmt.setString(1,email);
            pstmt.setDate(2,Date.valueOf(LocalDate.now()));
            rs=pstmt.executeQuery();
            if(rs.next()){
                sessionId=rs.getInt(1);
                deviceName=rs.getString(2);
            }
            pstmt=con.prepareStatement("update user_tbl set password_hash=?, password_changed_at=? where email=?");
            pstmt.setString(1,hash_pwd);
            pstmt.setDate(2, Date.valueOf(LocalDate.now()));
            pstmt.setString(3,email);
            result=pstmt.executeUpdate();
            if(result>0){
                pstmt=con.prepareStatement("insert into account_activity_log(user_id,email_attempted,event_type,session_id,device_info) values(?,?,?,?,?)");
                pstmt.setInt(1,uid);
                pstmt.setString(2,email);
                pstmt.setString(3,"password_changed");
                pstmt.setInt(4,sessionId);
                pstmt.setString(5,deviceName);
                pstmt.executeUpdate();
                Alert alert=new Alert(Alert.AlertType.INFORMATION);
                alert.setContentText("Change Password Successfully! Press Back to go back to Log In!");
                alert.showAndWait();
            } else{
                lblErrorConfirmPwd.setStyle("-fx-text-fill: red; -fx-font-size: 11px");
                lblErrorConfirmPwd.setText("Password is not the same!");
            }
        }
    }

    @FXML
    void goBackToLoginPage(ActionEvent event) throws IOException {
        SceneManager.switchScene("/fxml/Login.fxml");
    }

    @FXML
    void validatePwd(KeyEvent event) {
        password=newPwdField.getText();
        if(password.length()>=8 && password.matches(".*[A-Za-z].*")
                && password.matches(".*\\d.*") && password.matches(".*[!@#$%^&*].*")) {
            hash_pwd= BCrypt.hashpw(password, BCrypt.gensalt(10));
            newPwdField.setStyle("-fx-border-color: none");
        } else{
            lblErrorNewPwd.setStyle("-fx-text-fill: red; -fx-font-size: 11px");
            lblErrorNewPwd.setText("Password should have at least 8 characters, 1 Capital Letter, 1 Small Letter, 1 digit and 1 special character!");

        }
    }

    @FXML
    void validatingConfirmPwd(ActionEvent event) {
        if(!password.equals(confirmPwdField.getText())){
            lblErrorConfirmPwd.setStyle("-fx-text-fill: red; -fx-font-size: 11px");
            lblErrorConfirmPwd.setText("Password is not the same!");
        } else{
            correct_pwd=true;
        }
    }

}
