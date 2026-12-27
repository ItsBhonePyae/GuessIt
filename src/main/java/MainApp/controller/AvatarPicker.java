package MainApp.controller;

import MainApp.dao.AvatarDao;
import MainApp.model.AvatarOption;
import MainApp.util.AvatarBorders;
import MainApp.util.AvatarImages;
import MainApp.util.Navigator;
import MainApp.util.Toast;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.FileChooser;

import java.io.File;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Avatar chooser used by the player profile and the admin settings dialog:
 * sixteen bundled animal pictures plus any picture the account uploads.
 */
public final class AvatarPicker extends VBox {

    private static final int COLUMNS = 8;
    private static final double TILE = 52;

    private final int userId;
    private final boolean autoSave;
    private final GridPane grid = new GridPane();
    private final Label message = new Label();
    private final List<AvatarOption> options = new ArrayList<>();

    private int selectedId;
    private IntConsumer onChange = id -> { };

    public AvatarPicker(int userId, boolean autoSave) {
        super(10);
        this.userId = userId;
        this.autoSave = autoSave;
        getStyleClass().add("avatar-picker");
        getStylesheets().add(AvatarPicker.class
                .getResource("/fxml/MainApp/AvatarPicker.css").toExternalForm());

        grid.getStyleClass().add("avatar-grid");
        grid.setHgap(7);
        grid.setVgap(7);

        Button upload = new Button("Upload your own…");
        upload.getStyleClass().add("avatar-upload-button");
        upload.setFocusTraversable(false);
        upload.setOnAction(e -> chooseFile());

        message.getStyleClass().add("avatar-message");
        message.setMinHeight(16);

        HBox footer = new HBox(10, upload, message);
        footer.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(grid, footer);
        setPadding(new Insets(2, 0, 0, 0));
        reload();
    }

    public int getSelectedId() {
        return selectedId;
    }

    public void setSelectedId(int avatarId) {
        selectedId = avatarId;
        paintSelection();
    }

    public void setOnChange(IntConsumer listener) {
        onChange = listener == null ? id -> { } : listener;
    }

    public void reload() {
        try {
            options.clear();
            options.addAll(AvatarDao.list(userId));
        } catch (SQLException e) {
            message.setText("Could not load avatars: " + e.getMessage());
        }
        buildGrid();
    }

    private void buildGrid() {
        grid.getChildren().clear();
        for (int i = 0; i < options.size(); i++) {
            AvatarOption option = options.get(i);
            grid.add(tile(option), i % COLUMNS, i / COLUMNS);
        }
        paintSelection();
    }

    private StackPane tile(AvatarOption option) {
        StackPane tile = new StackPane();
        tile.getStyleClass().add("avatar-tile");
        tile.setPrefSize(TILE, TILE);
        tile.setMinSize(TILE, TILE);
        tile.setMaxSize(TILE, TILE);
        tile.setUserData(option.id());

        Image image = AvatarImages.load(option.file(), TILE * 2);
        if (image != null) {
            ImageView view = new ImageView(image);
            view.setFitWidth(TILE - 6);
            view.setFitHeight(TILE - 6);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            Rectangle clip = new Rectangle(TILE - 6, TILE - 6);
            clip.setArcWidth(TILE - 6);
            clip.setArcHeight(TILE - 6);
            view.setClip(clip);
            tile.getChildren().add(view);
        } else {
            Label fallback = new Label(option.name() == null || option.name().isBlank()
                    ? "?" : option.name().substring(0, 1));
            fallback.getStyleClass().add("avatar-tile-letter");
            tile.getChildren().add(fallback);
        }
        if (AvatarDao.isCustomFile(option.file())) {
            Button clear = new Button("\u00d7");
            clear.getStyleClass().add("avatar-tile-clear");
            clear.setFocusTraversable(false);
            clear.setTooltip(new Tooltip("Remove uploaded picture"));
            StackPane.setAlignment(clear, Pos.TOP_RIGHT);
            clear.setTranslateX(-1);
            clear.setTranslateY(1);
            clear.setOnAction(event -> clearCustom(option));
            tile.getChildren().add(clear);
            tile.setOnMouseClicked(event -> {
                if (inside(event.getTarget(), clear)) {
                    return;
                }
                pick(option.id());
            });
        } else {
            tile.setOnMouseClicked(event -> pick(option.id()));
        }
        Tooltip.install(tile, new Tooltip(option.name()));
        return tile;
    }

    private static boolean inside(Object target, Node ancestor) {
        Node node = target instanceof Node value ? value : null;
        while (node != null && node != ancestor) {
            node = node.getParent();
        }
        return node == ancestor;
    }

    /** Clears an uploaded picture only; bundled default avatars have no X button. */
    private void clearCustom(AvatarOption option) {
        if (!AvatarDao.isCustomFile(option.file())) {
            return;
        }
        try {
            if (!AvatarDao.deleteCustom(option.id(), userId)) {
                return;
            }
            AvatarImages.deleteUpload(option.file());
            boolean wasSelected = selectedId == option.id();
            if (wasSelected) {
                selectedId = 0;
            }
            reload();
            message.setText("Removed uploaded picture");
            Toast.success(Navigator.stage(), "Uploaded picture removed");
            if (wasSelected) {
                onChange.accept(0);
            }
        } catch (SQLException e) {
            message.setText("Could not remove picture: " + e.getMessage());
            Toast.error(Navigator.stage(), "Could not remove picture");
        }
    }

    private void pick(int avatarId) {
        selectedId = avatarId;
        paintSelection();
        if (autoSave) {
            save();
        }
        onChange.accept(avatarId);
    }

    private void paintSelection() {
        for (var node : grid.getChildren()) {
            boolean picked = node.getUserData() instanceof Integer id && id == selectedId;
            node.getStyleClass().remove("avatar-tile-picked");
            if (picked) {
                node.getStyleClass().add("avatar-tile-picked");
            }
        }
    }

    private void save() {
        if (userId <= 0 || selectedId <= 0) {
            return;
        }
        try {
            AvatarDao.setUserAvatar(userId, selectedId);
            message.setText("Saved");
            Toast.success(Navigator.stage(), "Avatar saved");
        } catch (SQLException e) {
            message.setText("Could not save: " + e.getMessage());
            Toast.error(Navigator.stage(), "Could not save avatar");
        }
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose a profile picture");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Pictures", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"));
        File file = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            var cropped = AvatarCropDialog.show(
                    getScene() == null ? null : getScene().getWindow(), file);
            if (cropped == null) {
                return;
            }
            String path = AvatarImages.saveUpload(userId, cropped);
            String name = file.getName().replaceAll("\\.[^.]+$", "");
            int id = AvatarDao.addCustom(name, path, userId);
            reload();
            if (id > 0) {
                pick(id);
            }
            message.setText("Uploaded");
            Toast.success(Navigator.stage(), "Profile picture uploaded");
        } catch (Exception e) {
            String error = e.getMessage() == null ? "Upload failed." : e.getMessage();
            message.setText(error);
            Toast.error(Navigator.stage(), error);
        }
    }

    /**
     * Fills an account popover/header avatar with the account's chosen picture,
     * falling back to the username initial when none is set.
     */
    public static void fillAccountAvatar(StackPane avatar, int userId, String username,
                                         String letterStyleClass, double size) {
        fillAccountAvatar(avatar, userId, username, letterStyleClass, size, 0);
    }

    /**
     * Same as above, plus the account's equipped avatar border when its level
     * unlocks it.
     */
    public static void fillAccountAvatar(StackPane avatar, int userId, String username,
                                         String letterStyleClass, double size, int level) {
        String file = null;
        try {
            AvatarOption option = AvatarDao.find(AvatarDao.userAvatarId(userId));
            if (option != null) {
                file = option.file();
            }
        } catch (SQLException ignored) {
            // Fall back to the letter placeholder below.
        }
        ImageView photo = preview(file, size);
        if (photo.getImage() != null) {
            avatar.getChildren().setAll(photo);
        } else {
            Label letter = new Label(username == null || username.isBlank() ? "A"
                    : username.substring(0, 1).toUpperCase(Locale.ROOT));
            letter.getStyleClass().add(letterStyleClass);
            avatar.getChildren().setAll(letter);
        }
        AvatarBorders.applyToAvatar(avatar, AvatarBorders.selected(userId, level), size);
    }

    /** Round picture used by the profile header preview. */
    public static ImageView preview(String file, double size) {
        ImageView view = new ImageView();
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        Circle clip = new Circle(size / 2);
        clip.setCenterX(size / 2);
        clip.setCenterY(size / 2);
        view.setClip(clip);
        Image image = AvatarImages.load(file, size * 2);
        if (image != null) {
            view.setImage(image);
        }
        return view;
    }
}
