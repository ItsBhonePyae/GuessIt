package MainApp.controller;

import MainApp.admin.util.ThemeManager;
import MainApp.dao.AssetDao;
import MainApp.util.AssetTypes;
import MainApp.util.MediaMetadataUtil;
import MainApp.util.Icons;

import MainApp.admin.dao.AssetAdminDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.ThemeManager;
import MainApp.genius.GeniusClient;
import MainApp.genius.GeniusConfig;
import MainApp.genius.GeniusSong;
import MainApp.tmdb.PosterStore;
import MainApp.tmdb.TmdbClient;
import MainApp.tmdb.TmdbConfig;
import MainApp.tmdb.TmdbImages;
import MainApp.tmdb.TmdbMovie;
import MainApp.wikidata.WikidataCelebrity;
import MainApp.wikidata.WikidataClient;
import MainApp.wikidata.WikidataImages;
import MainApp.util.Anim;
import MainApp.util.Branding;
import MainApp.util.ModalPositioning;
import org.kordamp.ikonli.feather.Feather;
import javafx.concurrent.Task;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.util.Duration;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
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
import java.util.Collections;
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
    private static final String MEDIA_RESOURCE_PREFIX = "/assets/VideoFiles/";
    /** One Commons thumbnail size for the preview and the saved poster. */
    private static final int CELEBRITY_POSTER_WIDTH = 600;

    @FXML private StackPane dialogRoot;
    @FXML private VBox dialogCard;
    @FXML private StackPane saveOverlay;
    @FXML private StackPane saveLoaderGraphic;
    @FXML private HBox headerBox;
    @FXML private ScrollPane formScroll;
    @FXML private Label dialogTitleLabel;
    @FXML private Label dialogSubtitleLabel;
    @FXML private ToggleButton movieToggle;
    @FXML private ToggleButton songToggle;
    @FXML private ToggleButton celebrityToggle;
    @FXML private ToggleButton esterEggToggle;
    @FXML private VBox lookupBlock;
    @FXML private TextField titleField;
    @FXML private VBox celebrityPosterBlock;
    @FXML private Label posterBlockTitleLabel;
    @FXML private Label posterBlockHintLabel;
    @FXML private StackPane celebrityPosterPreview;
    @FXML private Button chooseCelebrityPosterButton;
    @FXML private Button clearCelebrityPosterButton;
    @FXML private GridPane categoryGenreGrid;
    @FXML private ToggleButton internationalToggle;
    @FXML private ToggleButton domesticToggle;
    @FXML private ScrollPane genreScroll;
    @FXML private FlowPane genreTags;
    @FXML private TextField genreInput;
    @FXML private Button addGenreButton;
    @FXML private CheckBox activeCheck;
    @FXML private VBox manualQuestionBlock;
    @FXML private Label manualQuestionModeLabel;
    @FXML private ToggleButton manualQuestionToggle;
    @FXML private VBox manualDistractorFields;
    @FXML private Label manualDistractorHintLabel;
    @FXML private TextField manualDistractor1Field;
    @FXML private TextField manualDistractor2Field;
    @FXML private TextField manualDistractor3Field;
    @FXML private TextField manualDistractor4Field;
    @FXML private TextField manualDistractor5Field;
    @FXML private Label scenesTitleLabel;
    @FXML private Label scenesHintLabel;
    @FXML private VBox scenesBlock;
    @FXML private StackPane scene1CardWrap;
    @FXML private StackPane scene2CardWrap;
    @FXML private StackPane scene3CardWrap;
    @FXML private VBox scene1Card;
    @FXML private VBox scene2Card;
    @FXML private VBox scene3Card;
    @FXML private VBox scene1HintPane;
    @FXML private VBox scene2HintPane;
    @FXML private VBox scene3HintPane;
    @FXML private TextField scene1HintField;
    @FXML private TextField scene2HintField;
    @FXML private TextField scene3HintField;
    @FXML private Button scene1HintButton;
    @FXML private Button scene2HintButton;
    @FXML private Button scene3HintButton;
    @FXML private Label scene1NameLabel;
    @FXML private Label scene2NameLabel;
    @FXML private Label scene3NameLabel;
    @FXML private Label scene1MetaLabel;
    @FXML private Label scene2MetaLabel;
    @FXML private Label scene3MetaLabel;
    @FXML private Label scene1DifficultyLabel;
    @FXML private Label scene2DifficultyLabel;
    @FXML private Label scene3DifficultyLabel;
    @FXML private Button scene1BrowseButton;
    @FXML private Button scene2BrowseButton;
    @FXML private Button scene3BrowseButton;
    @FXML private Button scene1ClearButton;
    @FXML private Button scene2ClearButton;
    @FXML private Button scene3ClearButton;
    @FXML private Label errorLabel;
    @FXML private Button saveButton;
    @FXML private Button cancelButton;
    @FXML private Button closeButton;

    // TMDB lookup
    @FXML private TextField tmdbSearchField;
    @FXML private Label searchTitleLabel;
    @FXML private Button tmdbSearchButton;
    @FXML private ListView<Object> tmdbResults;
    @FXML private StackPane tmdbLoading;
    @FXML private HBox tmdbSelection;
    @FXML private Button clearTmdbButton;
    @FXML private StackPane posterPreview;
    @FXML private Label tmdbTitleLabel;
    @FXML private Label tmdbMetaLabel;
    @FXML private Label tmdbGenresLabel;

    private TmdbMovie selectedMovie;
    private GeniusSong selectedTrack;
    private WikidataCelebrity selectedCelebrity;
    private File pendingCelebrityPoster;
    private String existingCelebrityPoster;

    private record GeniusPick(GeniusSong song, String genre) {
    }

    private final File[] pendingFiles = new File[3];
    private final Double[] durations = new Double[3];
    private final long[] readTokens = new long[3];
    private final boolean[] editExistingCleared = new boolean[3];
    private final Timeline[] hintAnimations = new Timeline[3];
    private final boolean[] hintOpen = new boolean[3];
    private final List<String> selectedGenres = new ArrayList<>();
    private final List<Integer> editDifficulties = new ArrayList<>();

    private Stage stage;
    private Window owner;
    private Runnable onSaved;
    private boolean saving;
    private boolean inAppModal;
    private Integer restoreContentId;
    private Integer editContentId;
    private AssetAdminDao.EditData editData;
    private String saveButtonLabel = "Save asset";
    private int posterRequest;
    private int celebrityPosterRequest;
    private int searchRequest;
    private RotateTransition saveSpin;
    private final PauseTransition searchTypingDebounce =
            new PauseTransition(Duration.millis(600));
    private double dragOffsetX;
    private double dragOffsetY;

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    public static void open(Window owner, Runnable onSaved) throws IOException {
        Path fxml = resolveView("Add_Asset_Dialog.fxml");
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
        Path fxml = resolveView("Add_Asset_Dialog.fxml");
        FXMLLoader loader = new FXMLLoader(fxml.toUri().toURL());
        Parent root = loader.load();
        AddAssetDialogController controller = loader.getController();
        controller.owner = owner;
        controller.onSaved = onRestored;
        controller.restoreContentId = contentId;
        controller.initializeRestore(data);
        controller.show(root);
    }

    /**
     * Opens the same form in edit mode: the details, hints, difficulty and
     * (optionally) the poster change, while the media files stay untouched.
     */
    public static void openEdit(Window owner, int contentId, Runnable onSaved)
            throws IOException, SQLException {
        AssetAdminDao.EditData data = AssetAdminDao.editData(contentId);
        Path fxml = resolveView("Add_Asset_Dialog.fxml");
        FXMLLoader loader = new FXMLLoader(fxml.toUri().toURL());
        Parent root = loader.load();
        AddAssetDialogController controller = loader.getController();
        controller.owner = owner;
        controller.onSaved = onSaved;
        controller.editContentId = contentId;
        controller.initializeEdit(data);
        controller.show(root);
    }

    private void initializeEdit(AssetAdminDao.EditData data) {
        editData = data;
        String type = AssetTypes.normalize(data.type());
        existingCelebrityPoster = data.posterFile();
        pendingCelebrityPoster = null;
        selectType(type);

        saveButtonLabel = "Save changes";
        dialogTitleLabel.setText("Edit asset");
        dialogSubtitleLabel.setText("Change the details, hints, difficulty or replace a cleared file.");
        saveButton.setText(saveButtonLabel);

        titleField.setText(data.title());
        setCategory("domestic".equalsIgnoreCase(data.category()));
        selectedGenres.clear();
        if (AssetTypes.isGameType(type)) {
            selectedGenres.addAll(data.genres());
        }
        renderGenreTags();
        activeCheck.setSelected(data.active());

        TextField[] hintFields = hintFields();
        for (int i = 0; i < hintFields.length; i++) {
            String hint = i < data.hints().size() ? data.hints().get(i) : "";
            hintFields[i].setText(hint);
            if (!hint.isBlank()) {
                showHintPaneImmediately(i);
            }
        }
        loadManualDistractors(data.manualDistractors());

        Label[] difficultyLabels = {scene1DifficultyLabel, scene2DifficultyLabel, scene3DifficultyLabel};
        Label[] nameLabels = {scene1NameLabel, scene2NameLabel, scene3NameLabel};
        Label[] metaLabels = {scene1MetaLabel, scene2MetaLabel, scene3MetaLabel};
        editDifficulties.clear();
        for (int i = 0; i < 3; i++) {
            editExistingCleared[i] = false;
        }
        for (int i = 0; i < data.scenes().size() && i < difficultyLabels.length; i++) {
            int level = data.scenes().get(i).difficulty();
            editDifficulties.add(level);
            setDifficultyLabel(difficultyLabels[i], level);
            nameLabels[i].setText(fileName(data.scenes().get(i).filePath()));
            metaLabels[i].setText("Already in the library");
        }
        if (AssetTypes.sceneCount(type) > 0) {
            scenesHintLabel.setText(switch (type) {
                case AssetTypes.MOVIE -> "Pick a new file to overwrite a scene in the library; "
                        + "difficulty is kept. ✕ removes the clip.";
                case AssetTypes.SONG -> "Pick a new audio file to overwrite the one in the library; "
                        + "✕ removes it.";
                default -> "Pick a new video file to overwrite the one in the library; ✕ removes it.";
            });
        }
        for (int i = 0; i < AssetTypes.sceneCount(type); i++) {
            updateClearButton(i);
        }

        // Type and media files are fixed once an asset exists.
        setTypeTogglesDisabled(true);

        if (AssetTypes.isGameType(type) && tmdbSearchField != null) {
            showStoredPoster(data);
        }
        if (AssetTypes.CELEBRITY.equals(type)) {
            renderCelebrityPoster();
        }
    }

    /** Shows the saved poster and metadata when the edit form opens. */
    private void showStoredPoster(AssetAdminDao.EditData data) {
        if (posterPreview == null) {
            return;
        }
        posterPreview.getChildren().clear();
        posterRequest++;

        boolean hasPoster = data.posterFile() != null && !data.posterFile().isBlank();
        boolean hasMeta = data.releaseYear() > 0
                || (data.overview() != null && !data.overview().isBlank());
        if (hasPoster || hasMeta) {
            tmdbSelection.setVisible(true);
            tmdbSelection.setManaged(true);
            tmdbTitleLabel.setText(data.title()
                    + (data.releaseYear() > 0 ? " (" + data.releaseYear() + ")" : ""));
            tmdbMetaLabel.setText(hasPoster ? "Current saved poster" : "Saved asset");
            String details = shorten(data.overview(), 150);
            if (details.isBlank()) {
                details = String.join(", ", data.genres());
            }
            tmdbGenresLabel.setText(details);
        } else {
            tmdbSelection.setVisible(false);
            tmdbSelection.setManaged(false);
        }

        Image poster = hasPoster ? PosterStore.load(data.posterFile(), 320) : null;
        if (poster != null) {
            ImageView view = new ImageView(poster);
            view.setFitWidth(posterPreview.getMaxWidth());
            view.setFitHeight(posterPreview.getMaxHeight());
            view.setPreserveRatio(true);
            view.setSmooth(true);
            posterPreview.getChildren().setAll(view);
        } else {
            showPosterPlaceholder();
        }
    }

    private static String fileName(String path) {
        if (path == null || path.isBlank()) {
            return "Media file";
        }
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private void initializeRestore(AssetAdminDao.RestoreData data) throws SQLException {
        String type = AssetTypes.normalize(data.type());
        int expected = AssetTypes.sceneCount(type);
        if (data.scenes().size() != expected) {
            throw new SQLException("This asset's media layout is not supported by the restore form.");
        }

        existingCelebrityPoster = data.posterFile();
        pendingCelebrityPoster = null;
        selectType(type);

        dialogTitleLabel.setText("Restore asset");
        dialogSubtitleLabel.setText(expected > 0
                ? "Choose replacement media files. Existing game history is kept."
                : "Restore this celebrity asset. Existing game history is kept.");
        titleField.setText(data.title());
        setCategory("domestic".equalsIgnoreCase(data.category()));
        selectedGenres.clear();
        if (AssetTypes.isGameType(type) && data.genre() != null && !data.genre().isBlank()) {
            selectedGenres.add(data.genre().trim());
        }
        renderGenreTags();
        activeCheck.setSelected(false);

        TextField[] hintFields = hintFields();
        for (int i = 0; i < hintFields.length; i++) {
            String hint = i < data.hints().size() ? data.hints().get(i) : "";
            hintFields[i].setText(hint);
            if (!hint.isBlank()) {
                showHintPaneImmediately(i);
            }
        }
        loadManualDistractors(data.manualDistractors());

        Label[] difficultyLabels = {scene1DifficultyLabel, scene2DifficultyLabel, scene3DifficultyLabel};
        Label[] fileLabels = {scene1NameLabel, scene2NameLabel, scene3NameLabel};
        Label[] metaLabels = {scene1MetaLabel, scene2MetaLabel, scene3MetaLabel};
        for (int i = 0; i < data.scenes().size(); i++) {
            setDifficultyLabel(difficultyLabels[i], data.scenes().get(i).difficulty());
            fileLabels[i].setText("Media file removed");
            metaLabels[i].setText("Choose a replacement file");
        }
        if (expected > 0) {
            scenesHintLabel.setText(switch (type) {
                case AssetTypes.MOVIE -> "Choose three replacement clips in scene order.";
                case AssetTypes.SONG -> "Choose the replacement audio file.";
                default -> "Choose the replacement video file.";
            });
        }
        saveButton.setText("Restore asset");
        saveButtonLabel = "Restore asset";

        setTypeTogglesDisabled(true);
        titleField.setDisable(true);
        internationalToggle.setDisable(true);
        domesticToggle.setDisable(true);
        genreInput.setDisable(true);
        addGenreButton.setDisable(true);
        genreTags.setDisable(true);
        activeCheck.setDisable(true);
        for (TextField field : hintFields()) {
            if (field != null) {
                field.setDisable(true);
            }
        }
        for (Button button : hintButtons()) {
            if (button != null) {
                button.setDisable(true);
            }
        }
        setManualQuestionDisabled(true);
        chooseCelebrityPosterButton.setDisable(true);
        clearCelebrityPosterButton.setDisable(true);

        if (tmdbSearchField != null) {
            tmdbSearchField.setDisable(true);
            tmdbSearchButton.setDisable(true);
        }
    }

    /** Finds the dialog FXML in this app's view folder or on the classpath. */
    private static Path resolveView(String fileName) {
        Path source = Path.of("src/main/java/MainApp/view", fileName);
        if (Files.exists(source)) {
            return source;
        }
        Path working = Path.of(System.getProperty("user.dir"),
                "src/main/java/MainApp/view", fileName);
        if (Files.exists(working)) {
            return working;
        }
        try {
            return Path.of(AddAssetDialogController.class
                    .getResource("/fxml/MainApp/" + fileName).toURI());
        } catch (Exception e) {
            throw new IllegalStateException("Could not find MainApp/view/" + fileName, e);
        }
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
            // Let the dialog hug its form: short forms (a song, no TMDB
            // results) stay compact instead of leaving an empty band over
            // the footer; long ones scroll.
            region.applyCss();
            double wanted = Math.min(region.prefHeight(-1), maxHeight);
            region.setPrefHeight(Math.max(420, wanted));
        }

        Scene scene = new Scene(root);
        ThemeManager.apply(root);
        scene.setFill(Color.TRANSPARENT);
        stage.setScene(scene);
        stage.setResizable(false);
        stage.sizeToScene();
        ModalPositioning.blurOwnerUntilHidden(stage, owner);
        Anim.prepareModal(root);
        stage.setOnShown(event -> {
            centerOnOwner();
            Anim.modalIn(root);
            // Keep the form at the top instead of scrolling to the focused field.
            if (formScroll != null) {
                formScroll.setVvalue(0);
                Platform.runLater(() -> formScroll.setVvalue(0));
            }
        });
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN,
                event -> {
                    Anim.cancelSlideIn(root);
                    stopTmdbLoading();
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
        dialogRoot.setPrefWidth(width);
        // The computed height is capped by the overlay, so a short form
        // closes the gap above the footer instead of stretching to fill.
        dialogRoot.setPrefHeight(Region.USE_COMPUTED_SIZE);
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
        Icons.on(closeButton, Feather.X, 18);
        Icons.on(clearTmdbButton, Feather.X, 14);
        Icons.on(scene1ClearButton, Feather.X, 10);
        Icons.on(scene2ClearButton, Feather.X, 10);
        Icons.on(scene3ClearButton, Feather.X, 10);

        internationalToggle.setSelected(true);
        genreScroll.prefHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(() -> {
            double width = genreTags.getWidth() > 0 ? genreTags.getWidth() : 380;
            double contentHeight = genreTags.prefHeight(width);
            return Math.max(34, Math.min(130, contentHeight + 2));
        }, genreTags.widthProperty(), genreTags.getChildrenUnmodifiable()));
        // Keep the VBox from shrinking the list below its content height; once
        // it reaches the cap the inner scroll bar takes over.
        genreScroll.minHeightProperty().bind(genreScroll.prefHeightProperty());
        renderGenreTags();
        initSaveLoader();
        configureHintPanes();

        selectType(AssetTypes.MOVIE);
        configureTmdb();

        // Keep the poster preview's rounded corners when an image is shown.
        Rectangle previewClip = new Rectangle();
        previewClip.setArcWidth(20);
        previewClip.setArcHeight(20);
        previewClip.widthProperty().bind(posterPreview.widthProperty());
        previewClip.heightProperty().bind(posterPreview.heightProperty());
        posterPreview.setClip(previewClip);
        showPosterPlaceholder();

        Rectangle celebrityClip = new Rectangle();
        celebrityClip.setArcWidth(20);
        celebrityClip.setArcHeight(20);
        celebrityClip.widthProperty().bind(celebrityPosterPreview.widthProperty());
        celebrityClip.heightProperty().bind(celebrityPosterPreview.heightProperty());
        celebrityPosterPreview.setClip(celebrityClip);
        renderCelebrityPoster();

        // The clear button hangs off the top-right corner of each file card.
        Insets cardInset = new Insets(10, 10, 0, 0);
        scene1Card.setMaxWidth(Double.MAX_VALUE);
        scene2Card.setMaxWidth(Double.MAX_VALUE);
        scene3Card.setMaxWidth(Double.MAX_VALUE);
        // Let a sliding hint pane grow the card instead of being squeezed
        // by the scroll pane's fit-to-height layout.
        scene1CardWrap.setMinHeight(Region.USE_PREF_SIZE);
        scene2CardWrap.setMinHeight(Region.USE_PREF_SIZE);
        scene3CardWrap.setMinHeight(Region.USE_PREF_SIZE);
        StackPane.setMargin(scene1Card, cardInset);
        StackPane.setMargin(scene2Card, cardInset);
        StackPane.setMargin(scene3Card, cardInset);
        StackPane.setAlignment(scene1ClearButton, Pos.TOP_RIGHT);
        StackPane.setAlignment(scene2ClearButton, Pos.TOP_RIGHT);
        StackPane.setAlignment(scene3ClearButton, Pos.TOP_RIGHT);
    }

    // ------------------------------------------------------------------
    // TMDB lookup
    // ------------------------------------------------------------------

    private void configureTmdb() {
        tmdbResults.setCellFactory(list -> new ListCell<>() {
            private final ImageView thumb = new ImageView();
            private final Label name = new Label();
            private final Label meta = new Label();
            private final HBox box;

            {
                thumb.setPreserveRatio(true);
                thumb.setSmooth(true);
                name.getStyleClass().add("tmdb-result-name");
                meta.getStyleClass().add("tmdb-result-meta");
                box = new HBox(12, thumb, new VBox(4, name, meta));
                box.setAlignment(Pos.CENTER_LEFT);
            }

            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                if (item instanceof TmdbMovie movie) {
                    thumb.setFitWidth(56);
                    thumb.setFitHeight(84);
                    name.setText(movie.title());
                    meta.setText(movie.metaLine());
                    Image ready = TmdbImages.cached("w92", movie.posterPath());
                    thumb.setImage(ready);
                    if (ready == null) {
                        TmdbImages.load("w92", movie.posterPath(), image -> {
                            if (getItem() == movie) {
                                thumb.setImage(image);
                            }
                        });
                    }
                } else if (item instanceof GeniusSong track) {
                    thumb.setFitWidth(56);
                    thumb.setFitHeight(56);
                    name.setText(track.title());
                    meta.setText(track.metaLine());
                    Image art = null;
                    if (track.hasArt()) {
                        try {
                            art = new Image(track.artUrl(), 56, 56, true, true, true);
                        } catch (RuntimeException ignored) {
                            art = null;
                        }
                    }
                    thumb.setImage(art);
                } else if (item instanceof WikidataCelebrity celebrity) {
                    thumb.setFitWidth(56);
                    thumb.setFitHeight(84);
                    name.setText(celebrity.name());
                    meta.setText(celebrity.metaLine());
                    Image art = WikidataImages.cached(celebrity, 200);
                    thumb.setImage(art);
                    if (art == null && celebrity.hasPoster()) {
                        WikidataCelebrity requested = celebrity;
                        WikidataImages.load(celebrity, 200, image -> {
                            if (getItem() == requested) {
                                thumb.setImage(image);
                            }
                        });
                    }
                }
                setGraphic(box);
            }
        });

        tmdbResults.getSelectionModel().selectedItemProperty().addListener(
                (observable, before, item) -> {
                    if (item instanceof TmdbMovie movie) {
                        pickTmdbMovie(movie);
                    } else if (item instanceof GeniusSong track) {
                        pickGeniusSong(track);
                    } else if (item instanceof WikidataCelebrity celebrity) {
                        pickCelebrity(celebrity);
                    }
                });
        tmdbResults.setFixedCellSize(100);

        // Live search: after a short pause, the typed title is searched.
        searchTypingDebounce.setOnFinished(event -> {
            String typed = tmdbSearchField.getText() == null
                    ? "" : tmdbSearchField.getText().trim();
            if (typed.length() >= 2) {
                onTmdbSearch();
            }
        });
        tmdbSearchField.textProperty().addListener(
                (observable, before, after) -> searchTypingDebounce.playFromStart());

        updateSearchUi(selectedType());
    }

    /** Updates the lookup card for the selected content type. */
    private void updateSearchUi(String type) {
        boolean movie = AssetTypes.MOVIE.equals(type);
        boolean song = AssetTypes.SONG.equals(type);
        if (searchTitleLabel != null) {
            searchTitleLabel.setText(movie ? "Find a movie"
                    : song ? "Find a song" : "Find a celebrity");
        }
        if (tmdbSearchField != null) {
            tmdbSearchField.setPromptText(movie
                    ? "Movie title, then Enter"
                    : song ? "Song or artist, then Enter"
                    : "Celebrity name, then Enter");
        }
    }

    @FXML
    private void onTmdbSearch() {
        String query = tmdbSearchField.getText() == null ? "" : tmdbSearchField.getText().trim();
        String type = selectedType();
        boolean movieSearch = AssetTypes.MOVIE.equals(type);
        boolean songSearch = AssetTypes.SONG.equals(type);
        boolean celebritySearch = AssetTypes.CELEBRITY.equals(type);
        errorLabel.setText("");
        if (query.isEmpty()) {
            errorLabel.setText(movieSearch
                    ? "Type a movie title first."
                    : songSearch ? "Type a song title or artist first."
                    : "Type a celebrity name first.");
            return;
        }
        if (movieSearch && !TmdbConfig.configured()) {
            errorLabel.setText("Movie search is not set up yet (missing API key). "
                    + "Fill the fields manually.");
            return;
        }
        if (songSearch && !GeniusConfig.configured()) {
            errorLabel.setText("Song search is not set up yet (missing API key). "
                    + "Add the song search key to .env or set the environment variable.");
            return;
        }
        if (!movieSearch && !songSearch && !celebritySearch) {
            return;
        }

        tmdbSearchButton.setDisable(true);
        int token = ++searchRequest;
        startTmdbLoading();

        if (movieSearch) {
            Task<java.util.List<TmdbMovie>> task = new Task<>() {
                @Override
                protected java.util.List<TmdbMovie> call() throws Exception {
                    return TmdbClient.search(query);
                }
            };
            task.setOnSucceeded(event -> {
                if (token != searchRequest) {
                    return; // A newer search owns the results.
                }
                tmdbSearchButton.setDisable(false);
                stopTmdbLoading();
                java.util.List<TmdbMovie> movies = task.getValue();
                tmdbResults.setItems(javafx.collections.FXCollections.observableArrayList(movies));
                boolean found = !movies.isEmpty();
                tmdbResults.setVisible(found);
                tmdbResults.setManaged(found);
            });
            task.setOnFailed(event -> handleSearchFailure(token, task.getException()));
            Thread thread = new Thread(task, "tmdb-search");
            thread.setDaemon(true);
            thread.start();
        } else if (songSearch) {
            Task<java.util.List<GeniusSong>> task = new Task<>() {
                @Override
                protected java.util.List<GeniusSong> call() throws Exception {
                    return GeniusClient.search(query);
                }
            };
            task.setOnSucceeded(event -> {
                if (token != searchRequest) {
                    return; // A newer search owns the results.
                }
                tmdbSearchButton.setDisable(false);
                stopTmdbLoading();
                java.util.List<GeniusSong> tracks = task.getValue();
                tmdbResults.setItems(javafx.collections.FXCollections.observableArrayList(tracks));
                boolean found = !tracks.isEmpty();
                tmdbResults.setVisible(found);
                tmdbResults.setManaged(found);
            });
            task.setOnFailed(event -> handleSearchFailure(token, task.getException()));
            Thread thread = new Thread(task, "genius-search");
            thread.setDaemon(true);
            thread.start();
        } else {
            Task<java.util.List<WikidataCelebrity>> task = new Task<>() {
                @Override
                protected java.util.List<WikidataCelebrity> call() throws Exception {
                    return WikidataClient.search(query);
                }
            };
            task.setOnSucceeded(event -> {
                if (token != searchRequest) {
                    return; // A newer search owns the results.
                }
                tmdbSearchButton.setDisable(false);
                stopTmdbLoading();
                java.util.List<WikidataCelebrity> people = task.getValue();
                tmdbResults.setItems(javafx.collections.FXCollections.observableArrayList(people));
                boolean found = !people.isEmpty();
                tmdbResults.setVisible(found);
                tmdbResults.setManaged(found);
            });
            task.setOnFailed(event -> handleSearchFailure(token, task.getException()));
            Thread thread = new Thread(task, "wikidata-search");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Common failure path: only the search that still owns the results updates the UI. */
    private void handleSearchFailure(int token, Throwable exception) {
        if (token != searchRequest) {
            return;
        }
        tmdbSearchButton.setDisable(false);
        stopTmdbLoading();
        errorLabel.setText(message(exception));
    }

    /** Shows only the "Searching..." label while a search is running. */
    private void startTmdbLoading() {
        tmdbResults.setVisible(false);
        tmdbResults.setManaged(false);
        if (tmdbLoading == null) {
            return;
        }
        tmdbLoading.setVisible(true);
        tmdbLoading.setManaged(true);
    }

    private void stopTmdbLoading() {
        if (tmdbLoading != null) {
            tmdbLoading.setVisible(false);
            tmdbLoading.setManaged(false);
        }
    }

    private void pickTmdbMovie(TmdbMovie movie) {
        selectedMovie = movie;
        selectedTrack = null;
        applyTmdbToForm(movie);
        showSelection(movie);
        tmdbResults.setVisible(false);
        tmdbResults.setManaged(false);

        Task<TmdbMovie> task = new Task<>() {
            @Override
            protected TmdbMovie call() throws Exception {
                return TmdbClient.details(movie.id());
            }
        };
        task.setOnSucceeded(event -> {
            TmdbMovie full = task.getValue();
            selectedMovie = full;
            applyTmdbToForm(full);
            showSelection(full);
        });
        task.setOnFailed(event -> {
            // The search result already filled the form.
        });

        Thread thread = new Thread(task, "tmdb-details");
        thread.setDaemon(true);
        thread.start();
    }

    private void pickGeniusSong(GeniusSong track) {
        selectedTrack = track;
        selectedMovie = null;
        if (track.title() != null && !track.title().isBlank()) {
            titleField.setText(track.title());
        }
        showTrackSelection(track);
        tmdbResults.setVisible(false);
        tmdbResults.setManaged(false);
        tmdbResults.getSelectionModel().clearSelection();
        // Fill a genre immediately so the tag is visible while details load;
        // the background lookup replaces it with the real genre when known.
        applyGeniusToForm(track, "Music");

        Task<GeniusPick> task = new Task<>() {
            @Override
            protected GeniusPick call() {
                GeniusSong full = track;
                try {
                    full = GeniusClient.details(track.id());
                } catch (Exception ignored) {
                    // Search fields are still enough to fill the form.
                }
                String genre = "";
                try {
                    genre = MainApp.util.SongGenreLookup.lookup(full.title(), full.artist());
                } catch (Exception ignored) {
                    // Fallback genre below keeps the field filled.
                }
                if (genre == null || genre.isBlank()) {
                    genre = "Music";
                }
                return new GeniusPick(full, genre);
            }
        };
        task.setOnSucceeded(event -> {
            if (selectedTrack == null || selectedTrack.id() != track.id()) {
                return; // A newer pick owns the selection card now.
            }
            GeniusPick picked = task.getValue();
            GeniusSong full = picked.song();
            selectedTrack = full;
            applyGeniusToForm(full, picked.genre());
            showTrackSelection(full);
        });
        task.setOnFailed(event -> {
            if (selectedTrack == null || selectedTrack.id() != track.id()) {
                return;
            }
            applyGeniusToForm(track, "Music");
        });
        Thread thread = new Thread(task, "genius-details");
        thread.setDaemon(true);
        thread.start();
    }

    /** Fills the name and poster from a picked Wikidata celebrity. */
    private void pickCelebrity(WikidataCelebrity celebrity) {
        selectedCelebrity = celebrity;
        selectedMovie = null;
        selectedTrack = null;
        pendingCelebrityPoster = null;
        if (celebrity.name() != null && !celebrity.name().isBlank()) {
            titleField.setText(celebrity.name());
        }
        errorLabel.setText("");
        tmdbResults.setVisible(false);
        tmdbResults.setManaged(false);
        tmdbResults.getSelectionModel().clearSelection();
        showCelebritySelection(celebrity);
        renderCelebrityPoster();
    }

    private void showCelebritySelection(WikidataCelebrity celebrity) {
        tmdbSelection.setVisible(true);
        tmdbSelection.setManaged(true);
        tmdbTitleLabel.setText(celebrity.name());
        tmdbMetaLabel.setText(celebrity.metaLine());
        tmdbGenresLabel.setText(celebrity.hasPoster()
                ? "Poster from Wikimedia Commons"
                : "No poster on Wikidata - choose one below");

        posterPreview.getChildren().clear();
        int token = ++posterRequest;
        showPosterPlaceholder();
        if (celebrity.hasPoster()) {
            Image ready = WikidataImages.cached(celebrity, CELEBRITY_POSTER_WIDTH);
            if (ready != null) {
                showSelectionPoster(ready);
            } else {
                WikidataImages.load(celebrity, CELEBRITY_POSTER_WIDTH, image -> {
                    if (token != posterRequest) {
                        return;
                    }
                    if (image == null) {
                        showPosterPlaceholder();
                    } else {
                        showSelectionPoster(image);
                    }
                });
            }
        }
    }

    private void showSelectionPoster(Image image) {
        ImageView view = new ImageView(image);
        view.setFitWidth(posterPreview.getMaxWidth());
        view.setFitHeight(posterPreview.getMaxHeight());
        view.setPreserveRatio(true);
        view.setSmooth(true);
        posterPreview.getChildren().setAll(view);
    }

    /** Fills the title and genre tag from the picked Genius song. */
    private void applyGeniusToForm(GeniusSong song, String genre) {
        if (song.title() != null && !song.title().isBlank()) {
            titleField.setText(song.title());
        }
        String tag = genre == null || genre.isBlank() ? "Music" : genre.trim();
        selectedGenres.clear();
        selectedGenres.add(tag);
        renderGenreTags();
    }

    private void showTrackSelection(GeniusSong track) {
        tmdbSelection.setVisible(true);
        tmdbSelection.setManaged(true);
        tmdbTitleLabel.setText(track.title());

        StringBuilder meta = new StringBuilder();
        appendPart(meta, track.artist());
        appendPart(meta, track.album());
        appendPart(meta, track.releaseDate());
        tmdbMetaLabel.setText(meta.toString());

        String details = shorten(track.description(), 150);
        if (details.isBlank()) {
            details = track.artist().isBlank() ? "Song match" : "Song by " + track.artist();
        }
        tmdbGenresLabel.setText(details);

        posterPreview.getChildren().clear();
        int token = ++posterRequest;
        showPosterPlaceholder();
        if (track.hasArt()) {
            try {
                Image image = new Image(track.artUrl(), 320, 320, true, true, true);
                ImageView view = new ImageView(image);
                view.setFitWidth(posterPreview.getMaxWidth());
                view.setFitHeight(posterPreview.getMaxHeight());
                view.setPreserveRatio(true);
                view.setSmooth(true);
                posterPreview.getChildren().setAll(view);
                image.errorProperty().addListener((observable, before, error) -> {
                    if (error && token == posterRequest) {
                        showPosterPlaceholder();
                    }
                });
            } catch (RuntimeException ignored) {
                showPosterPlaceholder();
            }
        }
    }

    private static void appendPart(StringBuilder out, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!out.isEmpty()) {
            out.append(" · ");
        }
        out.append(value.trim());
    }

    private void applyTmdbToForm(TmdbMovie movie) {
        if (movie.title() != null && !movie.title().isBlank()) {
            titleField.setText(movie.title());
        }
        setCategory("domestic".equals(movie.category()));
        // Every genre TMDB lists for the movie becomes a tag.
        selectedGenres.clear();
        for (String genre : movie.genres()) {
            if (genre != null && !genre.isBlank()) {
                selectedGenres.add(genre.trim());
            }
        }
        renderGenreTags();
    }

    private void showSelection(TmdbMovie movie) {
        tmdbSelection.setVisible(true);
        tmdbSelection.setManaged(true);
        tmdbTitleLabel.setText(movie.title() + (movie.year() > 0 ? " (" + movie.year() + ")" : ""));

        StringBuilder meta = new StringBuilder();
        if (movie.runtimeMinutes() > 0) {
            meta.append(movie.runtimeMinutes()).append(" min");
        }
        if (movie.year() > 0) {
            if (!meta.isEmpty()) {
                meta.append(" · ");
            }
            meta.append(movie.year());
        }
        tmdbMetaLabel.setText(meta.toString());
        tmdbGenresLabel.setText(movie.genres().isEmpty()
                ? (movie.overview().isBlank() ? "" : shorten(movie.overview(), 150))
                : String.join(", ", movie.genres()));

        posterPreview.getChildren().clear();
        int token = ++posterRequest;
        showPosterPlaceholder();
        if (movie.hasPoster()) {
            TmdbImages.load(TmdbClient.posterSize(), movie.posterPath(), image -> {
                if (token != posterRequest) {
                    return; // A newer selection owns the preview now.
                }
                posterPreview.getChildren().clear();
                if (image != null) {
                    ImageView view = new ImageView(image);
                    view.setFitWidth(posterPreview.getMaxWidth());
                    view.setFitHeight(posterPreview.getMaxHeight());
                    view.setPreserveRatio(true);
                    view.setSmooth(true);
                    posterPreview.getChildren().add(view);
                } else {
                    showPosterPlaceholder();
                }
            });
        }
    }

    /** Small film icon shown while no poster is available or loading. */
    private void showPosterPlaceholder() {
        posterPreview.getChildren().clear();
        Label placeholder = new Label("🎞");
        placeholder.getStyleClass().add("poster-placeholder");
        posterPreview.getChildren().add(placeholder);
    }

    @FXML
    private void clearTmdbSelection() {
        selectedMovie = null;
        selectedTrack = null;
        selectedCelebrity = null;
        posterRequest++;
        celebrityPosterRequest++;
        tmdbResults.setVisible(false);
        tmdbResults.setManaged(false);
        tmdbResults.getItems().clear();
        if (editContentId != null && editData != null) {
            if (AssetTypes.CELEBRITY.equals(selectedType())) {
                tmdbSelection.setVisible(false);
                tmdbSelection.setManaged(false);
                renderCelebrityPoster();
            } else {
                // Put the saved poster and metadata back instead of an empty card.
                showStoredPoster(editData);
            }
            return;
        }
        tmdbSelection.setVisible(false);
        tmdbSelection.setManaged(false);
        showPosterPlaceholder();
        if (AssetTypes.CELEBRITY.equals(selectedType())) {
            renderCelebrityPoster();
        }
    }

    private static String shorten(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max).trim() + "…";
    }

    private static String message(Throwable throwable) {
        Throwable current = throwable;
        while (current != null && current.getCause() != null) {
            current = current.getCause();
        }
        if (current == null || current.getMessage() == null || current.getMessage().isBlank()) {
            return "Search failed. Fill the fields manually.";
        }
        return current.getMessage();
    }

    // ------------------------------------------------------------------
    // Category + genre tags
    // ------------------------------------------------------------------

    @FXML
    private void onInternationalSelected() {
        setCategory(false);
    }

    @FXML
    private void onDomesticSelected() {
        setCategory(true);
    }

    /** Keeps exactly one category selected; the selected pill is coloured. */
    private void setCategory(boolean domestic) {
        domesticToggle.setSelected(domestic);
        internationalToggle.setSelected(!domestic);
    }

    private boolean domesticSelected() {
        return domesticToggle.isSelected();
    }

    @FXML
    private void addGenre() {
        String text = genreInput.getText() == null ? "" : genreInput.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        for (String existing : selectedGenres) {
            if (existing.equalsIgnoreCase(text)) {
                genreInput.clear();
                return;
            }
        }
        selectedGenres.add(text);
        genreInput.clear();
        renderGenreTags(true);
    }

    private void renderGenreTags() {
        renderGenreTags(false);
    }

    private void renderGenreTags(boolean revealLast) {
        double previousScroll = genreScroll.getVvalue();
        genreTags.getChildren().clear();
        for (String genre : selectedGenres) {
            Label name = new Label(genre);
            name.getStyleClass().add("genre-pill-name");
            Button remove = new Button("✕");
            remove.getStyleClass().add("genre-pill-remove");
            remove.setFocusTraversable(false);
            remove.setOnAction(event -> {
                selectedGenres.remove(genre);
                renderGenreTags();
            });
            HBox pill = new HBox(6, name, remove);
            pill.setAlignment(Pos.CENTER_LEFT);
            pill.getStyleClass().add("genre-pill");
            genreTags.getChildren().add(pill);
        }
        if (selectedGenres.isEmpty()) {
            Label empty = new Label("No genre yet");
            empty.getStyleClass().add("genre-tags-empty");
            genreTags.getChildren().add(empty);
        }
        Platform.runLater(() -> genreScroll.setVvalue(revealLast ? 1 : previousScroll));
    }

    private static void setDifficultyLabel(Label label, int level) {
        if (label == null) {
            return;
        }
        label.setText(switch (level) {
            case 3 -> "Difficulty 3 · hardest";
            case 1 -> "Difficulty 1 · easiest";
            default -> "Difficulty " + level;
        });
    }

    // ------------------------------------------------------------------
    // Type switch
    // ------------------------------------------------------------------

    @FXML
    private void onMovieSelected() {
        selectType(AssetTypes.MOVIE);
    }

    @FXML
    private void onSongSelected() {
        selectType(AssetTypes.SONG);
    }

    @FXML
    private void onCelebritySelected() {
        selectType(AssetTypes.CELEBRITY);
    }

    @FXML
    private void onEsterEggSelected() {
        selectType(AssetTypes.EASTER_EGG);
    }

    private String selectedType() {
        if (songToggle != null && songToggle.isSelected()) {
            return AssetTypes.SONG;
        }
        if (celebrityToggle != null && celebrityToggle.isSelected()) {
            return AssetTypes.CELEBRITY;
        }
        if (esterEggToggle != null && esterEggToggle.isSelected()) {
            return AssetTypes.EASTER_EGG;
        }
        return AssetTypes.MOVIE;
    }

    private void selectType(String type) {
        String normalized = AssetTypes.normalize(type);
        movieToggle.setSelected(AssetTypes.MOVIE.equals(normalized));
        songToggle.setSelected(AssetTypes.SONG.equals(normalized));
        celebrityToggle.setSelected(AssetTypes.CELEBRITY.equals(normalized));
        esterEggToggle.setSelected(AssetTypes.EASTER_EGG.equals(normalized));
        updateTypeUi();
    }

    private void setTypeTogglesDisabled(boolean disabled) {
        movieToggle.setDisable(disabled);
        songToggle.setDisable(disabled);
        celebrityToggle.setDisable(disabled);
        esterEggToggle.setDisable(disabled);
    }

    private static void show(Node node, boolean visible) {
        if (node == null) {
            return;
        }
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void updateTypeUi() {
        String type = selectedType();
        boolean movie = AssetTypes.MOVIE.equals(type);
        boolean song = AssetTypes.SONG.equals(type);
        boolean celebrity = AssetTypes.CELEBRITY.equals(type);
        boolean esterEgg = AssetTypes.EASTER_EGG.equals(type);
        boolean game = movie || song;
        boolean hasScenes = movie || song || esterEgg;
        boolean showPosterUpload = game || celebrity || esterEgg;

        boolean hasLookup = game || celebrity;
        show(lookupBlock, hasLookup);
        show(celebrityPosterBlock, showPosterUpload);
        show(categoryGenreGrid, game);
        show(scenesBlock, hasScenes);

        if (posterBlockTitleLabel != null && posterBlockHintLabel != null) {
            if (celebrity) {
                posterBlockTitleLabel.setText("Celebrity poster");
                posterBlockHintLabel.setText("Search Wikidata above to fill the name and poster, "
                        + "or choose your own poster. A poster is required.");
            } else if (esterEgg) {
                posterBlockTitleLabel.setText("Easter egg poster");
                posterBlockHintLabel.setText("Upload a poster for the Easter egg (optional). "
                        + "It is shown in asset management and on the loading badge.");
            } else {
                posterBlockTitleLabel.setText("Poster (optional)");
                posterBlockHintLabel.setText("Upload your own poster for a manual entry. "
                        + "An admin-uploaded poster always takes priority over TMDB artwork.");
            }
        }

        show(scene1CardWrap, hasScenes);
        show(scene2CardWrap, movie);
        show(scene3CardWrap, movie);
        show(scene1DifficultyLabel, false);
        show(scene2DifficultyLabel, false);
        show(scene3DifficultyLabel, false);

        boolean scene1HasHint = movie || song;
        show(scene1HintButton, scene1HasHint);
        show(scene2HintButton, movie);
        show(scene3HintButton, movie);
        setHintAvailable(0, scene1HasHint);
        setHintAvailable(1, movie);
        setHintAvailable(2, movie);
        for (int i = 0; i < 3; i++) {
            TextField hintField = hintFields()[i];
            if (hintField != null) {
                hintField.setPromptText(movie
                        ? "Hint for scene " + (i + 1) + " (optional)"
                        : "Hint for this song (optional)");
            }
        }

        if (movie) {
            setDifficultyLabel(scene1DifficultyLabel, 3);
            setDifficultyLabel(scene2DifficultyLabel, 2);
            setDifficultyLabel(scene3DifficultyLabel, 1);
            scenesTitleLabel.setText("Scenes");
            scenesHintLabel.setText("Choose three clips — difficulty follows file order (3 → 1).");
            dialogSubtitleLabel.setText("Add a movie with three scenes");
            titleField.setPromptText("e.g. The Lord of the Rings");
        } else if (song) {
            setDifficultyLabel(scene1DifficultyLabel, 1);
            scenesTitleLabel.setText("Audio file");
            scenesHintLabel.setText("Choose one song — duration is read from the file.");
            dialogSubtitleLabel.setText("Add a song with one audio file");
            titleField.setPromptText("e.g. Blinding Lights");
        } else if (esterEgg) {
            setDifficultyLabel(scene1DifficultyLabel, 1);
            scenesTitleLabel.setText("Video file");
            scenesHintLabel.setText("Choose one video clip — duration is read from the file.");
            dialogSubtitleLabel.setText("Add an Easter Egg with one video file");
            titleField.setPromptText("e.g. Hidden blooper");
        } else {
            dialogSubtitleLabel.setText("Add a celebrity with a name and poster");
            titleField.setPromptText("e.g. Tom Hanks");
        }

        if (activeCheck != null) {
            activeCheck.setText(esterEgg
                    ? "Active — only one Easter Egg can be active; any previous one is disabled"
                    : "Active — available in the guessing game");
        }

        if (pendingFiles[0] == null) {
            scene1MetaLabel.setText(defaultMetaText(0));
        }
        if (pendingFiles[1] == null) {
            scene2MetaLabel.setText(defaultMetaText(1));
        }
        if (pendingFiles[2] == null) {
            scene3MetaLabel.setText(defaultMetaText(2));
        }

        // Switch the lookup card to the chosen type and drop stale results.
        searchRequest++;
        if (tmdbSearchButton != null) {
            tmdbSearchButton.setDisable(false);
        }
        stopTmdbLoading();
        if (tmdbResults != null) {
            tmdbResults.getItems().clear();
            show(tmdbResults, false);
        }
        if (tmdbSelection != null) {
            show(tmdbSelection, false);
        }
        selectedMovie = null;
        selectedTrack = null;
        selectedCelebrity = null;
        if (hasLookup) {
            updateSearchUi(type);
        }
        if (showPosterUpload) {
            renderCelebrityPoster();
        }
        updateManualQuestionUi();
    }

    // ------------------------------------------------------------------
    // Manual question distractors
    // ------------------------------------------------------------------

    @FXML
    private void onManualQuestionToggle() {
        updateManualQuestionUi();
    }

    private static boolean supportsManualQuestions(String type) {
        String normalized = AssetTypes.normalize(type);
        return AssetTypes.MOVIE.equals(normalized)
                || AssetTypes.SONG.equals(normalized)
                || AssetTypes.CELEBRITY.equals(normalized);
    }

    private TextField[] manualDistractorFields() {
        return new TextField[] {
                manualDistractor1Field, manualDistractor2Field, manualDistractor3Field,
                manualDistractor4Field, manualDistractor5Field
        };
    }

    private void updateManualQuestionUi() {
        if (manualQuestionBlock == null) {
            return;
        }
        boolean supported = supportsManualQuestions(selectedType());
        show(manualQuestionBlock, supported);
        boolean on = supported && manualQuestionToggle != null
                && manualQuestionToggle.isSelected();
        if (manualQuestionToggle != null) {
            manualQuestionToggle.setText(on
                    ? "Manual distractors: On" : "Manual distractors: Off");
        }
        show(manualDistractorFields, on);
        if (manualQuestionModeLabel != null) {
            manualQuestionModeLabel.setText(on
                    ? "Manual mode on - the question uses the title plus your five wrong answers."
                    : "Manual mode off - questions use provider and tag data when a provider is searched.");
        }
        if (manualDistractorHintLabel != null) {
            manualDistractorHintLabel.setText(
                    "The asset title is the correct answer. Enter five different wrong answers.");
        }
    }

    private void loadManualDistractors(List<String> distractors) {
        List<String> values = distractors == null ? List.of() : distractors;
        if (manualQuestionToggle != null) {
            manualQuestionToggle.setSelected(!values.isEmpty());
        }
        TextField[] fields = manualDistractorFields();
        for (int i = 0; i < fields.length; i++) {
            if (fields[i] != null) {
                fields[i].setText(i < values.size() ? values.get(i) : "");
            }
        }
        updateManualQuestionUi();
    }

    private void setManualQuestionDisabled(boolean disabled) {
        if (manualQuestionToggle != null) {
            manualQuestionToggle.setDisable(disabled);
        }
        for (TextField field : manualDistractorFields()) {
            if (field != null) {
                field.setDisable(disabled);
            }
        }
    }

    // ------------------------------------------------------------------
    // Celebrity poster
    // ------------------------------------------------------------------

    @FXML
    private void onChooseCelebrityPoster() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose poster");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Image files", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp", "*.webp"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));
        File file = chooser.showOpenDialog(stage == null ? owner : stage);
        if (file == null) {
            return;
        }
        if (!file.isFile()) {
            showError("That file could not be read.");
            return;
        }
        Image preview;
        try {
            preview = new Image(file.toURI().toString());
        } catch (RuntimeException e) {
            preview = null;
        }
        if (preview == null || preview.isError()) {
            showError("Choose a valid image file for the poster.");
            return;
        }
        errorLabel.setText("");
        pendingCelebrityPoster = file;
        renderCelebrityPoster();
    }

    @FXML
    private void onClearCelebrityPoster() {
        pendingCelebrityPoster = null;
        renderCelebrityPoster();
    }

    private void renderCelebrityPoster() {
        if (celebrityPosterPreview == null) {
            return;
        }
        if (clearCelebrityPosterButton != null) {
            clearCelebrityPosterButton.setDisable(pendingCelebrityPoster == null);
        }
        int token = ++celebrityPosterRequest;
        if (pendingCelebrityPoster != null) {
            Image image = null;
            try {
                image = new Image(pendingCelebrityPoster.toURI().toString(), 320, 0, true, true);
            } catch (RuntimeException ignored) {
                image = null;
            }
            if (image != null && !image.isError()) {
                displayCelebrityPoster(image);
                return;
            }
        }
        if (selectedCelebrity != null) {
            if (selectedCelebrity.hasPoster()) {
                Image ready = WikidataImages.cached(selectedCelebrity, CELEBRITY_POSTER_WIDTH);
                if (ready != null) {
                    displayCelebrityPoster(ready);
                } else {
                    showCelebrityPosterPlaceholder();
                    WikidataCelebrity requested = selectedCelebrity;
                    WikidataImages.load(requested, CELEBRITY_POSTER_WIDTH, image -> {
                        if (token != celebrityPosterRequest || requested != selectedCelebrity) {
                            return;
                        }
                        if (image == null) {
                            showCelebrityPosterPlaceholder();
                        } else {
                            displayCelebrityPoster(image);
                        }
                    });
                }
                return;
            }
            showCelebrityPosterPlaceholder();
            return;
        }
        if (existingCelebrityPoster != null && !existingCelebrityPoster.isBlank()) {
            Image image = PosterStore.load(existingCelebrityPoster, 320);
            if (image != null && !image.isError()) {
                displayCelebrityPoster(image);
                return;
            }
        }
        showCelebrityPosterPlaceholder();
    }

    private void displayCelebrityPoster(Image image) {
        celebrityPosterPreview.getChildren().setAll(celebrityPosterNode(image));
    }

    private ImageView celebrityPosterNode(Image image) {
        ImageView view = new ImageView(image);
        view.setFitWidth(celebrityPosterPreview.getMaxWidth());
        view.setFitHeight(celebrityPosterPreview.getMaxHeight());
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    private void showCelebrityPosterPlaceholder() {
        if (celebrityPosterPreview == null) {
            return;
        }
        celebrityPosterPreview.getChildren().clear();
        Label placeholder = new Label("🖼");
        placeholder.getStyleClass().add("poster-placeholder");
        celebrityPosterPreview.getChildren().add(placeholder);
    }

    // ------------------------------------------------------------------
    // Per-scene hint inputs
    // ------------------------------------------------------------------

    private TextField[] hintFields() {
        return new TextField[] {scene1HintField, scene2HintField, scene3HintField};
    }

    private VBox[] hintPanes() {
        return new VBox[] {scene1HintPane, scene2HintPane, scene3HintPane};
    }

    private Button[] hintButtons() {
        return new Button[] {scene1HintButton, scene2HintButton, scene3HintButton};
    }

    private void configureHintPanes() {
        for (int i = 0; i < 3; i++) {
            VBox pane = hintPanes()[i];
            if (pane == null) {
                continue;
            }
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(pane.widthProperty());
            clip.heightProperty().bind(pane.heightProperty());
            pane.setClip(clip);
            collapseHintPane(pane);
            pane.setVisible(false);
            pane.setManaged(false);
        }
    }

    private void collapseHintPane(VBox pane) {
        pane.setMinHeight(0);
        pane.setPrefHeight(0);
        pane.setMaxHeight(0);
        pane.setOpacity(0);
        pane.setTranslateY(-6);
    }

    private void setHintAvailable(int index, boolean available) {
        Button button = hintButtons()[index];
        VBox pane = hintPanes()[index];
        if (button != null) {
            button.setVisible(available);
            button.setManaged(available);
        }
        if (!available && pane != null) {
            if (hintAnimations[index] != null) {
                hintAnimations[index].stop();
                hintAnimations[index] = null;
            }
            hintOpen[index] = false;
            pane.setVisible(false);
            pane.setManaged(false);
            collapseHintPane(pane);
            updateHintButtonState(index, false);
        }
    }

    @FXML
    private void onToggleHint1() {
        toggleHint(0);
    }

    @FXML
    private void onToggleHint2() {
        toggleHint(1);
    }

    @FXML
    private void onToggleHint3() {
        toggleHint(2);
    }

    private void toggleHint(int index) {
        VBox pane = hintPanes()[index];
        if (pane == null) {
            return;
        }
        boolean open = !hintOpen[index];
        hintOpen[index] = open;
        animateHint(index, open);
    }

    private void animateHint(int index, boolean open) {
        VBox pane = hintPanes()[index];
        TextField field = hintFields()[index];
        if (pane == null || field == null) {
            return;
        }
        if (hintAnimations[index] != null) {
            hintAnimations[index].stop();
        }
        double targetHeight = open ? measuredHintHeight(index) : 0;
        double startHeight = pane.isVisible()
                ? (pane.getHeight() > 0 ? pane.getHeight() : targetHeight)
                : 0;
        if (!open && !pane.isVisible()) {
            return;
        }
        double startOpacity = pane.isVisible() ? pane.getOpacity() : 0;
        double startTranslate = pane.isVisible() ? pane.getTranslateY() : -6;

        pane.setMinHeight(0);
        pane.setPrefHeight(startHeight);
        pane.setMaxHeight(startHeight);
        pane.setOpacity(startOpacity);
        pane.setTranslateY(startTranslate);
        pane.setVisible(true);
        pane.setManaged(true);
        updateHintButtonState(index, open);

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(pane.prefHeightProperty(), startHeight, Interpolator.EASE_BOTH),
                        new KeyValue(pane.maxHeightProperty(), startHeight, Interpolator.EASE_BOTH),
                        new KeyValue(pane.opacityProperty(), startOpacity, Interpolator.EASE_BOTH),
                        new KeyValue(pane.translateYProperty(), startTranslate, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(180),
                        new KeyValue(pane.prefHeightProperty(), targetHeight, Interpolator.EASE_BOTH),
                        new KeyValue(pane.maxHeightProperty(), targetHeight, Interpolator.EASE_BOTH),
                        new KeyValue(pane.opacityProperty(), open ? 1 : 0, Interpolator.EASE_BOTH),
                        new KeyValue(pane.translateYProperty(), open ? 0 : -6, Interpolator.EASE_BOTH)));
        timeline.setOnFinished(event -> {
            hintAnimations[index] = null;
            if (open) {
                pane.setPrefHeight(targetHeight);
                pane.setMaxHeight(targetHeight);
                field.requestFocus();
            } else {
                pane.setVisible(false);
                pane.setManaged(false);
                collapseHintPane(pane);
            }
        });
        hintAnimations[index] = timeline;
        timeline.play();
    }

    private double measuredHintHeight(int index) {
        VBox pane = hintPanes()[index];
        TextField field = hintFields()[index];
        if (pane == null || field == null) {
            return 0;
        }
        double width = pane.getWidth() > 0 ? pane.getWidth() : 360;
        // 10px top padding from the .scene-hint-pane style.
        return Math.max(1, field.prefHeight(width) + 10);
    }

    private void showHintPaneImmediately(int index) {
        VBox pane = hintPanes()[index];
        if (pane == null) {
            return;
        }
        if (hintAnimations[index] != null) {
            hintAnimations[index].stop();
            hintAnimations[index] = null;
        }
        hintOpen[index] = true;
        pane.setMinHeight(0);
        pane.setPrefHeight(Region.USE_COMPUTED_SIZE);
        pane.setMaxHeight(Region.USE_COMPUTED_SIZE);
        pane.setOpacity(1);
        pane.setTranslateY(0);
        pane.setVisible(true);
        pane.setManaged(true);
        updateHintButtonState(index, true);
    }

    private void updateHintButtonState(int index, boolean open) {
        Button button = hintButtons()[index];
        if (button == null) {
            return;
        }
        button.getStyleClass().remove("hint-toggle-button-open");
        if (open) {
            button.getStyleClass().add("hint-toggle-button-open");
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

    @FXML
    private void onClear1() {
        clearFile(0);
    }

    @FXML
    private void onClear2() {
        clearFile(1);
    }

    @FXML
    private void onClear3() {
        clearFile(2);
    }

    /** Removes an uploaded file from the form without touching the library. */
    private void clearFile(int index) {
        boolean hadPendingFile = pendingFiles[index] != null;
        boolean savedFileKept = hasExistingFile(index) && !editExistingCleared[index];

        pendingFiles[index] = null;
        durations[index] = null;
        readTokens[index]++;
        errorLabel.setText("");

        if (hadPendingFile && savedFileKept) {
            // The picked replacement is dropped; the saved clip is kept.
            nameLabel(index).setText(fileName(editData.scenes().get(index).filePath()));
            metaLabel(index).setText("Already in the library");
        } else if (savedFileKept) {
            // The saved clip itself is removed, so a replacement is required.
            editExistingCleared[index] = true;
            nameLabel(index).setText("No file selected");
            metaLabel(index).setText("Choose a replacement file");
        } else if (restoreContentId != null) {
            nameLabel(index).setText("Media file removed");
            metaLabel(index).setText("Choose a replacement file");
        } else if (editContentId != null) {
            nameLabel(index).setText("No file selected");
            metaLabel(index).setText("Choose a replacement file");
        } else {
            nameLabel(index).setText("No file selected");
            metaLabel(index).setText(defaultMetaText(index));
        }
        updateClearButton(index);
    }

    private boolean hasExistingFile(int index) {
        return editContentId != null && editData != null
                && index < editData.scenes().size()
                && editData.scenes().get(index).filePath() != null
                && !editData.scenes().get(index).filePath().isBlank();
    }

    private String defaultMetaText(int index) {
        if (index == 0) {
            if (AssetTypes.SONG.equals(selectedType())) {
                return "Browse for an audio file";
            }
            return "Browse for a video file";
        }
        return "Browse for a video file";
    }

    private void updateClearButton(int index) {
        Button button = clearButton(index);
        if (button == null) {
            return;
        }
        boolean hasNewFile = pendingFiles[index] != null;
        boolean hasSavedFile = editContentId != null
                && hasExistingFile(index)
                && !editExistingCleared[index];
        boolean show = hasNewFile || hasSavedFile;
        button.setVisible(show);
        button.setManaged(show);
    }

    private Button clearButton(int index) {
        return switch (index) {
            case 0 -> scene1ClearButton;
            case 1 -> scene2ClearButton;
            default -> scene3ClearButton;
        };
    }

    private void chooseFile(int index) {
        String type = selectedType();
        boolean movie = AssetTypes.MOVIE.equals(type);
        boolean song = AssetTypes.SONG.equals(type);
        FileChooser chooser = new FileChooser();
        chooser.setTitle(movie ? "Choose scene " + (index + 1)
                : song ? "Choose audio file" : "Choose video file");
        if (!song) {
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
        errorLabel.setText("");
        nameLabel(index).setText(file.getName());
        metaLabel(index).setText("Reading metadata…");
        updateClearButton(index);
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
        if (info == null || selectedMovie != null || selectedTrack != null
                || selectedCelebrity != null) {
            // A TMDB/Genius/Wikidata pick already supplied the real title.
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
        if (selectedGenres.isEmpty() && AssetTypes.isGameType(selectedType())
                && info.genre() != null && !info.genre().isBlank()) {
            selectedGenres.add(info.genre().trim());
            renderGenreTags();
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

        String type = selectedType();
        boolean movie = AssetTypes.MOVIE.equals(type);
        boolean song = AssetTypes.SONG.equals(type);
        boolean celebrity = AssetTypes.CELEBRITY.equals(type);
        boolean editing = editContentId != null;
        int required = AssetTypes.sceneCount(type);
        boolean manualQuestions = supportsManualQuestions(type)
                && manualQuestionToggle != null && manualQuestionToggle.isSelected();
        List<String> manualDistractors = List.of();
        if (manualQuestions) {
            List<String> values = new ArrayList<>();
            for (TextField field : manualDistractorFields()) {
                values.add(field == null || field.getText() == null
                        ? "" : field.getText().trim());
            }
            String manualError = MainApp.service.QuestionService
                    .validateManualDistractors(title, values);
            if (manualError != null) {
                showError(manualError);
                TextField firstInvalid = null;
                for (int i = 0; i < values.size(); i++) {
                    if (values.get(i).isEmpty()) {
                        firstInvalid = manualDistractorFields()[i];
                        break;
                    }
                }
                if (firstInvalid == null) {
                    firstInvalid = manualDistractor1Field;
                }
                if (firstInvalid != null) {
                    firstInvalid.requestFocus();
                }
                return;
            }
            manualDistractors = List.copyOf(values);
        }

        if (celebrity) {
            boolean hasPoster = pendingCelebrityPoster != null
                    || (selectedCelebrity != null && selectedCelebrity.hasPoster())
                    || (editing && existingCelebrityPoster != null
                    && !existingCelebrityPoster.isBlank());
            if (restoreContentId == null && !hasPoster) {
                showError("Search Wikidata or choose a poster for the celebrity.");
                return;
            }
        }

        if (editing) {
            for (int i = 0; i < required; i++) {
                boolean empty = pendingFiles[i] == null
                        && (!hasExistingFile(i) || editExistingCleared[i]);
                if (empty) {
                    showError(editingMediaError(type));
                    return;
                }
            }
        } else {
            for (int i = 0; i < required; i++) {
                if (pendingFiles[i] == null) {
                    showError(addingMediaError(type));
                    return;
                }
            }
        }

        if (AssetTypes.isGameType(type) && selectedGenres.isEmpty()) {
            showError("Add at least one genre.");
            genreInput.requestFocus();
            return;
        }

        List<String> hints = new ArrayList<>();
        if (AssetTypes.isGameType(type)) {
            int hintCount = movie ? 3 : 1;
            TextField[] hintFields = hintFields();
            for (int i = 0; i < hintCount; i++) {
                addHint(hints, hintFields[i]);
            }
        }

        // Difficulty follows file order: scene 1 is 3 (hardest), then 2, then 1.
        // Editing keeps the levels already stored in the library.
        int[] difficulty = new int[required];
        for (int i = 0; i < required; i++) {
            if (editing && i < editDifficulties.size()) {
                difficulty[i] = editDifficulties.get(i);
            } else {
                difficulty[i] = Math.max(1, required - i);
            }
        }

        String category;
        if (AssetTypes.isGameType(type)) {
            category = domesticSelected() ? "Domestic" : "International";
        } else if (editData != null && editData.category() != null
                && !editData.category().isBlank()) {
            category = editData.category();
        } else {
            category = "International";
        }

        File[] files = pendingFiles.clone();
        Double[] capturedDurations = durations.clone();
        boolean active = activeCheck.isSelected();
        List<String> finalGenres = AssetTypes.isGameType(type)
                ? List.copyOf(selectedGenres) : List.of();
        final List<String> finalManualDistractors = manualDistractors;
        TmdbMovie movieChoice = movie ? selectedMovie : null;
        GeniusSong trackChoice = song ? selectedTrack : null;
        WikidataCelebrity celebrityChoice = celebrity ? selectedCelebrity : null;
        File celebrityPosterChoice = pendingCelebrityPoster;

        saving = true;
        saveButton.setDisable(true);
        saveButton.setText("Saving…");
        cancelButton.setDisable(true);
        closeButton.setDisable(true);
        showSavingOverlay();

        Task<Integer> saveTask = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                // Any metadata read still in flight finishes here instead of
                // blocking the UI thread before the loader can paint.
                for (int i = 0; i < required; i++) {
                    if (capturedDurations[i] == null && files[i] != null) {
                        MediaMetadataUtil.MediaInfo info = MediaMetadataUtil.read(files[i]);
                        if (info.durationSeconds() > 0) {
                            capturedDurations[i] = info.durationSeconds();
                        }
                    }
                }
                Integer editingId = editContentId;
                if (editingId != null) {
                    String newPoster = null;
                    int newTmdbId = 0;
                    int newYear = 0;
                    String newOverview = null;
                    if (celebrityPosterChoice != null && acceptsPosterUpload(type)) {
                        // An admin-uploaded poster outranks any API artwork.
                        newPoster = PosterStore.saveUpload(celebrityPosterChoice, title, type);
                    } else if (celebrityChoice != null && celebrityChoice.hasPoster()) {
                        try {
                            newPoster = saveCelebrityPoster(celebrityChoice, title);
                        } catch (IOException | RuntimeException ignored) {
                            newPoster = null; // Keep the stored poster.
                        }
                    } else if (movieChoice != null && movieChoice.hasPoster()) {
                        if (PosterStore.isAdminUploaded(existingCelebrityPoster)) {
                            newPoster = existingCelebrityPoster;
                        } else {
                            try {
                                newPoster = PosterStore.download(movieChoice);
                            } catch (IOException | RuntimeException ignored) {
                                newPoster = null; // Keep the stored poster.
                            }
                        }
                    } else if (trackChoice != null && trackChoice.hasArt()) {
                        if (PosterStore.isAdminUploaded(existingCelebrityPoster)) {
                            newPoster = existingCelebrityPoster;
                        } else {
                            try {
                                newPoster = PosterStore.downloadArt(trackChoice.artUrl(),
                                        trackChoice.title(), trackChoice.id());
                            } catch (IOException | RuntimeException ignored) {
                                newPoster = null; // Keep the stored poster.
                            }
                        }
                    }
                    if (newPoster != null) {
                        if (movieChoice != null) {
                            // TMDB metadata is stored with the poster, so both
                            // change together (or not at all).
                            newTmdbId = movieChoice.id();
                            newYear = movieChoice.year();
                            newOverview = movieChoice.overview();
                        } else if (editData != null) {
                            // Keep existing metadata when only the poster changed.
                            newTmdbId = editData.tmdbId();
                            newYear = editData.releaseYear();
                            newOverview = editData.overview();
                        }
                    }
                    List<Integer> levels = new ArrayList<>();
                    for (int i = 0; i < required; i++) {
                        levels.add(difficulty[i]);
                    }
                    ReplacementResult replacement = null;
                    try {
                        List<AssetAdminDao.SceneReplacement> replacements = new ArrayList<>();
                        boolean replacing = false;
                        for (int i = 0; i < required; i++) {
                            if (files[i] != null) {
                                replacing = true;
                                break;
                            }
                        }
                        if (replacing) {
                            replacement = replaceSceneFilesInLibrary(
                                    title, files, required, type, editData);
                            for (int i = 0; i < required; i++) {
                                if (files[i] == null) {
                                    continue;
                                }
                                if (editData == null || i >= editData.scenes().size()) {
                                    throw new SQLException(
                                            "The saved scene layout changed. Reopen the edit form.");
                                }
                                replacements.add(new AssetAdminDao.SceneReplacement(
                                        editData.scenes().get(i).sceneId(),
                                        replacement.resourcePaths().get(i),
                                        capturedDurations[i]));
                            }
                        }
                        Object selection = movieChoice != null ? movieChoice
                                : trackChoice != null ? trackChoice : celebrityChoice;
                        String normalizedCategory = category.toLowerCase(Locale.ROOT);
                        AssetAdminDao.EditChanges changes = AssetAdminDao.detectChanges(
                                editData, title, normalizedCategory, finalGenres, active,
                                hints, levels, newPoster, newTmdbId, newYear, newOverview,
                                finalManualDistractors, replacements, selection != null);
                        if (!changes.contentChanged() && !changes.activeChanged()) {
                            // Saving an untouched form performs no write, cache,
                            // tag or provider work.
                            return editingId;
                        }
                        AssetAdminDao.update(editingId, AdminSession.id(), title,
                                normalizedCategory, finalGenres, active, hints, levels,
                                newPoster, newTmdbId, newYear, newOverview,
                                finalManualDistractors, replacements);
                        if (replacement != null) {
                            replacement.commit();
                        }
                        if (changes.contentChanged()) {
                            MainApp.service.ContentImportService.afterAssetEdited(
                                    editingId, type, selection);
                        } else if (changes.activeChanged() && active) {
                            MainApp.service.ContentImportService
                                    .ensureQuestionCacheForContent(editingId);
                        }
                        return editingId;
                    } catch (Exception ex) {
                        if (replacement != null) {
                            replacement.rollback();
                        }
                        throw ex;
                    }
                }

                CopyResult copy = copyIntoLibrary(title, files, required, type);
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
                        MainApp.service.ContentImportService.afterAssetSaved(
                                restoreContentId, type, null);
                        return restoreContentId;
                    }
                    List<AssetDao.SceneInput> scenes = new ArrayList<>();
                    for (int i = 0; i < required; i++) {
                        scenes.add(new AssetDao.SceneInput(
                                copy.resourcePaths().get(i),
                                difficulty[i],
                                capturedDurations[i]));
                    }
                    String posterFile = null;
                    if (celebrityPosterChoice != null && acceptsPosterUpload(type)) {
                        // An admin-uploaded poster outranks any API artwork.
                        posterFile = PosterStore.saveUpload(celebrityPosterChoice, title, type);
                    }
                    if (posterFile == null && celebrityChoice != null && celebrityChoice.hasPoster()) {
                        try {
                            posterFile = saveCelebrityPoster(celebrityChoice, title);
                        } catch (IOException | RuntimeException ignored) {
                            // The asset is still usable without artwork.
                            posterFile = null;
                        }
                    }
                    if (posterFile == null && movieChoice != null && movieChoice.hasPoster()) {
                        try {
                            posterFile = PosterStore.download(movieChoice);
                        } catch (IOException | RuntimeException ignored) {
                            // The asset is still usable without artwork.
                            posterFile = null;
                        }
                    }
                    if (posterFile == null && trackChoice != null && trackChoice.hasArt()) {
                        try {
                            posterFile = PosterStore.downloadArt(trackChoice.artUrl(),
                                    trackChoice.title(), trackChoice.id());
                        } catch (IOException | RuntimeException ignored) {
                            // The asset is still usable without artwork.
                            posterFile = null;
                        }
                    }
                    AssetDao.NewAsset asset = new AssetDao.NewAsset(
                            type,
                            title,
                            category.toLowerCase(Locale.ROOT),
                            active,
                            finalGenres,
                            hints,
                            scenes,
                            posterFile,
                            movieChoice == null ? 0 : movieChoice.id(),
                            movieChoice == null ? 0 : movieChoice.year(),
                            movieChoice == null ? null : movieChoice.overview(),
                            finalManualDistractors);
                    int insertedId = AssetDao.insertAsset(asset);
                    Object selection = movieChoice != null ? movieChoice
                            : trackChoice != null ? trackChoice : celebrityChoice;
                    MainApp.service.ContentImportService.afterAssetSaved(
                            insertedId, type, selection);
                    return insertedId;
                } catch (Exception ex) {
                    deleteRecursively(copy.directory());
                    deleteRecursively(copy.buildDirectory());
                    throw ex;
                }
            }
        };
        saveTask.setOnSucceeded(event -> {
            hideSavingOverlay();
            closeDialog();
            if (onSaved != null) {
                onSaved.run();
            }
        });
        saveTask.setOnFailed(event -> {
            hideSavingOverlay();
            saving = false;
            saveButton.setDisable(false);
            saveButton.setText(saveButtonLabel);
            cancelButton.setDisable(false);
            closeButton.setDisable(false);
            showError("Could not save: " + rootMessage(saveTask.getException()));
        });

        Thread thread = new Thread(saveTask, "asset-save");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Saves a picked celebrity poster using the thumbnail bytes already loaded
     * for the preview when available, so saving does not download it again.
     */
    private static String saveCelebrityPoster(WikidataCelebrity celebrity, String title)
            throws IOException {
        if (celebrity == null || !celebrity.hasPoster()) {
            return null;
        }
        String imageUrl = celebrity.posterUrl(CELEBRITY_POSTER_WIDTH);
        byte[] previewBytes = WikidataImages.cachedBytes(celebrity, CELEBRITY_POSTER_WIDTH);
        if (previewBytes != null) {
            return PosterStore.saveCelebrityBytes(
                    previewBytes, imageUrl, title, celebrity.id());
        }
        return PosterStore.downloadCelebrity(imageUrl, title, celebrity.id());
    }

    private static boolean acceptsPosterUpload(String type) {
        String normalized = AssetTypes.normalize(type);
        return AssetTypes.MOVIE.equals(normalized)
                || AssetTypes.SONG.equals(normalized)
                || AssetTypes.CELEBRITY.equals(normalized)
                || AssetTypes.EASTER_EGG.equals(normalized);
    }

    private static String addingMediaError(String type) {
        return switch (AssetTypes.normalize(type)) {
            case AssetTypes.MOVIE -> "Choose all three scene files.";
            case AssetTypes.SONG -> "Choose the audio file.";
            case AssetTypes.EASTER_EGG -> "Choose the video file.";
            default -> "Choose a file.";
        };
    }

    private static String editingMediaError(String type) {
        return switch (AssetTypes.normalize(type)) {
            case AssetTypes.MOVIE -> "Choose a replacement file for every cleared scene.";
            case AssetTypes.SONG -> "Choose the audio file.";
            case AssetTypes.EASTER_EGG -> "Choose the video file.";
            default -> "Choose a file.";
        };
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
        hideSavingOverlay();
        if (inAppModal) {
            inAppModal = false;
            AdminModalHost.hide();
        } else if (stage != null) {
            stage.close();
        }
    }

    // ------------------------------------------------------------------
    // Saving loader overlay (spinning flower + "Saving…")
    // ------------------------------------------------------------------

    private void initSaveLoader() {
        if (saveLoaderGraphic == null) {
            return;
        }
        Node graphic;
        ImageView logo = new ImageView(Branding.logo());
        if (logo.getImage() != null) {
            logo.setFitWidth(58);
            logo.setFitHeight(58);
            logo.setPreserveRatio(true);
            logo.setSmooth(true);
            logo.getStyleClass().add("save-loader-logo");
            saveSpin = new RotateTransition(Duration.millis(1100), logo);
            saveSpin.setByAngle(360);
            saveSpin.setCycleCount(RotateTransition.INDEFINITE);
            saveSpin.setInterpolator(Interpolator.LINEAR);
            graphic = logo;
        } else {
            ProgressIndicator spinner = new ProgressIndicator();
            spinner.setPrefSize(36, 36);
            spinner.setMaxSize(36, 36);
            spinner.getStyleClass().add("page-loader-spinner");
            graphic = spinner;
        }
        saveLoaderGraphic.getChildren().setAll(graphic);
    }

    private void showSavingOverlay() {
        if (saveOverlay == null) {
            return;
        }
        saveOverlay.setVisible(true);
        saveOverlay.toFront();
        if (saveSpin != null) {
            saveSpin.playFromStart();
        }
    }

    private void hideSavingOverlay() {
        if (saveSpin != null) {
            saveSpin.stop();
        }
        if (saveOverlay != null) {
            saveOverlay.setVisible(false);
        }
    }

    // ------------------------------------------------------------------
    // File copying
    // ------------------------------------------------------------------

    private static CopyResult copyIntoLibrary(String title, File[] files, int count,
                                              String contentType) throws IOException {
        if (count <= 0) {
            return new CopyResult(null, null, List.of());
        }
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
                String fileName = mediaBaseName(contentType, i) + extension;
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

    /**
     * Overwrites the chosen scene files inside the library folder that already
     * holds the asset, so replacing a clip does not leave the old file behind
     * in a second folder. Every file that is overwritten is backed up and put
     * back when saving the database rows fails.
     */
    private static ReplacementResult replaceSceneFilesInLibrary(
            String title, File[] files, int count, String contentType,
            AssetAdminDao.EditData editData) throws IOException {
        return replaceSceneFilesInLibrary(title, files, count, contentType, editData,
                MEDIA_LIBRARY, MEDIA_LIBRARY_BUILD, Path.of("target/classes"));
    }

    /** Testable core: the library roots are explicit instead of project paths. */
    static ReplacementResult replaceSceneFilesInLibrary(
            String title, File[] files, int count, boolean movie,
            AssetAdminDao.EditData editData,
            Path library, Path buildLibrary, Path buildRoot) throws IOException {
        return replaceSceneFilesInLibrary(title, files, count,
                movie ? AssetTypes.MOVIE : AssetTypes.SONG,
                editData, library, buildLibrary, buildRoot);
    }

    static ReplacementResult replaceSceneFilesInLibrary(
            String title, File[] files, int count, String contentType,
            AssetAdminDao.EditData editData,
            Path library, Path buildLibrary, Path buildRoot) throws IOException {
        List<String> resourcePaths = new ArrayList<>(Collections.nCopies(count, (String) null));
        ReplacementResult result = new ReplacementResult(resourcePaths);
        boolean mirror = Files.isDirectory(buildRoot);
        try {
            for (int i = 0; i < count; i++) {
                if (files[i] == null) {
                    continue;
                }
                String savedPath = editData != null && i < editData.scenes().size()
                        ? editData.scenes().get(i).filePath() : null;
                Path folder = libraryFolder(title, savedPath, library);
                Files.createDirectories(folder);

                String savedName = savedPath == null ? null : fileName(savedPath);
                Path target = uniqueTarget(folder,
                        targetName(savedName, files[i], i, contentType), savedName);
                result.install(files[i], target);
                if (savedName != null && !target.getFileName().toString().equals(savedName)) {
                    // A new extension gives a new name; the old clip is retired
                    // instead of being left next to it.
                    result.retire(folder.resolve(savedName));
                }
                if (mirror) {
                    // The running app reads clips from target/classes, so the
                    // build copy is overwritten too.
                    Path buildFolder = buildLibrary.resolve(folder.getFileName().toString());
                    result.install(files[i], buildFolder.resolve(target.getFileName().toString()));
                    if (savedName != null
                            && !target.getFileName().toString().equals(savedName)) {
                        result.retire(buildFolder.resolve(savedName));
                    }
                }
                resourcePaths.set(i, MEDIA_RESOURCE_PREFIX
                        + folder.getFileName() + "/" + target.getFileName());
            }
            return result;
        } catch (IOException | RuntimeException ex) {
            result.rollback();
            throw ex;
        }
    }

    /**
     * The folder that already holds the asset's clips. Falls back to the
     * asset's own folder when the saved path is not in the library.
     */
    private static Path libraryFolder(String title, String savedPath, Path library) {
        if (savedPath != null && savedPath.startsWith(MEDIA_RESOURCE_PREFIX)) {
            String rest = savedPath.substring(MEDIA_RESOURCE_PREFIX.length());
            int slash = rest.indexOf('/');
            if (slash > 0) {
                Path saved = library.resolve(rest.substring(0, slash));
                if (Files.isDirectory(saved)) {
                    return saved;
                }
            }
        }
        return library.resolve(sanitizeFolderName(title));
    }

    /** Keeps the saved file name so the clip is overwritten in place. */
    private static String targetName(String savedName, File file, int index, String contentType) {
        String newExtension = extensionOf(file.getName());
        String savedExtension = savedName == null ? "" : extensionOf(savedName);
        if (savedName != null
                && (newExtension.isEmpty() || newExtension.equalsIgnoreCase(savedExtension))) {
            return savedName;
        }
        return mediaBaseName(contentType, index) + newExtension;
    }

    /** File name inside the asset folder: scene1/2/3, audio or video. */
    private static String mediaBaseName(String contentType, int index) {
        return switch (AssetTypes.normalize(contentType)) {
            case AssetTypes.MOVIE -> "scene" + (index + 1);
            case AssetTypes.SONG -> "audio";
            default -> "video";
        };
    }

    /** Avoids clobbering another scene when the uploaded extension changes. */
    private static Path uniqueTarget(Path folder, String fileName, String savedName) {
        Path target = folder.resolve(fileName);
        if (savedName != null && savedName.equals(fileName)) {
            return target; // Overwrite the saved clip itself.
        }
        if (!Files.exists(target)) {
            return target;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String extension = dot > 0 ? fileName.substring(dot) : "";
        int suffix = 2;
        Path candidate;
        do {
            candidate = folder.resolve(base + " (" + suffix++ + ")" + extension);
        } while (Files.exists(candidate));
        return candidate;
    }

    /** A replaced clip plus the backup kept until the database rows are saved. */
    static final class ReplacementResult {
        private final List<String> resourcePaths;
        private final List<FileBackup> backups = new ArrayList<>();
        private final List<Path> created = new ArrayList<>();

        ReplacementResult(List<String> resourcePaths) {
            this.resourcePaths = resourcePaths;
        }

        List<String> resourcePaths() {
            return resourcePaths;
        }

        /** Copies one clip over its target, keeping the previous file aside. */
        void install(File source, Path target) throws IOException {
            Files.createDirectories(target.getParent());
            if (Files.exists(target)) {
                Path backup = target.resolveSibling(
                        target.getFileName() + ".old-" + System.nanoTime());
                Files.move(target, backup, StandardCopyOption.REPLACE_EXISTING);
                backups.add(new FileBackup(target, backup));
            }
            created.add(target);
            Files.copy(source.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
        }

        /** Moves an old clip out of the way until the save succeeds. */
        void retire(Path file) throws IOException {
            if (!Files.exists(file)) {
                return;
            }
            Path backup = file.resolveSibling(file.getFileName() + ".old-" + System.nanoTime());
            Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
            backups.add(new FileBackup(file, backup));
        }

        /** Drops the backups once the database points at the new clips. */
        void commit() {
            for (FileBackup backup : backups) {
                try {
                    Files.deleteIfExists(backup.backup());
                } catch (IOException ignored) {
                    // A leftover backup is harmless.
                }
            }
            backups.clear();
            created.clear();
        }

        /** Puts every overwritten clip back after a failed save. */
        void rollback() {
            for (Path path : created) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best effort cleanup.
                }
            }
            for (int i = backups.size() - 1; i >= 0; i--) {
                FileBackup backup = backups.get(i);
                try {
                    Files.move(backup.backup(), backup.target(),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // Best effort restore.
                }
            }
            backups.clear();
            created.clear();
        }
    }

    private record FileBackup(Path target, Path backup) { }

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
