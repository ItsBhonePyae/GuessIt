package MainApp.controller;

import MainApp.dao.CatalogDao;
import MainApp.model.Movie;
import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.CollapsibleRail;
import MainApp.util.Icons;
import MainApp.util.ModalPositioning;
import MainApp.util.NotificationPopover;
import MainApp.util.Navigator;
import MainApp.util.PageLifecycle;
import MainApp.util.Skeleton;
import MainApp.util.PlayerNotifications;
import MainApp.util.Session;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.concurrent.Task;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Movie lobby (idle screen): rows of real posters drift slowly back and forth
 * behind the hero. Layout follows {@code View/MoviePlayerDemo.fxml}, palette
 * follows {@code actualapp/fxml_view/Movie.fxml}.
 */
public class MovieLobbyController implements PageLifecycle {

    private static final String POSTER_DIR = "/assets/the movie posters/";

    private static final double POSTER_WIDTH = 180;
    private static final double POSTER_HEIGHT = 270;
    private static final double POSTER_GAP = 14;
    private static final double POSTER_RADIUS = 14;
    private static final int MIN_ROWS = 3;

    private static final String[] POSTER_TONES = {
            "poster-a", "poster-b", "poster-c", "poster-d", "poster-e",
            "poster-f", "poster-g", "poster-h", "poster-i", "poster-j"
    };

    /** One entry: title, genre tag, poster file in assets/the movie posters. */
    private static final String[][] POSTERS = {
            {"ABOVE THE BELOW", "THRILLER", "above_the_below.jpg"},
            {"DUNE: PART THREE", "SCI-FI", "dune_part_three_ver24.jpg"},
            {"MOANA", "ADVENTURE", "moana_ver15.jpg"},
            {"THE CAT IN THE HAT", "FAMILY", "cat_in_the_hat_ver4.jpg"},
            {"EBENEZER", "DRAMA", "ebenezer_ver2.jpg"},
            {"I PLAY ROCKY", "DRAMA", "i_play_rocky_ver2.jpg"},
            {"AVENGERS: DOOMSDAY", "ACTION", "avengers_doomsday_ver7.jpg"},
            {"HEXED", "FANTASY", "hexed_ver3.jpg"},
            {"THE LONG WINTER", "DRAMA", "long_winter_ver2.jpg"},
            {"SPIDER-MAN: BRAND NEW DAY", "ACTION", "spiderman_brand_new_day_ver25.jpg"},
            {"SNOWDEN", "THRILLER", "snowden.jpg"},
            {"STAR WARS", "SCI-FI", "star_wars_ver17.jpg"},
            {"WHALE FALL", "MYSTERY", "whalefall_ver4.jpg"}
    };

    @FXML private StackPane lobbyRoot;
    @FXML private StackPane stage;
    @FXML private VBox posterWall;
    @FXML private VBox heroPanel;
    @FXML private Label kickerLabel;
    @FXML private Label headingLabel;
    @FXML private Label subtitleLabel;
    @FXML private HBox ctaRow;
    @FXML private Label libraryNote;
    @FXML private Label statusLabel;
    @FXML private Label lblUser;
    @FXML private Label lblUserMeta;
    @FXML private StackPane avatar;
    @FXML private Label avatarLetter;
    @FXML private Button lblLogout;
    @FXML private VBox rail;
    @FXML private Button railToggle;
    @FXML private VBox railBrand;
    @FXML private ImageView brandLogo;
    @FXML private VBox profileIdentity;
    @FXML private Button notificationsButton;
    @FXML private Circle notificationDot;
    @FXML private Button playButton;
    @FXML private Button singleplayerButton;
    @FXML private Button historyButton;
    @FXML private VBox historyPage;
    @FXML private ScrollPane historyScroll;
    @FXML private HBox historyCards;
    @FXML private Label historyEmptyLabel;
    @FXML private StackPane historyDetail;
    @FXML private VBox historyDetailRounds;
    @FXML private Label historyDetailTitle;
    @FXML private Label historyDetailSubtitle;
    private final List<Node> posters = new ArrayList<>();
    private final List<Animation> introAnimations = new ArrayList<>();
    private final List<Timeline> rowDrifts = new ArrayList<>();
    private final Map<String, Image> imageCache = new HashMap<>();
    private final List<Skeleton.Shine> posterShines = new ArrayList<>();
    private Skeleton.Shine libraryNoteShine;
    private final PauseTransition rebuildDelay = new PauseTransition(Duration.millis(160));

    private boolean introPlayed;
    private boolean historyOpen;
    private LobbyHistory historyView;
    private boolean pageVisible = true;
    private boolean disposed;
    private Task<List<Movie>> libraryTask;
    private int libraryToken;
    private ChangeListener<Number> rebuildWidthListener;
    private ChangeListener<Number> rebuildHeightListener;
    private ChangeListener<Number> heroWidthListener;
    private EventHandler<KeyEvent> escapeHandler;
    private ChangeListener<Scene> shortcutSceneListener;
    private Scene shortcutScene;

    @FXML
    void initialize() {
        Branding.install(brandLogo);
        applySession();
        Icons.on(lblLogout, Feather.LOG_OUT, 13);
        CollapsibleRail.install(rail, railToggle,
                List.of(railBrand, profileIdentity),
                List.of(singleplayerButton, historyButton, lblLogout));
        updateNotificationDot();
        historyView = new LobbyHistory(historyScroll, historyCards, historyEmptyLabel,
                historyDetail, historyDetailRounds, historyDetailTitle, historyDetailSubtitle,
                "movie");
        posterWall.setFillWidth(false);
        clipStage();
        installResizeHandling();
        playIntro();
        loadLibrary();
        installShortcuts();
    }

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        updateNotificationDot();
        attachShortcutFilter();
        applyResponsiveHero();
        rebuildWall();
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        detachShortcutFilter();
        stopIntroAnimations();
        stopDrifts();
        rebuildDelay.stop();
        posterWall.getChildren().clear();
        posters.clear();
        imageCache.clear();
        for (Skeleton.Shine shine : posterShines) {
            shine.dispose();
        }
        posterShines.clear();
        disposeLibraryNoteShine();
        setHistoryOpen(false);
        if (historyView != null) {
            historyView.onPageHidden();
        }
        notificationPopover.hide();
        notificationPopover.getContent().clear();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        libraryToken++;
        if (libraryTask != null) {
            libraryTask.cancel();
            libraryTask = null;
        }
        if (stage != null) {
            if (rebuildWidthListener != null) {
                stage.widthProperty().removeListener(rebuildWidthListener);
            }
            if (rebuildHeightListener != null) {
                stage.heightProperty().removeListener(rebuildHeightListener);
            }
            if (heroWidthListener != null) {
                stage.widthProperty().removeListener(heroWidthListener);
            }
        }
        if (lobbyRoot != null && shortcutSceneListener != null) {
            lobbyRoot.sceneProperty().removeListener(shortcutSceneListener);
        }
        detachShortcutFilter();
        shortcutSceneListener = null;
        escapeHandler = null;
        if (historyView != null) {
            historyView.dispose();
            historyView = null;
        }
        posterWall.getChildren().clear();
        posters.clear();
        imageCache.clear();
    }

    /** Keeps the oversized poster wall from bleeding over the rail. */
    private void clipStage() {
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(stage.widthProperty());
        clip.heightProperty().bind(stage.heightProperty());
        stage.setClip(clip);
        stage.setMinSize(0, 0);
        lobbyRoot.setMinSize(0, 0);
    }

    /* ===================================================== session / rail */

    private void applySession() {
        String name = Session.displayName();
        lblUser.setText(name);
        if (notificationsButton != null) {
            notificationsButton.setVisible(Session.signedIn());
            notificationsButton.setManaged(Session.signedIn());
        }
        if (Session.signedIn()) {
            // Same picture as the profile page and the account popover.
            AvatarPicker.fillAccountAvatar(avatar, Session.userId(), name, "avatar-text", 34);
        } else {
            avatarLetter.setText("G");
            avatar.getChildren().setAll(avatarLetter);
        }

        if (!Session.signedIn()) {
            lblUserMeta.setText("Guest pass");
            lblLogout.setText("Sign in");
        } else if (Session.isAdmin()) {
            lblUserMeta.setText("Administrator");
            lblLogout.setText("Log out");
        } else {
            lblUserMeta.setText("GuessIt player");
            lblLogout.setText("Log out");
        }
    }

    /* =========================================================== library */

    private void loadLibrary() {
        final int token = ++libraryToken;
        showLibraryNoteSkeleton();
        if (libraryTask != null) {
            libraryTask.cancel();
        }
        Task<List<Movie>> task = new Task<>() {
            @Override
            protected List<Movie> call() throws Exception {
                return CatalogDao.movies("movie", 24);
            }
        };
        libraryTask = task;
        task.setOnSucceeded(event -> {
            if (token != libraryToken || disposed) {
                return;
            }
            libraryTask = null;
            List<Movie> movies = task.getValue() == null ? List.of() : task.getValue();
            int count = movies.size();
            clearLibraryNoteSkeleton(count == 0
                    ? "The library is empty — add scenes in the admin console to play."
                    : count + (count == 1 ? " playable movie" : " playable movies")
                            + "  ·  5 rounds  ·  60 seconds per round");
            playButton.setDisable(count == 0);
            statusLabel.setText("");
        });
        task.setOnFailed(event -> {
            if (token != libraryToken || disposed) {
                return;
            }
            libraryTask = null;
            statusLabel.setText("Could not reach the library — showing the lobby preview.");
            clearLibraryNoteSkeleton("5 rounds  ·  60 seconds per round");
        });
        Thread worker = new Thread(task, "guessit-movie-lobby");
        worker.setDaemon(true);
        worker.start();
    }

    private void showLibraryNoteSkeleton() {
        if (libraryNote == null) {
            return;
        }
        disposeLibraryNoteShine();
        StackPane holder = new StackPane(Skeleton.fill());
        holder.setMinSize(250, 14);
        holder.setPrefSize(250, 14);
        holder.setMaxSize(250, 14);
        libraryNote.setText("");
        libraryNote.setGraphic(holder);
        libraryNoteShine = Skeleton.shine(holder);
    }

    private void clearLibraryNoteSkeleton(String text) {
        disposeLibraryNoteShine();
        if (libraryNote != null) {
            libraryNote.setGraphic(null);
            libraryNote.setText(text);
        }
    }

    private void disposeLibraryNoteShine() {
        if (libraryNoteShine != null) {
            libraryNoteShine.dispose();
            libraryNoteShine = null;
        }
    }

    /* ========================================================= poster wall */

    /** Rebuilds the drifting rows to exactly cover the current stage size. */
    private void rebuildWall() {
        double width = stage.getWidth();
        double height = stage.getHeight();
        if (width <= 1 || height <= 1) {
            return;
        }

        stopDrifts();
        posterWall.getChildren().clear();
        posters.clear();

        int rows = Math.max(MIN_ROWS,
                (int) Math.ceil((height + POSTER_GAP) / (POSTER_HEIGHT + POSTER_GAP)));
        int index = 0;
        for (int row = 0; row < rows; row++) {
            double amplitude = 58 + (row % 4) * 12;
            int count = (int) Math.ceil(
                    (width + amplitude * 2 + POSTER_WIDTH) / (POSTER_WIDTH + POSTER_GAP)) + 1;

            HBox rowBox = new HBox(POSTER_GAP);
            rowBox.getStyleClass().add("poster-row");
            rowBox.setAlignment(Pos.CENTER_LEFT);
            for (int column = 0; column < count; column++, index++) {
                rowBox.getChildren().add(createPoster(index, rowBox));
            }
            posterWall.getChildren().add(rowBox);

            double contentWidth = count * (POSTER_WIDTH + POSTER_GAP) - POSTER_GAP;
            double base = -(contentWidth - width) / 2;
            driftRow(rowBox, base, amplitude, 30 + (row % 3) * 6, 6 + row * 3,
                    row % 2 == 0 ? 1 : -1);
        }

        if (introPlayed) {
            for (Node card : posters) {
                card.setOpacity(1);
                card.setTranslateY(0);
                card.setScaleX(1);
                card.setScaleY(1);
            }
        } else {
            introPlayed = true;
            animateWall();
        }
    }

    /** One row, drifting slowly back and forth with its own phase and pace. */
    private void driftRow(HBox row, double base, double amplitude, double seconds,
                          double phase, int direction) {
        double from = base - direction * amplitude;
        double to = base + direction * amplitude;
        row.setTranslateX(from);

        Timeline drift = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(row.translateXProperty(), from)),
                new KeyFrame(Duration.seconds(seconds),
                        new KeyValue(row.translateXProperty(), to, Interpolator.EASE_BOTH)));
        drift.setAutoReverse(true);
        drift.setCycleCount(Animation.INDEFINITE);
        drift.play();
        drift.jumpTo(Duration.seconds(phase));

        // Hold still while the pointer is over the wall.
        row.setOnMouseEntered(event -> drift.pause());
        row.setOnMouseExited(event -> drift.play());
        rowDrifts.add(drift);
    }

    private StackPane createPoster(int index, HBox row) {
        String[] entry = POSTERS[index % POSTERS.length];

        StackPane card = new StackPane();
        card.getStyleClass().addAll("poster", POSTER_TONES[index % POSTER_TONES.length]);
        card.setMinSize(POSTER_WIDTH, POSTER_HEIGHT);
        card.setPrefSize(POSTER_WIDTH, POSTER_HEIGHT);
        card.setMaxSize(POSTER_WIDTH, POSTER_HEIGHT);

        Rectangle clip = new Rectangle(POSTER_WIDTH, POSTER_HEIGHT);
        clip.setArcWidth(POSTER_RADIUS * 2);
        clip.setArcHeight(POSTER_RADIUS * 2);
        card.setClip(clip);

        ImageView image = posterImage(entry[2], card);
        Region scrim = new Region();
        scrim.getStyleClass().add("poster-scrim");
        scrim.setMouseTransparent(true);

        Label number = new Label(String.format("%02d", index + 1));
        number.getStyleClass().add("poster-number");
        number.setMouseTransparent(true);
        StackPane.setAlignment(number, Pos.TOP_LEFT);
        StackPane.setMargin(number, new Insets(12, 0, 0, 13));

        Label tag = new Label(entry[1]);
        tag.getStyleClass().add("poster-tag");
        Label title = new Label(entry[0]);
        title.getStyleClass().add("poster-title");
        title.setWrapText(true);
        title.setMaxWidth(POSTER_WIDTH - 26);

        VBox meta = new VBox(2, tag, title);
        meta.setAlignment(Pos.BOTTOM_LEFT);
        meta.setPadding(new Insets(13));
        meta.setMouseTransparent(true);
        StackPane.setAlignment(meta, Pos.BOTTOM_LEFT);

        if (image != null) {
            posterShines.add(Skeleton.attachImage(card, image, image.getImage()));
        }
        card.getChildren().addAll(scrim, number, meta);
        installHover(card, row);
        posters.add(card);
        return card;
    }

    /** Loads (and caches) one real poster, cover-fitted to the card. */
    private ImageView posterImage(String fileName, StackPane card) {
        Image image = imageCache.computeIfAbsent(fileName, name -> {
            URL url = MovieLobbyController.class.getResource(POSTER_DIR + name);
            if (url == null) {
                System.err.println("[GuessIt] Missing poster: " + POSTER_DIR + name);
                return null;
            }
            return new Image(url.toExternalForm(), POSTER_WIDTH * 2, POSTER_HEIGHT * 2,
                    true, true, true);
        });
        if (image == null) {
            return null;
        }

        ImageView view = new ImageView(image);
        view.setManaged(false);
        view.setMouseTransparent(true);
        view.setSmooth(true);
        view.setPreserveRatio(false);
        Runnable fit = () -> coverFit(view, image, POSTER_WIDTH, POSTER_HEIGHT);
        image.widthProperty().addListener((observable, oldValue, newValue) -> fit.run());
        image.heightProperty().addListener((observable, oldValue, newValue) -> fit.run());
        fit.run();
        return view;
    }

    private static void coverFit(ImageView view, Image image, double width, double height) {
        double imageWidth = image.getWidth();
        double imageHeight = image.getHeight();
        if (imageWidth <= 0 || imageHeight <= 0 || width <= 0 || height <= 0) {
            return;
        }
        double scale = Math.max(width / imageWidth, height / imageHeight);
        double viewportWidth = width / scale;
        double viewportHeight = height / scale;
        view.setViewport(new Rectangle2D((imageWidth - viewportWidth) / 2,
                (imageHeight - viewportHeight) / 2, viewportWidth, viewportHeight));
        view.setFitWidth(width);
        view.setFitHeight(height);
    }

    private void installHover(StackPane card, HBox row) {
        ScaleTransition grow = new ScaleTransition(Duration.millis(190), card);
        grow.setInterpolator(Interpolator.EASE_OUT);
        TranslateTransition lift = new TranslateTransition(Duration.millis(190), card);
        lift.setInterpolator(Interpolator.EASE_OUT);

        card.setOnMouseEntered(event -> {
            card.setViewOrder(-1);
            row.setViewOrder(-1);
            grow.stop();
            lift.stop();
            grow.setToX(1.045);
            grow.setToY(1.045);
            lift.setToY(-8);
            grow.playFromStart();
            lift.playFromStart();
        });
        card.setOnMouseExited(event -> {
            grow.stop();
            lift.stop();
            grow.setToX(1);
            grow.setToY(1);
            lift.setToY(0);
            grow.setOnFinished(done -> {
                if (!card.isHover()) {
                    card.setViewOrder(0);
                    row.setViewOrder(0);
                }
            });
            grow.playFromStart();
            lift.playFromStart();
        });
    }

    /* ======================================================== responsive */

    private void installResizeHandling() {
        rebuildDelay.setOnFinished(event -> {
            if (disposed || !pageVisible) {
                return;
            }
            rebuildWall();
            applyResponsiveHero();
        });
        rebuildWidthListener = (observable, oldValue, newValue) -> {
            if (pageVisible && !disposed) {
                rebuildDelay.playFromStart();
            }
        };
        rebuildHeightListener = (observable, oldValue, newValue) -> {
            if (pageVisible && !disposed) {
                rebuildDelay.playFromStart();
            }
        };
        heroWidthListener = (observable, oldValue, newValue) -> {
            if (pageVisible && !disposed) {
                applyResponsiveHero();
            }
        };
        stage.widthProperty().addListener(rebuildWidthListener);
        stage.heightProperty().addListener(rebuildHeightListener);
        stage.widthProperty().addListener(heroWidthListener);
        javafx.application.Platform.runLater(() -> {
            if (!disposed && pageVisible) {
                applyResponsiveHero();
            }
        });
    }

    /** Scales the hero type and spacing with the stage instead of clipping it. */
    private void applyResponsiveHero() {
        double width = stage.getWidth();
        if (width <= 1) {
            return;
        }
        double headingSize = clamp(width * 0.036, 30, 46);
        headingLabel.setStyle("-fx-font-size: " + Math.round(headingSize) + "px;");
        subtitleLabel.setStyle("-fx-font-size: "
                + Math.round(clamp(width * 0.0115, 12, 14)) + "px;");
        kickerLabel.setStyle("-fx-font-size: "
                + clamp(width * 0.0082, 9, 10.5) + "px;");

        boolean compact = width < 720;
        subtitleLabel.setVisible(!compact);
        subtitleLabel.setManaged(!compact);
        heroPanel.setPadding(new Insets(0, Math.round(clamp(width * 0.05, 26, 60)), 0,
                Math.round(clamp(width * 0.05, 26, 60))));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /* ========================================================== animations */

    private void playIntro() {
        Node[] hero = {kickerLabel, headingLabel, subtitleLabel, ctaRow, libraryNote};
        for (int i = 0; i < hero.length; i++) {
            Node node = hero[i];
            node.setOpacity(0);
            node.setTranslateY(16);

            FadeTransition fade = new FadeTransition(Duration.millis(320), node);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);

            TranslateTransition rise = new TranslateTransition(Duration.millis(360), node);
            rise.setFromY(16);
            rise.setToY(0);
            rise.setInterpolator(Interpolator.EASE_OUT);

            ParallelTransition step = new ParallelTransition(fade, rise);
            step.setDelay(Duration.millis(60L * i));
            step.setOnFinished(done -> {
                node.setOpacity(1);
                node.setTranslateY(0);
            });
            introAnimations.add(step);
            step.play();
        }
    }

    private void animateWall() {
        for (int i = 0; i < posters.size(); i++) {
            Node card = posters.get(i);
            card.setOpacity(0);
            card.setTranslateY(26);
            card.setScaleX(0.95);
            card.setScaleY(0.95);

            FadeTransition fade = new FadeTransition(Duration.millis(420), card);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);

            TranslateTransition rise = new TranslateTransition(Duration.millis(460), card);
            rise.setFromY(26);
            rise.setToY(0);
            rise.setInterpolator(Interpolator.EASE_OUT);

            ScaleTransition settle = new ScaleTransition(Duration.millis(460), card);
            settle.setFromX(0.95);
            settle.setFromY(0.95);
            settle.setToX(1);
            settle.setToY(1);
            settle.setInterpolator(Interpolator.EASE_OUT);

            ParallelTransition step = new ParallelTransition(fade, rise, settle);
            step.setDelay(Duration.millis(90L + i * 18L));
            step.setOnFinished(done -> {
                card.setOpacity(1);
                card.setTranslateY(0);
                card.setScaleX(1);
                card.setScaleY(1);
            });
            introAnimations.add(step);
            step.play();
        }
    }

    private void stopDrifts() {
        for (Timeline drift : rowDrifts) {
            drift.stop();
        }
        rowDrifts.clear();
    }

    /** Holds the wall still while the history page covers it. */
    private void pauseDrifts() {
        for (Timeline drift : rowDrifts) {
            drift.pause();
        }
    }

    private void resumeDrifts() {
        for (Timeline drift : rowDrifts) {
            drift.play();
        }
    }

    private void stopIntroAnimations() {
        for (Animation step : introAnimations) {
            step.stop();
        }
        introAnimations.clear();
        for (Node node : new Node[]{kickerLabel, headingLabel, subtitleLabel, ctaRow, libraryNote}) {
            if (node != null) {
                node.setOpacity(1);
                node.setTranslateY(0);
            }
        }
    }

    private void installShortcuts() {
        escapeHandler = event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (historyView != null && historyView.isDetailOpen()) {
                    historyView.closeDetail();
                } else if (historyOpen) {
                    showLobby();
                } else {
                    home();
                }
                event.consume();
            }
        };
        shortcutSceneListener = (observable, oldScene, scene) -> {
            if (oldScene != null && escapeHandler != null) {
                oldScene.removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
            }
            shortcutScene = null;
            if (scene != null && pageVisible && escapeHandler != null) {
                scene.addEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
                shortcutScene = scene;
            }
        };
        lobbyRoot.sceneProperty().addListener(shortcutSceneListener);
        attachShortcutFilter();
    }

    private void attachShortcutFilter() {
        if (disposed || escapeHandler == null || lobbyRoot == null) {
            return;
        }
        Scene scene = lobbyRoot.getScene();
        if (scene != null && shortcutScene != scene) {
            detachShortcutFilter();
            scene.addEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
            shortcutScene = scene;
        }
    }

    private void detachShortcutFilter() {
        if (shortcutScene != null && escapeHandler != null) {
            shortcutScene.removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
        }
        if (lobbyRoot != null && lobbyRoot.getScene() != null && escapeHandler != null) {
            lobbyRoot.getScene().removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
        }
        shortcutScene = null;
    }

    /* ============================================================= actions */

    @FXML
    void play() {
        // The Singleplayer entry doubles as "back to the lobby" while History is open.
        if (historyOpen) {
            showLobby();
            return;
        }
        GameHost.openSetup();
    }

    @FXML
    void howTo() {
        HowToPlay.start();
    }

    @FXML
    void history() {
        setHistoryOpen(true);
        if (historyView != null) {
            historyView.open();
        }
    }

    @FXML
    void closeHistoryDetail() {
        if (historyView != null) {
            historyView.closeDetail();
        }
    }

    /** Shows the history page over the hero; the table body is filled later. */
    private void setHistoryOpen(boolean open) {
        historyOpen = open;
        historyPage.setVisible(open);
        historyPage.setManaged(open);
        heroPanel.setVisible(!open);
        heroPanel.setManaged(!open);
        statusLabel.setVisible(!open);

        setNavActive(singleplayerButton, !open);
        setNavActive(historyButton, open);

        // The opaque history page hides the wall, so its drift can rest.
        if (open) {
            pauseDrifts();
        } else {
            resumeDrifts();
        }

        if (open) {
            FadeTransition fade = new FadeTransition(Duration.millis(180), historyPage);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            fade.play();
        }
    }

    private void showLobby() {
        setHistoryOpen(false);
    }

    private static void setNavActive(Button button, boolean active) {
        if (button == null) {
            return;
        }
        button.getStyleClass().removeAll("nav-item", "nav-item-active");
        button.getStyleClass().add(active ? "nav-item-active" : "nav-item");
        if (button.getGraphic() instanceof SVGPath icon) {
            icon.getStyleClass().removeAll("icon-nav", "icon-nav-gold");
            icon.getStyleClass().add(active ? "icon-nav-gold" : "icon-nav");
        }
    }

    @FXML
    void home() {
        Navigator.go("menu");
    }

    @FXML
    void settings() {
        if (!Session.signedIn()) {
            info("Sign in to manage account settings.");
            return;
        }
        SettingsDialog.show();
    }

    @FXML
    void notifications() {
        if (!Session.signedIn()) {
            return;
        }
        String error = NotificationPopover.show(notificationPopover, notificationsButton,
                this::updateNotificationDot);
        if (error != null) {
            info("Could not open notifications: " + error);
        }
    }

    /** Shows the red dot on the bell while the player has unread notifications. */
    private void updateNotificationDot() {
        if (notificationDot == null) {
            return;
        }
        try {
            notificationDot.setVisible(PlayerNotifications.hasUnread());
        } catch (Exception e) {
            notificationDot.setVisible(false);
        }
    }

    private final Popup notificationPopover = NotificationPopover.newPopup();

    @FXML
    void openProfile() {
        if (!Session.signedIn()) {
            info("Sign in to open your player profile.");
            return;
        }
        ProfileDialog.show();
    }

    @FXML
    void logout() {
        if (!Session.signedIn()) {
            Navigator.clear("login");
            Navigator.go("login");
            return;
        }
        AuthLogout.run();
        Navigator.clear("menu");
        Navigator.clear("movie");
        Navigator.clear("song");
        Navigator.go("login");
    }

    private void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setHeaderText(null);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }
}
