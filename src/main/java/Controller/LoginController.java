package Controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class LoginController {
    DataBaseConnection db=new DataBaseConnection();
    Connection con;
    String dbMail="";
    String dbPwd="";
    ResultSet rs;
    int result;
    int fail_attempts;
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

    String email;
    String pwd;
    @FXML
    void clickEmail(KeyEvent event) {
        if (!email.matches("^[\\w.-]+@[\\w.-]+\\.[A-Za-z]{2,}$")) {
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
        PreparedStatement user=con.prepareStatement("select password_hash,user_status from user_tbl where email=?");
        user.setString(1,email);
        rs=user.executeQuery();
        if(rs.next()){
            dbPwd=rs.getString(1);
            status=rs.getString(2);
        } else{
            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Email is not Found!");
            alert.showAndWait();
            return;
        }
        if(!status.equals("active")){
            Alert alert=new Alert(Alert.AlertType.ERROR);
            alert.setContentText("Can not log in to this account! Account is not active!");
            alert.showAndWait();
            return;
        }
        PreparedStatement update_user;
        if( BCrypt.checkpw(pwd, dbPwd)){
            //update_user=con.prepareStatement("update ");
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

}
