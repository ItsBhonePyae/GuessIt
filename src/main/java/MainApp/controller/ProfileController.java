package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.dao.AvatarDao;
import MainApp.model.AvatarOption;
import MainApp.model.User;
import MainApp.util.AuthLogout;
import MainApp.util.AvatarBorders;
import MainApp.util.Icons;
import MainApp.util.Levels;
import MainApp.util.Navigator;
import MainApp.util.ProfileBanners;
import MainApp.util.Session;
import MainApp.util.Toast;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import org.kordamp.ikonli.feather.Feather;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Locale;

/** Profile fields and account settings backed by the existing user tables. */
public class ProfileController {

    @FXML private Label avatarLetter;
    @FXML private StackPane avatarPreview;
    @FXML private VBox avatarHost;
    @FXML private FlowPane borderHost;
    @FXML private Label borderHint;
    @FXML private FlowPane bannerHost;
    @FXML private Label errorLabel;
    @FXML private TextField usernameField;
    @FXML private TextField emailField;
    @FXML private Button logoutButton;

    private Stage stage;
    private AvatarPicker avatarPicker;
    private int selectedAvatarId;
    private String selectedAvatarFile;
    private int currentLevel;
    private String selectedBorderId = AvatarBorders.NONE_ID;
    private String selectedBannerId;

    @FXML
    void initialize() {
        emailField.setEditable(false);
        emailField.setFocusTraversable(false);
        Icons.on(logoutButton, Feather.LOG_OUT, 13);
        User user = Session.user();
        if (user == null) {
            errorLabel.setText("Sign in to edit your profile.");
            return;
        }
        avatarLetter.setText(user.username().substring(0, 1).toUpperCase(Locale.ROOT));
        usernameField.setText(user.username());
        emailField.setText(user.email());
        setUpAvatars(user.id());
        setUpAvatarBorders(user);
        setUpBanners(user.id());
    }

    private void setUpAvatars(int userId) {
        avatarPicker = new AvatarPicker(userId, false);
        avatarHost.getChildren().add(avatarPicker);
        try {
            selectedAvatarId = AvatarDao.userAvatarId(userId);
        } catch (Exception e) {
            selectedAvatarId = 0;
        }
        avatarPicker.setSelectedId(selectedAvatarId);
        avatarPicker.setOnChange(this::selectAvatar);
        showAvatar(selectedAvatarId);
    }

    private void selectAvatar(int avatarId) {
        selectedAvatarId = avatarId;
        showAvatar(avatarId);
        renderBorderTiles();
    }

    private void showAvatar(int avatarId) {
        String file = null;
        try {
            AvatarOption option = AvatarDao.find(avatarId);
            file = option == null ? null : option.file();
        } catch (Exception ignored) {
            // The letter placeholder stays when the avatar cannot be read.
        }
        selectedAvatarFile = file;
        renderAvatarPreview();
    }

    private void renderAvatarPreview() {
        avatarPreview.getChildren().removeIf(ImageView.class::isInstance);
        ImageView view = AvatarPicker.preview(selectedAvatarFile, 58);
        if (view.getImage() == null) {
            avatarLetter.setVisible(true);
        } else {
            avatarLetter.setVisible(false);
            avatarPreview.getChildren().add(0, view);
        }
        AvatarBorders.applyToAvatar(avatarPreview,
                AvatarBorders.find(selectedBorderId), 58);
    }

    /** Only borders the account has unlocked are offered in the profile editor. */
    private void setUpAvatarBorders(User user) {
        currentLevel = Levels.levelFor(user.totalExp());
        AvatarBorders.Border worn = AvatarBorders.selected(user.id(), currentLevel);
        selectedBorderId = worn == null ? AvatarBorders.NONE_ID : worn.id();
        renderBorderTiles();
    }

    private void renderBorderTiles() {
        if (borderHost == null) {
            return;
        }
        borderHost.getChildren().clear();
        List<AvatarBorders.Border> owned = AvatarBorders.owned(currentLevel);
        borderHost.getChildren().add(borderTile(null));
        for (AvatarBorders.Border border : owned) {
            borderHost.getChildren().add(borderTile(border));
        }
        if (borderHint != null) {
            borderHint.setText(owned.isEmpty()
                    ? "No avatar borders unlocked yet. Reach Level 50 to earn your first border."
                    : "Only borders you own are shown. Pick one or leave your avatar plain.");
        }
        paintBorderSelection();
    }

    private VBox borderTile(AvatarBorders.Border border) {
        String id = border == null ? AvatarBorders.NONE_ID : border.id();
        double avatarSize = 40;
        // Fixed slot large enough for the fitted ring so it never collides
        // with the label or neighbouring tiles.
        double previewSize = 74;

        StackPane avatar = new StackPane();
        avatar.getStyleClass().add("border-tile-preview");
        avatar.setMinSize(avatarSize, avatarSize);
        avatar.setPrefSize(avatarSize, avatarSize);
        avatar.setMaxSize(avatarSize, avatarSize);

        ImageView photo = AvatarPicker.preview(selectedAvatarFile, avatarSize);
        if (photo.getImage() != null) {
            avatar.getChildren().add(photo);
        } else {
            Label letter = new Label(avatarLetter.getText());
            letter.getStyleClass().add("border-tile-letter");
            avatar.getChildren().add(letter);
        }
        AvatarBorders.applyToAvatar(avatar, border, avatarSize);

        StackPane preview = new StackPane(avatar);
        preview.setMinSize(previewSize, previewSize);
        preview.setPrefSize(previewSize, previewSize);
        preview.setMaxSize(previewSize, previewSize);

        Label name = new Label(border == null ? "None" : border.name());
        name.getStyleClass().add("border-tile-name");

        VBox tile = new VBox(0, preview, name);
        tile.setAlignment(Pos.CENTER);
        tile.getStyleClass().add("border-tile");
        tile.setUserData(id);
        tile.setOnMouseClicked(event -> {
            selectedBorderId = id;
            paintBorderSelection();
            renderAvatarPreview();
        });
        return tile;
    }

    private void paintBorderSelection() {
        if (borderHost == null) {
            return;
        }
        for (Node node : borderHost.getChildren()) {
            node.getStyleClass().remove("border-tile-selected");
            if (selectedBorderId != null && selectedBorderId.equals(node.getUserData())) {
                node.getStyleClass().add("border-tile-selected");
            }
        }
    }

    /** Banner choices; the real banner catalogue will come from the reward system. */
    private void setUpBanners(int userId) {
        selectedBannerId = ProfileBanners.current(userId).id();
        bannerHost.getChildren().clear();
        for (ProfileBanners.Option option : ProfileBanners.options()) {
            Image image = ProfileBanners.image(option, 216);
            ImageView view = new ImageView(image);
            view.setFitWidth(108);
            view.setFitHeight(48);
            view.setPreserveRatio(false);
            view.setSmooth(true);
            Rectangle clip = new Rectangle(108, 48);
            clip.setArcWidth(10);
            clip.setArcHeight(10);
            view.setClip(clip);
            StackPane tile = new StackPane(view);
            tile.getStyleClass().add("banner-tile");
            tile.setUserData(option.id());
            tile.setOnMouseClicked(event -> {
                selectedBannerId = option.id();
                paintBannerSelection();
            });
            bannerHost.getChildren().add(tile);
        }
        paintBannerSelection();
    }

    private void paintBannerSelection() {
        for (Node node : bannerHost.getChildren()) {
            node.getStyleClass().remove("banner-tile-selected");
            if (selectedBannerId != null && selectedBannerId.equals(node.getUserData())) {
                node.getStyleClass().add("banner-tile-selected");
            }
        }
    }

    void setStage(Stage value) {
        stage = value;
    }

    @FXML
    void onSave() {
        User user = Session.user();
        if (user == null) {
            showError("Your session has ended. Sign in again before editing your profile.");
            return;
        }

        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        if (!username.matches("[A-Za-z0-9._-]{3,32}")) {
            showError("Username must be 3–32 letters, numbers, dots, underscores or hyphens.");
            return;
        }

        try {
            if (!username.equals(user.username()) && AuthDao.isUsernameTaken(username)) {
                showError("That username is already in use.");
                return;
            }
            if (!AuthDao.updateProfile(user.id(), username)) {
                showError("Your profile could not be updated.");
                return;
            }
            if (selectedAvatarId > 0) {
                AvatarDao.setUserAvatar(user.id(), selectedAvatarId);
            }
            AvatarBorders.Border chosenBorder = AvatarBorders.find(selectedBorderId);
            if (AvatarBorders.isOwned(chosenBorder, currentLevel)) {
                AvatarBorders.select(user.id(), chosenBorder.id());
            } else {
                AvatarBorders.select(user.id(), AvatarBorders.NONE_ID);
            }
            if (selectedBannerId != null) {
                ProfileBanners.select(user.id(), selectedBannerId);
            }

            Session.signIn(new User(user.id(), username, user.email(), user.status(), user.role(),
                    user.level(), user.totalExp(), user.twoFactorEnabled()));
            close();
            Toast.success(Navigator.stage(), "Profile saved");
        } catch (SQLIntegrityConstraintViolationException e) {
            showError("That username is already in use.");
            Toast.error(usernameField, "That username is already in use.");
        } catch (Exception e) {
            String message = e.getMessage();
            String error = message == null || message.isBlank()
                    ? "Could not save your profile. Please try again." : message;
            showError(error);
            Toast.error(usernameField, error);
        }
    }

    @FXML
    void onChangePassword() {
        ChangePasswordDialog.show(stage != null ? stage : Navigator.stage());
    }

    @FXML
    void onLogout() {
        boolean signedIn = Session.signedIn();
        close();
        // Let the modal window finish closing before swapping the owner page.
        javafx.application.Platform.runLater(() -> {
            if (signedIn) {
                AuthLogout.run();
            }
            Navigator.clear("menu");
            Navigator.clear("cards");
            Navigator.clear("movie");
            Navigator.clear("song");
            Navigator.clear("celebrity");
            Navigator.clear("admin");
            Navigator.go("login");
        });
    }

    @FXML
    void onCancel() {
        close();
    }

    private void showError(String message) {
        errorLabel.setText(message);
    }

    private void close() {
        if (stage != null) stage.close();
    }
}
