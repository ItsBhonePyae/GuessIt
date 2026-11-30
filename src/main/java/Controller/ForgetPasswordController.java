package Controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.input.KeyEvent;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class ForgetPasswordController {
    DataBaseConnection db=new DataBaseConnection();
    Connection con;
    int result;
    @FXML
    private PasswordField newPwdField;

    @FXML
    private Label lblErrorNewPwd;

    @FXML
    private TextField confirmPwdField;

    @FXML
    private Label lblErrorConfirmPwd;

    @FXML
    private Button btnBack;

    @FXML
    private Button btnChange;

    String email=LoginController.email;
    String password;
    String hash_pwd;
    String error_message;
    boolean correct_pwd=false;//check if confirm password is the same as new password
    @FXML
    void ChangePassword(ActionEvent event) throws SQLException {
        if(correct_pwd){
            con=db.getConnection();
            PreparedStatement pstmt=con.prepareStatement("update user_tbl set password_hash=? where email=?");
            pstmt.setString(1,hash_pwd);
            pstmt.setString(2,email);
            result=pstmt.executeUpdate();
            if(result>0){
                Alert alert=new Alert(Alert.AlertType.INFORMATION);
                alert.setContentText("Change Password Successfully! Go Back to Log In!");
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
