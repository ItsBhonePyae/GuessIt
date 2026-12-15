package Controller;

import MainApp.admin.dao.AssetAdminDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.util.ModalPositioning;
import javafx.concurrent.Task;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Controller for the centred add-asset modal.
 *
 * <p>The form collects the content row, up to three hints, a genre and the
 * media files. Choosing a file reads its metadata (duration, embedded title
 * and genre) and fills the form automatically. Saving copies the files into
 * {@code src/main/resources/assets/VideoFiles/<title>/} and inserts the
 * content, scene, hint and genre rows.</p>
 */
public class AddAssetDialogController {

    private static final Path MEDIA_LIBRARY =
            Path.of("src/main/resources/assets/VideoFiles");
    private static final Path MEDIA_LIBRARY_BUILD =
            Path.of("target/classes/assets/VideoFiles");

    @FXML private VBox dialogRoot;
    @FXML private HBox headerBox;
    @FXML private ScrollPane formScroll;
    @FXML private Label dialogTitleLabel;
    @FXML private Label dialogSubtitleLabel;
    @FXML private ToggleButton movieToggle;
    @FXML private ToggleButton songToggle;
    @FXML private TextField titleField;
    @FXML private ComboBox<String> categoryBox;
    @FXML private ComboBox<String> genreBox;
    @FXML private CheckBox activeCheck;
    @FXML private TextField hint1Field;
    @FXML private TextField hint2Field;
    @FXML private TextField hint3Field;
    @FXML private Label scenesTitleLabel;
    @FXML private Label scenesHintLabel;
    @FXML private HBox scene1Card;
    @FXML private HBox scene2Card;
    @FXML private HBox scene3Card;
    @FXML private Label scene1NameLabel;
    @FXML private Label scene2NameLabel;
    @FXML private Label scene3NameLabel;
    @FXML private Label scene1MetaLabel;
    @FXML private Label scene2MetaLabel;
    @FXML private Label scene3MetaLabel;
    @FXML private ComboBox<Integer> scene1DifficultyBox;
    @FXML private ComboBox<Integer> scene2DifficultyBox;
    @FXML private ComboBox<Integer> scene3DifficultyBox;
    @FXML private Button scene1BrowseButton;
    @FXML private Button scene2BrowseButton;
    @FXML private Button scene3BrowseButton;
    @FXML private Label errorLabel;
    @FXML private Button saveButton;
    @FXML private Button cancelButton;
    @FXML private Button closeButton;

    private final File[] pendingFiles = new File[3];
    private final Double[] durations = new Double[3];
    private final long[] readTokens = new long[3];

    private Stage stage;
    private Window owner;
    private Runnable onSaved;
    private boolean saving;
    private boolean inAppModal;
    private Integer restoreContentId;
    private double dragOffsetX;
    private double dragOffsetY;

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    public static void open(Window owner, Runnable onSaved) throws IOException {
        Path fxml = AssetManagementApp.resolveView("Add_Asset_Dialog.fxml");
        FXMLLoader loader = new FXMLLoader(fxml.toUri().toURL());
        Parent root = loader.load();
        AddAssetDialogController controller = loader.getController();
        controller.owner = owner;
        controller.onSaved = onSaved;
        controller.show(root);
    }

    public static void openRestore(Window owner, int contentId, Runnable onRestored)
            throws IOException, SQLException {
        AssetAdminDao.RestoreData data = AssetAdminDao.restoreData(contentId);
        Path fxml = AssetManagementApp.resolveView("Add_Asset_Dialog.fxml");
        FXMLLoader loader = new FXMLLoader(fxml.toUri().toURL());
        Parent root = loader.load();
        AddAssetDialogController controller = loader.getController();
        controller.owner = owner;
        controller.onSaved = onRestored;
        controller.restoreContentId = contentId;
        controller.initializeRestore(data);
        controller.show(root);
    }

    private void initializeRestore(AssetAdminDao.RestoreData data) throws SQLException {
        boolean movie = "movie".equalsIgnoreCase(data.type());
        if (data.scenes().size() != (movie ? 3 : 1)) {
            throw new SQLException("This asset's scene layout is not supported by the restore form.");
        }

        dialogTitleLabel.setText("Restore asset");
        dialogSubtitleLabel.setText("Choose replacement media files. Existing game history is kept.");
        titleField.setText(data.title());
        if (!categoryBox.getItems().contains(data.category())) {
            categoryBox.getItems().add(data.category());
        }
        categoryBox.setValue(data.category());
        genreBox.setValue(data.genre());
        activeCheck.setSelected(false);
        if (!movie) {
            onSongSelected();
        }

        TextField[] hintFields = {hint1Field, hint2Field, hint3Field};
        for (int i = 0; i < hintFields.length; i++) {
            hintFields[i].setText(i < data.hints().size() ? data.hints().get(i) : "");
        }

        List<ComboBox<Integer>> difficultyBoxes = List.of(
                scene1DifficultyBox, scene2DifficultyBox, scene3DifficultyBox);
        Label[] fileLabels = {scene1NameLabel, scene2NameLabel, scene3NameLabel};
        Label[] metaLabels = {scene1MetaLabel, scene2MetaLabel, scene3MetaLabel};
        for (int i = 0; i < data.scenes().size(); i++) {
            difficultyBoxes.get(i).setValue(data.scenes().get(i).difficulty());
            fileLabels[i].setText("Media file removed");
            metaLabels[i].setText("Choose a replacement file");
        }
        scenesHintLabel.setText(movie
                ? "Choose three replacement clips in scene order."
                : "Choose the replacement audio file.");
        dialogSubtitleLabel.setText("Choose replacement media files. Existing game history is kept.");
        saveButton.setText("Restore asset");

        movieToggle.setDisable(true);
        songToggle.setDisable(true);
        titleField.setDisable(true);
        categoryBox.setDisable(true);
        genreBox.setDisable(true);
        activeCheck.setDisable(true);
        hint1Field.setDisable(true);
        hint2Field.setDisable(true);
        hint3Field.setDisable(true);
        scene1DifficultyBox.setDisable(true);
        scene2DifficultyBox.setDisable(true);
        scene3DifficultyBox.setDisable(true);
    }

    private void show(Parent root) {
        if (AdminModalHost.isAttached()) {
            showInAdmin(root);
            return;
        }

        stage = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            stage.initModality(Modality.APPLICATION_MODAL);
        }
        stage.setTitle("Add asset");

        // Keep the modal inside the visible screen on high-DPI displays.
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double scale = Math.max(1.0, Screen.getPrimary().getOutputScaleX());
        double maxWidth = Math.max(640, screen.getWidth() / scale - 40);
        double maxHeight = Math.max(480, screen.getHeight() / scale - 60);
        if (root instanceof Region region) {
            region.setPrefWidth(Math.min(780, maxWidth));
            region.setPrefHeight(Math.min(720, maxHeight));
        }

        Scene scene = new Scene(root);
        scene.setFill(Color.TRANSPARENT);
        stage.setScene(scene);
        stage.setResizable(false);
        stage.sizeToScene();
        ModalPositioning.blurOwnerUntilHidden(stage, owner);
        stage.setOnShown(event -> {
            centerOnOwner();
            // Keep the form at the top instead of scrolling to the focused field.
            if (formScroll != null) {
                formScroll.setVvalue(0);
                Platform.runLater(() -> formScroll.setVvalue(0));
            }
        });
        stage.setOnCloseRequest(event -> {
            if (saving) {
                event.consume();
            }
        });

        scene.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE && !saving) {
                stage.close();
            }
        });

        headerBox.setOnMousePressed(event -> {
            dragOffsetX = event.getScreenX() - stage.getX();
            dragOffsetY = event.getScreenY() - stage.getY();
        });
        headerBox.setOnMouseDragged(event -> {
            stage.setX(event.getScreenX() - dragOffsetX);
            stage.setY(event.getScreenY() - dragOffsetY);
        });

        stage.showAndWait();
    }

    private void showInAdmin(Parent root) {
        inAppModal = true;
        double width = Math.min(780, Math.max(480, AdminModalHost.availableWidth() - 48));
        double height = Math.min(720, Math.max(420, AdminModalHost.availableHeight() - 48));
        dialogRoot.setPrefSize(width, height);
        AdminModalHost.show(root);
        root.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && !saving) {
                closeDialog();
                event.consume();
            }
        });
        if (formScroll != null) {
            formScroll.setVvalue(0);
            Platform.runLater(() -> formScroll.setVvalue(0));
        }
    }

    private void centerOnOwner() {
        if (owner == null) {
            stage.centerOnScreen();
            return;
        }
        stage.setX(owner.getX() + (owner.getWidth() - stage.getWidth()) / 2);
        stage.setY(owner.getY() + (owner.getHeight() - stage.getHeight()) / 2);
    }

    // ------------------------------------------------------------------
    // Initialisation
    // ------------------------------------------------------------------

    @FXML
    private void initialize() {
        categoryBox.getItems().setAll("International", "Domestic");
        categoryBox.setValue("International");

        try {
            genreBox.getItems().setAll(AssetDao.listGenres());
        } catch (SQLException ignored) {
            // The genre list is optional; the field can still be typed into.
        }

        configureDifficulty(scene1DifficultyBox, 1);
        configureDifficulty(scene2DifficultyBox, 2);
        configureDifficulty(scene3DifficultyBox, 3);

        movieToggle.setSelected(true);
        updateTypeUi();
    }

    private static void configureDifficulty(ComboBox<Integer> box, int value) {
        box.getItems().setAll(1, 2, 3, 4, 5);
        box.setValue(value);
    }

    // ------------------------------------------------------------------
    // Type switch
    // ------------------------------------------------------------------

    @FXML
    private void onMovieSelected() {
        movieToggle.setSelected(true);
        songToggle.setSelected(false);
        updateTypeUi();
    }

    @FXML
    private void onSongSelected() {
        songToggle.setSelected(true);
        movieToggle.setSelected(false);
        updateTypeUi();
    }

    private void updateTypeUi() {
        boolean movie = movieToggle.isSelected();
        scene2Card.setVisible(movie);
        scene2Card.setManaged(movie);
        scene3Card.setVisible(movie);
        scene3Card.setManaged(movie);

        dialogSubtitleLabel.setText(movie
                ? "Add a movie with three scenes"
                : "Add a song with one audio file");
        scenesTitleLabel.setText(movie ? "Scenes" : "Audio file");
        scenesHintLabel.setText(movie
                ? "Choose three clips — duration is read from the file."
                : "Choose one song — duration is read from the file.");

        if (pendingFiles[0] == null) {
            scene1MetaLabel.setText(movie
                    ? "Browse for a video file"
                    : "Browse for an audio file");
        }
        if (pendingFiles[1] == null) {
            scene2MetaLabel.setText("Browse for a video file");
        }
        if (pendingFiles[2] == null) {
            scene3MetaLabel.setText("Browse for a video file");
        }
    }

    // ------------------------------------------------------------------
    // File selection + metadata
    // ------------------------------------------------------------------

    @FXML
    private void onBrowse1() {
        chooseFile(0);
    }

    @FXML
    private void onBrowse2() {
        chooseFile(1);
    }

    @FXML
    private void onBrowse3() {
        chooseFile(2);
    }

    private void chooseFile(int index) {
        boolean movie = movieToggle.isSelected();
        FileChooser chooser = new FileChooser();
        chooser.setTitle(movie ? "Choose scene " + (index + 1) : "Choose audio file");
        if (movie) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    "Video files", "*.mp4", "*.mkv", "*.mov", "*.avi", "*.webm", "*.m4v"));
        } else {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    "Audio files", "*.mp3", "*.m4a", "*.wav", "*.aac", "*.flac", "*.ogg"));
        }
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));

        File file = chooser.showOpenDialog(stage == null ? owner : stage);
        if (file == null) {
            return;
        }

        pendingFiles[index] = file;
        durations[index] = null;
        nameLabel(index).setText(file.getName());
        metaLabel(index).setText("Reading metadata…");
        long token = ++readTokens[index];

        Task<MediaMetadataUtil.MediaInfo> task = new Task<>() {
            @Override
            protected MediaMetadataUtil.MediaInfo call() {
                return MediaMetadataUtil.read(file);
            }
        };
        task.setOnSucceeded(event -> {
            if (readTokens[index] != token || pendingFiles[index] != file) {
                return;
            }
            MediaMetadataUtil.MediaInfo info = task.getValue();
            durations[index] = info.durationSeconds() > 0 ? info.durationSeconds() : null;
            metaLabel(index).setText(formatMeta(file, info));
            applyParsedMetadata(info);
        });
        task.setOnFailed(event -> {
            if (readTokens[index] != token) {
                return;
            }
            metaLabel(index).setText(formatMeta(file, null));
        });

        Thread thread = new Thread(task, "asset-metadata-" + index);
        thread.setDaemon(true);
        thread.start();
    }

    private Label nameLabel(int index) {
        return switch (index) {
            case 0 -> scene1NameLabel;
            case 1 -> scene2NameLabel;
            default -> scene3NameLabel;
        };
    }

    private Label metaLabel(int index) {
        return switch (index) {
            case 0 -> scene1MetaLabel;
            case 1 -> scene2MetaLabel;
            default -> scene3MetaLabel;
        };
    }

    /**
     * Fills the title and genre when the user has not typed them yet. This is
     * what makes "upload a scene and let the form fill itself" work.
     */
    private void applyParsedMetadata(MediaMetadataUtil.MediaInfo info) {
        if (info == null) {
            return;
        }
        if (titleField.getText() == null || titleField.getText().isBlank()) {
            String parsedTitle = info.title();
            if (parsedTitle == null || parsedTitle.isBlank()) {
                File first = pendingFiles[0];
                parsedTitle = first == null ? "" : prettifyFileName(first.getName());
            }
            if (!parsedTitle.isBlank()) {
                titleField.setText(parsedTitle);
            }
        }
        String currentGenre = genreBox.getEditor() == null
                ? ""
                : genreBox.getEditor().getText();
        if (currentGenre.isBlank() && info.genre() != null && !info.genre().isBlank()) {
            genreBox.setValue(info.genre());
        }
    }

    // ------------------------------------------------------------------
    // Save
    // ------------------------------------------------------------------

    @FXML
    private void onSave() {
        errorLabel.setText("");
        String title = titleField.getText() == null ? "" : titleField.getText().trim();
        if (title.isEmpty()) {
            showError("Enter a title for the asset.");
            titleField.requestFocus();
            return;
        }

        boolean movie = movieToggle.isSelected();
        int required = movie ? 3 : 1;
        for (int i = 0; i < required; i++) {
            if (pendingFiles[i] == null) {
                showError(movie
                        ? "Choose all three scene files."
                        : "Choose the audio file.");
                return;
            }
        }

        // A metadata read may still be in flight; read anything missing now.
        for (int i = 0; i < required; i++) {
            if (durations[i] == null) {
                MediaMetadataUtil.MediaInfo info = MediaMetadataUtil.read(pendingFiles[i]);
                if (info.durationSeconds() > 0) {
                    durations[i] = info.durationSeconds();
                }
            }
        }

        String category = categoryBox.getValue() == null
                ? "International"
                : categoryBox.getValue();
        String genre = genreBox.getEditor() == null ? "" : genreBox.getEditor().getText().trim();
        if (genre.isEmpty() && genreBox.getValue() != null) {
            genre = genreBox.getValue().trim();
        }

        List<String> hints = new ArrayList<>();
        addHint(hints, hint1Field);
        addHint(hints, hint2Field);
        addHint(hints, hint3Field);

        int[] difficulty = {
                scene1DifficultyBox.getValue() == null ? 1 : scene1DifficultyBox.getValue(),
                scene2DifficultyBox.getValue() == null ? 2 : scene2DifficultyBox.getValue(),
                scene3DifficultyBox.getValue() == null ? 3 : scene3DifficultyBox.getValue()
        };

        File[] files = pendingFiles.clone();
        Double[] capturedDurations = durations.clone();
        boolean active = activeCheck.isSelected();
        String finalGenre = genre.isBlank() ? null : genre;

        saving = true;
        saveButton.setDisable(true);
        saveButton.setText("Saving…");
        cancelButton.setDisable(true);
        closeButton.setDisable(true);

        Task<Integer> saveTask = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                CopyResult copy = copyIntoLibrary(title, files, required, movie);
                try {
                    if (restoreContentId != null) {
                        List<String> paths = copy.resourcePaths();
                        List<Double> replacementDurations = new ArrayList<>();
                        for (int i = 0; i < required; i++) {
                            replacementDurations.add(capturedDurations[i]);
                        }
                        if (!AssetAdminDao.restore(restoreContentId, AdminSession.id(), title,
                                paths, replacementDurations)) {
                            throw new SQLException("This asset is no longer marked as deleted.");
                        }
                        return restoreContentId;
                    }
                    List<AssetDao.SceneInput> scenes = new ArrayList<>();
                    for (int i = 0; i < required; i++) {
                        scenes.add(new AssetDao.SceneInput(
                                copy.resourcePaths().get(i),
                                difficulty[i],
                                capturedDurations[i]));
                    }
                    AssetDao.NewAsset asset = new AssetDao.NewAsset(
                            movie ? "movie" : "song",
                            title,
                            category.toLowerCase(Locale.ROOT),
                            active,
                            finalGenre,
                            hints,
                            scenes);
                    return AssetDao.insertAsset(asset);
                } catch (Exception ex) {
                    deleteRecursively(copy.directory());
                    deleteRecursively(copy.buildDirectory());
                    throw ex;
                }
            }
        };
        saveTask.setOnSucceeded(event -> {
            if (onSaved != null) {
                onSaved.run();
            }
            closeDialog();
        });
        saveTask.setOnFailed(event -> {
            saving = false;
            saveButton.setDisable(false);
            saveButton.setText("Save asset");
            cancelButton.setDisable(false);
            closeButton.setDisable(false);
            showError("Could not save: " + rootMessage(saveTask.getException()));
        });

        Thread thread = new Thread(saveTask, "asset-save");
        thread.setDaemon(true);
        thread.start();
    }

    private static void addHint(List<String> hints, TextField field) {
        if (field.getText() != null && !field.getText().isBlank()) {
            hints.add(field.getText().trim());
        }
    }

    @FXML
    private void onClose() {
        if (!saving) {
            closeDialog();
        }
    }

    private void closeDialog() {
        if (inAppModal) {
            inAppModal = false;
            AdminModalHost.hide();
        } else if (stage != null) {
            stage.close();
        }
    }

    // ------------------------------------------------------------------
    // File copying
    // ------------------------------------------------------------------

    private static CopyResult copyIntoLibrary(String title, File[] files, int count,
                                              boolean movie) throws IOException {
        Files.createDirectories(MEDIA_LIBRARY);
        String baseName = sanitizeFolderName(title);
        Path directory = MEDIA_LIBRARY.resolve(baseName);
        int suffix = 2;
        while (Files.exists(directory)) {
            directory = MEDIA_LIBRARY.resolve(baseName + " (" + suffix++ + ")");
        }
        Files.createDirectories(directory);

        Path buildDirectory = null;
        if (Files.isDirectory(Path.of("target/classes"))) {
            Files.createDirectories(MEDIA_LIBRARY_BUILD);
            buildDirectory = MEDIA_LIBRARY_BUILD.resolve(directory.getFileName().toString());
            Files.createDirectories(buildDirectory);
        }

        List<String> resourcePaths = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                String extension = extensionOf(files[i].getName());
                String fileName = (movie ? "scene" + (i + 1) : "audio") + extension;
                Files.copy(files[i].toPath(), directory.resolve(fileName),
                        StandardCopyOption.REPLACE_EXISTING);
                if (buildDirectory != null) {
                    Files.copy(files[i].toPath(), buildDirectory.resolve(fileName),
                            StandardCopyOption.REPLACE_EXISTING);
                }
                resourcePaths.add("/assets/VideoFiles/"
                        + directory.getFileName() + "/" + fileName);
            }
        } catch (IOException ex) {
            deleteRecursively(directory);
            deleteRecursively(buildDirectory);
            throw ex;
        }
        return new CopyResult(directory, buildDirectory, resourcePaths);
    }

    private static String sanitizeFolderName(String title) {
        String cleaned = title
                .replaceAll("[\\\\/:*?\"<>|]", "_")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty()) {
            cleaned = "Untitled";
        }
        if (cleaned.length() > 80) {
            cleaned = cleaned.substring(0, 80).trim();
        }
        if (cleaned.matches("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) {
            cleaned = "_" + cleaned;
        }
        return cleaned;
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best effort cleanup.
                }
            });
        } catch (IOException ignored) {
            // Nothing else to do.
        }
    }

    // ------------------------------------------------------------------
    // Formatting / errors
    // ------------------------------------------------------------------

    private static String formatMeta(File file, MediaMetadataUtil.MediaInfo info) {
        String size = humanSize(file.length());
        if (info == null || info.durationSeconds() <= 0) {
            return "Duration unknown · " + size;
        }
        return "Duration " + formatDuration(info.durationSeconds()) + " · " + size;
    }

    private static String formatDuration(double seconds) {
        long total = Math.round(seconds);
        return (total / 60) + ":" + String.format("%02d", total % 60);
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes / 1024.0;
        if (value < 1024) {
            return String.format(Locale.ROOT, "%.1f KB", value);
        }
        value /= 1024.0;
        if (value < 1024) {
            return String.format(Locale.ROOT, "%.1f MB", value);
        }
        return String.format(Locale.ROOT, "%.2f GB", value / 1024.0);
    }

    private static String prettifyFileName(String fileName) {
        String name = fileName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        name = name.replace('_', ' ').replace('.', ' ').replace('-', ' ');
        name = name.replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (String word : name.split(" ")) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                builder.append(word.substring(1));
            }
        }
        return builder.toString();
    }

    private void showError(String message) {
        errorLabel.setText(message);
    }

    private static String rootMessage(Throwable throwable) {
        if (throwable == null) {
            return "Unknown error";
        }
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank()
                ? current.getClass().getSimpleName()
                : message;
    }

    private record CopyResult(Path directory, Path buildDirectory, List<String> resourcePaths) {
    }
}
