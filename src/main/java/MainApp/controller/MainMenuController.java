package MainApp.controller;

import MainApp.dao.DailyChallengeDao;
import MainApp.dao.GCoinDao;
import MainApp.dao.StreakDao;
import MainApp.model.User;
import MainApp.util.EnvConfig;
import MainApp.util.GCoin;
import MainApp.util.Icons;
import MainApp.util.Navigator;
import MainApp.util.RewardClaimAnimation;
import MainApp.util.TrailerBackground;
import MainApp.util.ModalPositioning;
import MainApp.util.PageLifecycle;
import MainApp.util.Session;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.Node;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.awt.Desktop;
import java.net.URI;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;

/** Landing menu with account and settings, both backed by real user_tbl fields. */
public class MainMenuController implements PageLifecycle {

    @FXML private Button btnNotifications;
    @FXML private Circle notificationDot;
    @FXML private Button btnAccount;
    @FXML private Button btnSetting;
    @FXML private Label lblFooterInfo;
    @FXML private ImageView brandLogo;
    @FXML private StackPane posterStage;
    @FXML private VBox menuHero;
    @FXML private HBox menuHeader;
    @FXML private VBox menuTopArea;
    @FXML private StackPane menuFooter;
    @FXML private StackPane menuRoot;
    @FXML private Button navSingleplayer;
    @FXML private Button navMultiplayer;
    @FXML private Button navParty;
    @FXML private StackPane accountAvatar;
    @FXML private Label lblAccountName;
    @FXML private Label lblAccountLevel;
    @FXML private VBox streakWidget;
    @FXML private Label lblStreakTitle;
    @FXML private HBox streakWeekRow;
    @FXML private VBox menuSideStack;
    @FXML private Button communityButton;
    @FXML private HBox dailyChallengeCard;
    @FXML private Label lblDailyChallengeNote;
    @FXML private ImageView dailyChallengeIcon;
    @FXML private ImageView topCoinIcon;
    @FXML private Label lblCoinBalance;
    @FXML private HBox coinClaimBox;
    @FXML private ImageView coinBoxIcon;
    @FXML private Label lblDailyCoinAmount;
    @FXML private Button btnClaimCoins;
    /** Scales the hero block down when the window is too short/narrow for it. */
    private final Scale heroScale = new Scale(1, 1);
    private ParallelTransition pageIntro;
    private ParallelTransition pageOutro;
    private boolean leaving;
    private boolean introWaitingForStage;
    private PlayerTopBar topBar;
    private static final String FLAME_PATH =
            "M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 "
                    + ".5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 "
                    + "1-3a2.5 2.5 0 0 0 2.5 2.5z";
    private StackPane streakOverlay;
    private ParallelTransition streakOverlayTransition;
    private YearMonth streakCalendarMonth = YearMonth.now();
    private StreakDao.StreakData streakData = StreakDao.StreakData.empty();
    private Label streakCalendarMonthLabel;
    private GridPane streakCalendarGrid;
    private Button streakCalendarNextButton;
    private Timeline streakDayRollover;
    private LocalDate streakWidgetDay = LocalDate.now();
    private GCoinDao.DailyState dailyCoinState;
    private DailyChallengeDao.State challengeState =
            new DailyChallengeDao.State(DailyChallengeDao.currentChallengeDay(),
                    false, LocalDateTime.now().plusHours(1));


    @FXML
    void initialize() {
        // Same shared top bar as the Game Cards and lobby pages: brand, modes,
        // wallet, account, notifications, settings and home.
        topBar = PlayerTopBar.install(menuRoot, new PlayerTopBar.Parts(
                brandLogo, navSingleplayer, navMultiplayer, navParty,
                btnAccount, accountAvatar, lblAccountName, lblAccountLevel,
                topCoinIcon, lblCoinBalance,
                btnNotifications, notificationDot, btnSetting, null),
                () -> {
                    // The landing page has no home button.
                });
        if (menuHero != null) {
            // The hero's transparent box overlaps the top area; without this
            // it swallows clicks meant for the streak/daily cards behind it.
            menuHero.setPickOnBounds(false);
            menuHero.setBackground(null);
            menuHero.getTransforms().add(heroScale);
            menuHero.widthProperty().addListener((obs, old, value) -> updateHeroScale());
            menuHero.heightProperty().addListener((obs, old, value) -> updateHeroScale());
        }
        if (menuTopArea != null) {
            menuTopArea.heightProperty().addListener((obs, old, value) -> updateHeroScale());
        }
        if (menuFooter != null) {
            menuFooter.heightProperty().addListener((obs, old, value) -> updateHeroScale());
        }
        if (coinBoxIcon != null) {
            coinBoxIcon.setImage(GCoin.image());
        }
        if (coinClaimBox != null) {
            // Claim clicks must not bubble to the streak widget and open it.
            coinClaimBox.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> event.consume());
        }
        if (dailyChallengeCard != null) {
            // The whole card is the button; wire it here so every part of the
            // box (icon, text, padding) activates it, mouse or keyboard.
            dailyChallengeCard.setOnMouseClicked(event -> onDailyChallengeClicked());
            dailyChallengeCard.setFocusTraversable(true);
            dailyChallengeCard.setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                    onDailyChallengeClicked();
                    event.consume();
                }
            });
        }
        updateStreakWidget();
        loadDailyChallengeIcon();
        updateDailyChallengeCard();
        lblFooterInfo.setText("©2026 GuessIt");
    }

    @Override
    public void onPageShown() {
        TrailerBackground.attach(posterStage);
        if (topBar != null) {
            topBar.onPageShown();
        }
        streakWidgetDay = LocalDate.now();
        updateStreakWidget();
        updateDailyChallengeCard();
        startStreakDayRollover();
        updateHeroScale();
        leaving = false;
        playPageIntro();
    }

    /** Landing intro: top bar drops from the top, left boxes slide in, hero fades. */
    private void playPageIntro() {
        if (menuRoot != null) {
            menuRoot.setMouseTransparent(false);
        }
        if (!stageShowing()) {
            return;
        }
        if (pageIntro != null) {
            pageIntro.stop();
            pageIntro = null;
        }
        if (pageOutro != null) {
            pageOutro.stop();
            pageOutro = null;
        }
        // Arriving from sign-in / guest play: the auth ticket is still sliding
        // out underneath, so the landing pieces enter together with it.
        boolean fromAuth = "login".equals(Navigator.previousKey())
                || "register".equals(Navigator.previousKey());
        if (menuSideStack != null) {
            menuSideStack.setTranslateX(0);
            menuSideStack.setOpacity(1);
        }
        if (menuHeader != null) {
            if (fromAuth) {
                menuHeader.setTranslateY(-78);
                menuHeader.setOpacity(0);
            } else {
                menuHeader.setTranslateY(0);
                menuHeader.setOpacity(1);
            }
        }
        List<Animation> parts = new ArrayList<>();
        if (fromAuth && menuHeader != null) {
            TranslateTransition headerSlide = new TranslateTransition(
                    Duration.millis(420), menuHeader);
            headerSlide.setFromY(-78);
            headerSlide.setToY(0);
            headerSlide.setDelay(Duration.millis(40));
            headerSlide.setInterpolator(Interpolator.EASE_OUT);
            parts.add(headerSlide);
            parts.add(fade(menuHeader, 0, 1, 260));
        }
        int baseDelay = fromAuth ? 70 : 0;
        addIntroSlide(parts, coinClaimBox, baseDelay);
        addIntroSlide(parts, streakWidget, baseDelay + 55);
        addIntroSlide(parts, dailyChallengeCard, baseDelay + 110);
        addIntroSlide(parts, communityButton, baseDelay + 165);
        if (menuHero != null) {
            menuHero.setOpacity(0);
            parts.add(fade(menuHero, 0, 1, fromAuth ? 260 : 190));
        }
        if (parts.isEmpty()) {
            return;
        }
        pageIntro = new ParallelTransition(parts.toArray(new Animation[0]));
        pageIntro.play();
    }

    /** The stage may not be visible yet on startup; replay once it is. */
    private boolean stageShowing() {
        if (menuRoot == null || menuRoot.getScene() == null) {
            return true;
        }
        Window window = menuRoot.getScene().getWindow();
        if (window == null || window.isShowing()) {
            return true;
        }
        if (!introWaitingForStage) {
            introWaitingForStage = true;
            window.showingProperty().addListener((obs, was, showing) -> {
                if (showing) {
                    introWaitingForStage = false;
                    playPageIntro();
                }
            });
        }
        return false;
    }

    private void addIntroSlide(List<Animation> parts, Node node, double delay) {
        if (node == null) {
            return;
        }
        node.setTranslateX(-110);
        node.setOpacity(0);
        parts.add(slide(node, -110, 0, 340, delay, Interpolator.EASE_OUT));
        parts.add(fade(node, 0, 1, 340, delay));
    }

    /**
     * The landing's exit before Menu Cards: every box slides off to the left,
     * the hero fades out fast.
     */
    private void playPageOutro(Runnable onFinished) {
        if (leaving) {
            return;
        }
        leaving = true;
        if (menuRoot != null) {
            menuRoot.setMouseTransparent(true);
        }
        if (pageIntro != null) {
            pageIntro.stop();
            pageIntro = null;
        }
        if (pageOutro != null) {
            pageOutro.stop();
        }
        List<Animation> parts = new ArrayList<>();
        addOutroSlide(parts, coinClaimBox, 0);
        addOutroSlide(parts, streakWidget, 35);
        addOutroSlide(parts, dailyChallengeCard, 70);
        addOutroSlide(parts, communityButton, 105);
        if (menuHero != null) {
            parts.add(fade(menuHero, 1, 0, 140));
        }
        if (parts.isEmpty()) {
            onFinished.run();
            return;
        }
        pageOutro = new ParallelTransition(parts.toArray(new Animation[0]));
        pageOutro.setOnFinished(event -> {
            pageOutro = null;
            onFinished.run();
        });
        pageOutro.play();
    }

    private void addOutroSlide(List<Animation> parts, Node node, double delay) {
        if (node == null) {
            return;
        }
        parts.add(slide(node, 0, -140, 220, delay, Interpolator.EASE_IN));
        parts.add(fade(node, 1, 0, 220));
    }

    private static TranslateTransition slide(Node node, double fromX, double toX,
                                             double millis, double delay,
                                             Interpolator easing) {
        TranslateTransition slide = new TranslateTransition(Duration.millis(millis), node);
        slide.setFromX(fromX);
        slide.setToX(toX);
        slide.setDelay(Duration.millis(delay));
        slide.setInterpolator(easing);
        return slide;
    }

    private static FadeTransition fade(Node node, double from, double to, double millis) {
        return fade(node, from, to, millis, 0);
    }

    private static FadeTransition fade(Node node, double from, double to,
                                       double millis, double delay) {
        FadeTransition fade = new FadeTransition(Duration.millis(millis), node);
        fade.setFromValue(from);
        fade.setToValue(to);
        fade.setDelay(Duration.millis(delay));
        fade.setInterpolator(Interpolator.EASE_OUT);
        return fade;
    }

    /** Refreshes the week strip, challenge state and countdown while the page stays open. */
    private void startStreakDayRollover() {
        if (streakDayRollover == null) {
            streakDayRollover = new Timeline(new KeyFrame(Duration.seconds(30), event -> {
                LocalDate today = LocalDate.now();
                if (!today.equals(streakWidgetDay)) {
                    streakWidgetDay = today;
                    updateStreakWidget();
                }
                if (!challengeState.challengeDay()
                        .equals(DailyChallengeDao.currentChallengeDay())) {
                    updateDailyChallengeCard();
                } else {
                    renderDailyChallengeCard();
                }
                if (dailyCoinState == null || !dailyCoinState.claimDay()
                        .equals(DailyChallengeDao.currentChallengeDay())) {
                    updateStreakWidget();
                } else {
                    renderDailyCoinBox();
                }
            }));
            streakDayRollover.setCycleCount(Timeline.INDEFINITE);
        }
        streakDayRollover.play();
    }

    /**
     * Keeps the headline + Choose Game mode block centered and fully visible:
     * when the window is smaller than the hero's preferred size, scale it
     * around its center so it shrinks instead of sliding under the header or
     * footer.
     */
    private void updateHeroScale() {
        if (menuHero == null) {
            return;
        }
        double w = menuHero.getWidth();
        double h = menuHero.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        double neededW = menuHero.prefWidth(-1);
        double neededH = menuHero.prefHeight(neededW);
        if (neededW <= 0 || neededH <= 0) {
            return;
        }
        double scale = Math.min(1.0, Math.min(w / neededW, h / neededH));
        heroScale.setPivotX(w / 2.0);
        heroScale.setPivotY(h / 2.0);
        heroScale.setX(scale);
        heroScale.setY(scale);
        // Keep the hero block centred in the whole window, not just the
        // space between the taller top area and the shorter footer.
        double top = menuTopArea == null ? 0 : menuTopArea.getHeight();
        double bottom = menuFooter == null ? 0 : menuFooter.getHeight();
        double slack = Math.max(0, (h - neededH * scale) / 2.0);
        double shift = Math.max(-slack, Math.min(slack, (bottom - top) / 2.0));
        menuHero.setTranslateY(shift);
    }

    @Override
    public void onPageHidden() {
        releasePageResources();
    }

    @Override
    public void dispose() {
        releasePageResources();
    }

    private void releasePageResources() {
        if (menuRoot != null) {
            menuRoot.setMouseTransparent(false);
        }
        if (pageIntro != null) {
            pageIntro.stop();
            pageIntro = null;
        }
        if (pageOutro != null) {
            pageOutro.stop();
            pageOutro = null;
        }
        if (streakDayRollover != null) {
            streakDayRollover.stop();
            streakDayRollover = null;
        }
        if (topBar != null) {
            topBar.onPageHidden();
        }
        hideStreakOverlay();
    }

    // ------------------------------------------------------------- daily streak

    private void updateStreakWidget() {
        if (lblStreakTitle == null || streakWeekRow == null) {
            return;
        }
        StreakDao.StreakData data = loadStreakData();
        streakData = data;
        lblStreakTitle.setText(data.currentStreak() + " DAYS STREAK");
        streakWeekRow.getChildren().clear();

        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        String[] letters = {"M", "T", "W", "T", "F", "S", "S"};
        for (int i = 0; i < 7; i++) {
            LocalDate date = weekStart.plusDays(i);
            boolean future = date.isAfter(today);
            boolean isToday = date.equals(today);
            boolean played = data.playedOn(date);
            boolean streakDay = played
                    && data.currentStreak() > 0
                    && data.startDate() != null
                    && !date.isBefore(data.startDate());
            VBox day = new VBox(4);
            day.setAlignment(Pos.CENTER);
            day.getStyleClass().add("menu-streak-day");
            if (future) {
                day.getStyleClass().add("menu-streak-day-future");
            }
            if (isToday) {
                day.getStyleClass().add("menu-streak-day-today");
            }
            Label letter = new Label(letters[i]);
            letter.getStyleClass().add("menu-streak-day-letter");
            StackPane dateBox = new StackPane();
            dateBox.getStyleClass().add("menu-streak-date");
            if (played) {
                dateBox.getStyleClass().add("menu-streak-date-played");
            }
            if (isToday) {
                dateBox.getStyleClass().add("menu-streak-date-today");
            }
            if (future) {
                dateBox.getStyleClass().add("menu-streak-date-future");
            }
            if (streakDay || isToday) {
                dateBox.getChildren().add(createFlameIcon("menu-streak-flame", 0.70));
            } else {
                Label number = new Label(String.valueOf(date.getDayOfMonth()));
                number.getStyleClass().add("menu-streak-date-text");
                dateBox.getChildren().add(number);
            }
            day.getChildren().addAll(letter, dateBox);
            streakWeekRow.getChildren().add(day);
        }
        updateDailyCoinBox(data);
    }

    /** Loads and paints the daily login G-Coin claim box inside the streak widget. */
    private void updateDailyCoinBox(StreakDao.StreakData data) {
        if (coinClaimBox == null) {
            return;
        }
        int userId = Session.userId();
        int streak = data == null ? 0 : data.currentStreak();
        LocalDateTime now = LocalDateTime.now();
        try {
            dailyCoinState = GCoinDao.dailyState(userId, streak);
        } catch (Exception e) {
            dailyCoinState = new GCoinDao.DailyState(
                    DailyChallengeDao.challengeDay(now), false,
                    GCoinDao.dailyLoginCoins(streak), DailyChallengeDao.nextReset(now));
        }
        renderDailyCoinBox();
    }

    /** Repaints the daily coin box from the cached state without hitting the database. */
    private void renderDailyCoinBox() {
        if (dailyCoinState == null || lblDailyCoinAmount == null
                || btnClaimCoins == null || coinClaimBox == null) {
            return;
        }
        lblDailyCoinAmount.setText("+" + GCoin.format(dailyCoinState.amount()));
        btnClaimCoins.getStyleClass().remove("menu-coin-claim-button-locked");
        coinClaimBox.getStyleClass().remove("menu-coin-box-claimed");
        if (dailyCoinState.claimed()) {
            long hours = dailyCoinState.hoursUntilReset(LocalDateTime.now());
            btnClaimCoins.setText("Locked \u00b7 " + hours + " hr");
            btnClaimCoins.setDisable(true);
            btnClaimCoins.getStyleClass().add("menu-coin-claim-button-locked");
            coinClaimBox.getStyleClass().add("menu-coin-box-claimed");
        } else {
            btnClaimCoins.setText("Claim");
            btnClaimCoins.setDisable(false);
        }
    }

    @FXML
    void claimDailyCoins() {
        User user = Session.user();
        if (user == null) {
            info("Sign in to claim your daily G-coins.");
            return;
        }
        StreakDao.StreakData data = loadStreakData();
        streakData = data;
        try {
            GCoinDao.DailyState state = GCoinDao.dailyState(user.id(), data.currentStreak());
            if (state.claimed()) {
                dailyCoinState = state;
                renderDailyCoinBox();
                return;
            }
            OptionalInt claimed = GCoinDao.claimDaily(user.id(), data.currentStreak());
            if (claimed.isEmpty()) {
                dailyCoinState = GCoinDao.dailyState(user.id(), data.currentStreak());
                renderDailyCoinBox();
                return;
            }
            int amount = claimed.getAsInt();
            dailyCoinState = GCoinDao.dailyState(user.id(), data.currentStreak());
            renderDailyCoinBox();
            if (topBar != null) {
                topBar.refresh();
            }
            String title = "+" + GCoin.format(amount)
                    + (amount == 1 ? " G-coin Claimed!" : " G-coins Claimed!");
            String message = "Daily login reward - come back after 6:00 AM for another claim.";
            RewardClaimAnimation.play(menuRoot, GCoin.image(), title, message, 150);
        } catch (Exception e) {
            info("Could not claim your daily G-coins. Please try again.");
        }
    }

    private StreakDao.StreakData loadStreakData() {
        try {
            return StreakDao.load(Session.userId());
        } catch (Exception e) {
            return StreakDao.StreakData.empty();
        }
    }

    private SVGPath createFlameIcon(String styleClass, double scale) {
        SVGPath flame = new SVGPath();
        flame.setContent(FLAME_PATH);
        flame.getStyleClass().add(styleClass);
        flame.getTransforms().add(new Scale(scale, scale, 12, 12));
        return flame;
    }

    @FXML
    void openStreakPage() {
        if (menuRoot == null) {
            return;
        }
        if (topBar != null) {
            topBar.onPageHidden();
        }
        hideStreakOverlay();

        StreakDao.StreakData data = loadStreakData();
        streakData = data;
        streakCalendarMonth = YearMonth.now();

        StackPane overlay = new StackPane();
        overlay.getStyleClass().add("streak-page-overlay");
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        overlay.setOnMouseClicked(event -> {
            if (event.getTarget() == overlay) {
                hideStreakOverlay();
            }
        });

        Button close = new Button();
        close.getStyleClass().add("streak-close-button");
        close.setGraphic(Icons.of(Feather.X, 20));
        close.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        close.setOnAction(event -> hideStreakOverlay());
        StackPane.setAlignment(close, Pos.TOP_RIGHT);
        StackPane.setMargin(close, new Insets(22, 26, 0, 0));

        VBox page = new VBox(16);
        page.getStyleClass().add("streak-page");
        page.setAlignment(Pos.TOP_CENTER);
        page.setMaxWidth(860);
        page.setMaxHeight(Region.USE_PREF_SIZE);
        page.setPadding(new Insets(18, 20, 22, 20));

        int current = data.currentStreak();
        Label count = new Label(String.valueOf(current));
        count.getStyleClass().add("streak-page-count");
        Label dayLabel = new Label(current == 1 ? "DAY STREAK" : "DAYS STREAK");
        dayLabel.getStyleClass().add("streak-page-label");
        Label hint = new Label(current == 0
                ? "Finish any match today to start your streak."
                : "Finish any match today to keep your streak alive.");
        hint.getStyleClass().add("streak-page-hint");
        VBox hero = new VBox(0, count, dayLabel, hint);
        hero.setAlignment(Pos.CENTER);
        VBox.setMargin(hint, new Insets(6, 0, 0, 0));

        HBox cards = new HBox(18);
        cards.setAlignment(Pos.TOP_CENTER);
        cards.getChildren().addAll(buildHistoryCard(data), buildMilestoneCard(data));
        page.getChildren().addAll(hero, cards);
        overlay.getChildren().addAll(page, close);

        streakOverlay = overlay;
        menuRoot.getChildren().add(overlay);

        overlay.setOpacity(0);
        page.setTranslateY(18);
        FadeTransition fade = new FadeTransition(Duration.millis(180), overlay);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(Interpolator.EASE_OUT);
        TranslateTransition slide = new TranslateTransition(Duration.millis(220), page);
        slide.setFromY(18);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.EASE_OUT);
        streakOverlayTransition = new ParallelTransition(fade, slide);
        streakOverlayTransition.setOnFinished(event -> {
            if (streakOverlay == overlay) {
                overlay.setOpacity(1);
                page.setTranslateY(0);
            }
        });
        streakOverlayTransition.play();
    }

    private VBox buildHistoryCard(StreakDao.StreakData data) {
        VBox card = new VBox(8);
        card.getStyleClass().add("streak-card");
        card.setPrefWidth(360);
        card.setMinWidth(360);
        Label title = new Label("History");
        title.getStyleClass().add("streak-card-title");
        String startedText = data.startDate() == null
                ? "NO STREAK STARTED YET"
                : "STARTED ON " + DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
                        .format(data.startDate()).toUpperCase(Locale.ROOT);
        Label started = new Label(startedText);
        started.getStyleClass().add("streak-card-subtitle");

        VBox calendar = new VBox(8);
        calendar.getStyleClass().add("streak-calendar");
        HBox nav = new HBox(6);
        nav.setAlignment(Pos.CENTER);
        Button prev = new Button();
        prev.setGraphic(Icons.of(Feather.CHEVRON_LEFT, 14));
        prev.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        prev.getStyleClass().add("streak-calendar-nav");
        prev.setOnAction(event -> {
            streakCalendarMonth = streakCalendarMonth.minusMonths(1);
            rebuildStreakCalendar();
        });
        Button next = new Button();
        next.setGraphic(Icons.of(Feather.CHEVRON_RIGHT, 14));
        next.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        next.getStyleClass().add("streak-calendar-nav");
        next.setOnAction(event -> {
            if (streakCalendarMonth.isBefore(YearMonth.now())) {
                streakCalendarMonth = streakCalendarMonth.plusMonths(1);
                rebuildStreakCalendar();
            }
        });
        streakCalendarNextButton = next;
        streakCalendarMonthLabel = new Label();
        streakCalendarMonthLabel.getStyleClass().add("streak-calendar-month");
        streakCalendarMonthLabel.setAlignment(Pos.CENTER);
        streakCalendarMonthLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(streakCalendarMonthLabel, Priority.ALWAYS);
        nav.getChildren().addAll(prev, streakCalendarMonthLabel, next);

        HBox weekdays = new HBox(5);
        weekdays.setAlignment(Pos.CENTER);
        String[] names = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};
        for (String name : names) {
            Label label = new Label(name);
            label.getStyleClass().add("streak-calendar-weekday");
            label.setAlignment(Pos.CENTER);
            label.setMinWidth(38);
            label.setPrefWidth(38);
            weekdays.getChildren().add(label);
        }
        streakCalendarGrid = new GridPane();
        streakCalendarGrid.setHgap(5);
        streakCalendarGrid.setVgap(5);
        streakCalendarGrid.setAlignment(Pos.CENTER);

        calendar.getChildren().addAll(nav, weekdays, streakCalendarGrid);
        card.getChildren().addAll(title, started, calendar);
        rebuildStreakCalendar();
        return card;
    }

    private void rebuildStreakCalendar() {
        if (streakCalendarGrid == null || streakCalendarMonthLabel == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        streakCalendarMonthLabel.setText(streakCalendarMonth.atDay(1)
                .format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
                .toUpperCase(Locale.ROOT));
        if (streakCalendarNextButton != null) {
            streakCalendarNextButton.setDisable(!streakCalendarMonth.isBefore(YearMonth.now()));
        }
        streakCalendarGrid.getChildren().clear();
        int col = streakCalendarMonth.atDay(1).getDayOfWeek().getValue() - 1;
        int row = 0;
        for (int day = 1; day <= streakCalendarMonth.lengthOfMonth(); day++) {
            LocalDate date = streakCalendarMonth.atDay(day);
            boolean played = streakData.playedOn(date);
            boolean isToday = date.equals(today);
            boolean streakDay = played
                    && streakData.currentStreak() > 0
                    && streakData.startDate() != null
                    && !date.isBefore(streakData.startDate());
            StackPane cell = new StackPane();
            cell.getStyleClass().add("streak-calendar-day");
            if (played) {
                cell.getStyleClass().add("streak-calendar-day-played");
            }
            if (isToday) {
                cell.getStyleClass().add("streak-calendar-day-today");
            }
            if (date.isAfter(today)) {
                cell.getStyleClass().add("streak-calendar-day-future");
            }
            if (streakDay || isToday) {
                cell.getChildren().add(createFlameIcon("streak-calendar-flame", 0.72));
            } else {
                Label number = new Label(String.valueOf(day));
                number.getStyleClass().add("streak-calendar-day-text");
                cell.getChildren().add(number);
            }
            streakCalendarGrid.add(cell, col, row);
            col++;
            if (col == 7) {
                col = 0;
                row++;
            }
        }
    }

    private VBox buildMilestoneCard(StreakDao.StreakData data) {
        VBox card = new VBox(8);
        card.getStyleClass().add("streak-card");
        card.setPrefWidth(420);
        card.setMinWidth(420);
        Label title = new Label("Upcoming milestone");
        title.getStyleClass().add("streak-card-title");

        int current = data.currentStreak();
        int[] milestones = {7, 14, 30, 60, 100, 365};
        int target = milestones[milestones.length - 1];
        for (int milestone : milestones) {
            if (milestone > current) {
                target = milestone;
                break;
            }
        }
        if (current >= target) {
            target = ((current / 365) + 1) * 365;
        }
        int daysLeft = Math.max(0, target - current);
        Label subtitle = new Label(daysLeft + (daysLeft == 1 ? " DAY LEFT" : " DAYS LEFT"));
        subtitle.getStyleClass().add("streak-card-subtitle");

        VBox panel = new VBox(12);
        panel.getStyleClass().add("streak-milestone-panel");
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(4);
        bar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(bar, Priority.ALWAYS);
        int segments = 10;
        int filled = current <= 0 ? 0
                : Math.min(segments, Math.max(1, (int) Math.round((double) current / target * segments)));
        for (int i = 0; i < segments; i++) {
            Region segment = new Region();
            segment.getStyleClass().add("streak-milestone-segment");
            if (i < filled) {
                segment.getStyleClass().add("streak-milestone-segment-active");
            }
            segment.setMinWidth(8);
            segment.setPrefWidth(24);
            segment.setMinHeight(12);
            segment.setPrefHeight(12);
            segment.setMaxHeight(12);
            HBox.setHgrow(segment, Priority.ALWAYS);
            bar.getChildren().add(segment);
        }
        Label badge = new Label(target + " DAYS");
        badge.getStyleClass().add("streak-milestone-badge");
        row.getChildren().addAll(bar, badge);
        Label progress = new Label(current + " / " + target + " DAYS");
        progress.getStyleClass().add("streak-milestone-progress");
        panel.getChildren().addAll(row, progress);
        card.getChildren().addAll(title, subtitle, panel);
        return card;
    }

    private void hideStreakOverlay() {
        if (streakOverlayTransition != null) {
            streakOverlayTransition.stop();
            streakOverlayTransition = null;
        }
        if (streakOverlay != null) {
            if (menuRoot != null) {
                menuRoot.getChildren().remove(streakOverlay);
            }
            streakOverlay = null;
        }
        streakCalendarMonthLabel = null;
        streakCalendarGrid = null;
        streakCalendarNextButton = null;
    }

    // ---------------------------------------------------------- daily challenge

    private void loadDailyChallengeIcon() {
        if (dailyChallengeIcon == null) {
            return;
        }
        try (java.io.InputStream in = MainMenuController.class
                .getResourceAsStream("/assets/icons/daily-challenge.png")) {
            if (in != null) {
                dailyChallengeIcon.setImage(new Image(in));
            }
        } catch (Exception ignored) {
            // The card still works without its artwork.
        }
    }

    private void updateDailyChallengeCard() {
        if (dailyChallengeCard == null || lblDailyChallengeNote == null) {
            return;
        }
        DailyChallengeDao.State state;
        try {
            state = DailyChallengeDao.load(Session.userId());
        } catch (Exception e) {
            state = new DailyChallengeDao.State(DailyChallengeDao.currentChallengeDay(),
                    false, DailyChallengeDao.nextReset(LocalDateTime.now()));
        }
        challengeState = state;
        renderDailyChallengeCard();
    }

    /** Repaints the card from the cached state without hitting the database. */
    private void renderDailyChallengeCard() {
        if (dailyChallengeCard == null || lblDailyChallengeNote == null) {
            return;
        }
        boolean available = challengeState.available();
        lblDailyChallengeNote.setText(available
                ? "Ready to play - tap to start"
                : "Unlocks in " + hoursPhrase(
                        challengeState.hoursUntilReset(LocalDateTime.now())));
        dailyChallengeCard.getStyleClass().remove("menu-daily-card-locked");
        if (!available) {
            dailyChallengeCard.getStyleClass().add("menu-daily-card-locked");
        }
    }

    @FXML
    void onDailyChallengeClicked() {
        if (menuRoot == null) {
            return;
        }
        updateDailyChallengeCard();
        if (topBar != null) {
            topBar.openDailyChallenge();
        }
    }

    private static String hoursPhrase(long hours) {
        return hours + (hours == 1 ? " hr" : " hrs");
    }

    @FXML
    void goToGameSelection(ActionEvent event) {
        if (topBar != null) {
            topBar.onPageHidden();
        }
        playPageOutro(() -> Navigator.go("cards"));
    }

    @FXML
    void openCommunity(ActionEvent event) {
        String invite = EnvConfig.get("GUESSIT_DISCORD_URL");
        if (!EnvConfig.present(invite)) {
            info("Community invite is not configured.\nAdd GUESSIT_DISCORD_URL to your .env file.");
            return;
        }
        try {
            if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(invite));
                return;
            }
        } catch (Exception ignored) {
            // Fall back to showing the invite below.
        }
        info("Could not open your browser.\nJoin our Discord here:\n" + invite);
    }

    private static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }

}
