package MainApp.controller;

import MainApp.dao.DailyChallengeDao;
import MainApp.dao.GCoinDao;
import MainApp.dao.StreakDao;
import MainApp.model.User;
import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.EnvConfig;
import MainApp.util.GCoin;
import MainApp.util.Icons;
import MainApp.util.Levels;
import MainApp.util.Navigator;
import MainApp.util.PlayerNotifications;
import MainApp.util.PlayerTheme;
import MainApp.util.RewardClaimAnimation;
import MainApp.util.TrailerBackground;
import MainApp.util.ModalPositioning;
import MainApp.util.NotificationPopover;
import MainApp.util.PageLifecycle;
import MainApp.util.Session;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.Node;
import javafx.scene.effect.GaussianBlur;
import javafx.geometry.Bounds;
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
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

import java.awt.Desktop;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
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
import java.util.stream.Stream;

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
    private VBox modePopover;
    private Button modePopoverTrigger;
    private String modePopoverKey;
    private ParallelTransition modePopoverTransition;
    private PauseTransition modePopoverHideTimer;
    private PauseTransition notificationHideTimer;
    private PauseTransition accountHideTimer;
    private Node notificationPopoverRoot;
    private Node accountPopoverRoot;
    private static final double MODE_POPOVER_WIDTH = 300;
    private static final double ACCOUNT_POPOVER_WIDTH = 264;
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
    private StackPane challengeModalOverlay;
    private ParallelTransition challengeModalTransition;


    @FXML
    void initialize() {
        notificationPopover = new NotificationPopover(menuRoot);
        Branding.install(brandLogo);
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
        if (topCoinIcon != null) {
            topCoinIcon.setImage(GCoin.image());
            if (topCoinIcon.getParent() != null) {
                Tooltip.install(topCoinIcon.getParent(), new Tooltip("G-Coin"));
            }
        }
        if (coinBoxIcon != null) {
            coinBoxIcon.setImage(GCoin.image());
        }
        if (coinClaimBox != null) {
            // Claim clicks must not bubble to the streak widget and open it.
            coinClaimBox.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> event.consume());
        }
        updateAccountChip();
        btnSetting.setVisible(Session.signedIn());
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
        if (btnAccount != null) {
            btnAccount.hoverProperty().addListener((obs, wasHovered, hovered) -> {
                if (hovered) {
                    cancelAccountHide();
                    showAccountPopover();
                } else {
                    scheduleAccountHide();
                }
            });
        }
        if (btnNotifications != null) {
            btnNotifications.setVisible(Session.signedIn());
            btnNotifications.setManaged(Session.signedIn());
            btnNotifications.hoverProperty().addListener((obs, wasHovered, hovered) -> {
                if (hovered) {
                    cancelNotificationHide();
                    showNotificationPopover();
                } else {
                    scheduleNotificationHide();
                }
            });
        }
        updateNotificationDot();
        updateStreakWidget();
        loadDailyChallengeIcon();
        updateDailyChallengeCard();
        lblFooterInfo.setText("©2026 GuessIt");
        setUpModeTrigger(navSingleplayer, "single");
        setUpModeTrigger(navMultiplayer, "multiplayer");
        setUpModeTrigger(navParty, "party");
        if (menuRoot != null) {
            menuRoot.widthProperty().addListener((obs, old, value) -> positionModePopover(modePopoverTrigger));
            menuRoot.heightProperty().addListener((obs, old, value) -> positionModePopover(modePopoverTrigger));
        }
    }

    private void setUpModeTrigger(Button trigger, String mode) {
        if (trigger == null) {
            return;
        }
        boolean locked = !"single".equals(mode);
        FontIcon icon = Icons.of(locked ? Feather.LOCK : Feather.CHEVRON_DOWN, locked ? 13 : 15);
        trigger.setGraphic(icon);
        trigger.setContentDisplay(ContentDisplay.RIGHT);
        trigger.setGraphicTextGap(5);
        trigger.setOnMouseEntered(event -> {
            cancelModePopoverHide();
            showModePopover(mode, trigger);
        });
        trigger.setOnMouseExited(event -> scheduleModePopoverHide());
    }

    @Override
    public void onPageShown() {
        TrailerBackground.attach(posterStage);
        updateAccountChip();
        streakWidgetDay = LocalDate.now();
        updateStreakWidget();
        updateDailyChallengeCard();
        startStreakDayRollover();
        updateHeroScale();
        updateNotificationDot();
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

    /** Fills the top-bar account chip with the player's avatar, name and level. */
    private void updateAccountChip() {
        if (lblAccountName == null || lblAccountLevel == null || accountAvatar == null) {
            return;
        }
        User user = Session.user();
        if (user == null) {
            lblAccountName.setText("Account");
            lblAccountLevel.setText("Sign in");
            accountAvatar.getChildren().clear();
            if (lblCoinBalance != null) {
                lblCoinBalance.setText("0");
            }
            return;
        }
        lblAccountName.setText(user.username());
        lblAccountLevel.setText("Level " + Levels.levelFor(user.totalExp()));
        lblAccountLevel.setVisible(true);
        lblAccountLevel.setManaged(true);
        accountAvatar.getChildren().clear();
        AvatarPicker.fillAccountAvatar(accountAvatar, user.id(), user.username(),
                "menu-account-avatar-letter", 38, Levels.levelFor(user.totalExp()));
        updateCoinBalance();
    }

    /** Refreshes the top-bar G-Coin wallet chip from the database. */
    private void updateCoinBalance() {
        if (lblCoinBalance == null) {
            return;
        }
        User user = Session.user();
        int balance = 0;
        if (user != null) {
            try {
                balance = GCoinDao.balance(user.id());
            } catch (Exception ignored) {
                // Keep the last rendered value on a database hiccup.
            }
        }
        lblCoinBalance.setText(GCoin.format(balance));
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
        hideModePopover();
        hideStreakOverlay();
        hideDailyChallengeModal();
        cancelNotificationHide();
        notificationPopoverRoot = null;
        accountPopoverRoot = null;
        hideAccountPopover();
        if (notificationPopover != null) {
            notificationPopover.hide();
        }
        accountPopover.getContent().clear();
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
            updateCoinBalance();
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
        hideModePopover();
        cancelNotificationHide();
        if (notificationPopover != null) {
            notificationPopover.hide();
        }
        hideAccountPopover();
        hideStreakOverlay();
        hideDailyChallengeModal();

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
        hideModePopover();
        if (!Session.signedIn()) {
            info("Sign in to play the Daily Challenge.");
            return;
        }
        try {
            challengeState = DailyChallengeDao.load(Session.userId());
        } catch (Exception e) {
            info("Could not check today's Daily Challenge. Please try again.");
            return;
        }
        renderDailyChallengeCard();
        if (!challengeState.available()) {
            info("Daily Challenge complete. Unlocks in "
                    + hoursPhrase(challengeState.hoursUntilReset(LocalDateTime.now())) + ".");
            return;
        }

        cancelNotificationHide();
        if (notificationPopover != null) {
            notificationPopover.hide();
        }
        hideAccountPopover();
        hideStreakOverlay();
        hideDailyChallengeModal();

        StackPane overlay = new StackPane();
        overlay.getStyleClass().add("daily-modal-overlay");
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        overlay.setOnMouseClicked(event -> {
            if (event.getTarget() == overlay) {
                hideDailyChallengeModal();
            }
        });

        VBox card = new VBox(12);
        card.getStyleClass().add("daily-modal-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setMaxWidth(430);
        card.setPrefWidth(430);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        Label kicker = new Label("DAILY CHALLENGE");
        kicker.getStyleClass().add("daily-modal-kicker");
        Label title = new Label("Start today's challenge?");
        title.getStyleClass().add("daily-modal-title");
        Label body = new Label("You'll play today's mixed challenge match. "
                + "Complete every round to finish the Daily Challenge.");
        body.getStyleClass().add("daily-modal-text");
        body.setWrapText(true);
        Label reset = new Label("A new challenge unlocks every day at 6:00 AM.");
        reset.getStyleClass().add("daily-modal-note");
        reset.setWrapText(true);

        Button cancel = new Button("Not now");
        cancel.getStyleClass().add("daily-modal-cancel");
        cancel.setOnAction(event -> hideDailyChallengeModal());
        Button start = new Button("Start Challenge");
        start.getStyleClass().add("daily-modal-start");
        start.setOnAction(event -> {
            hideDailyChallengeModal();
            startDailyChallengeFromModal();
        });
        HBox actions = new HBox(10, cancel, start);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox.setMargin(actions, new Insets(8, 0, 0, 0));

        card.getChildren().addAll(kicker, title, body, reset, actions);
        overlay.getChildren().add(card);
        challengeModalOverlay = overlay;
        menuRoot.getChildren().add(overlay);

        overlay.setOpacity(0);
        card.setTranslateY(22);
        FadeTransition fade = new FadeTransition(Duration.millis(180), overlay);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(Interpolator.EASE_OUT);
        TranslateTransition slide = new TranslateTransition(Duration.millis(220), card);
        slide.setFromY(22);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.EASE_OUT);
        challengeModalTransition = new ParallelTransition(fade, slide);
        challengeModalTransition.setOnFinished(event -> {
            if (challengeModalOverlay == overlay) {
                overlay.setOpacity(1);
                card.setTranslateY(0);
            }
        });
        challengeModalTransition.play();
    }

    private static String hoursPhrase(long hours) {
        return hours + (hours == 1 ? " hr" : " hrs");
    }

    private void startDailyChallengeFromModal() {
        try {
            DailyChallengeDao.State state = DailyChallengeDao.load(Session.userId());
            challengeState = state;
            if (!state.available()) {
                renderDailyChallengeCard();
                return;
            }
            GameHost.startDailyChallenge();
        } catch (Exception e) {
            info(e.getMessage() == null
                    ? "Could not start the Daily Challenge. Please try again."
                    : e.getMessage());
        }
    }

    private void hideDailyChallengeModal() {
        if (challengeModalTransition != null) {
            challengeModalTransition.stop();
            challengeModalTransition = null;
        }
        if (challengeModalOverlay != null) {
            if (menuRoot != null) {
                menuRoot.getChildren().remove(challengeModalOverlay);
            }
            challengeModalOverlay = null;
        }
    }

    @FXML
    void showSingleplayerMenu(ActionEvent event) {
        showModePopover("single", navSingleplayer);
    }

    @FXML
    void showMultiplayerMenu(ActionEvent event) {
        showModePopover("multiplayer", navMultiplayer);
    }

    @FXML
    void showPartyMenu(ActionEvent event) {
        showModePopover("party", navParty);
    }

    private void showModePopover(String mode, Button trigger) {
        if (menuRoot == null || trigger == null || trigger.getScene() == null) {
            return;
        }
        if (modePopover != null && menuPopoverVisible() && mode.equals(modePopoverKey)) {
            positionModePopover(trigger);
            return;
        }
        hideModePopover();
        cancelModePopoverHide();

        VBox card = buildModePopover(mode);
        card.getStyleClass().add("mode-popover");
        card.setMinWidth(MODE_POPOVER_WIDTH);
        card.setPrefWidth(MODE_POPOVER_WIDTH);
        card.setMaxWidth(MODE_POPOVER_WIDTH);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        card.setOnMouseEntered(event -> cancelModePopoverHide());
        card.setOnMouseExited(event -> scheduleModePopoverHide());

        modePopover = card;
        modePopoverKey = mode;
        modePopoverTrigger = trigger;
        StackPane.setAlignment(card, Pos.TOP_LEFT);
        menuRoot.getChildren().add(card);

        Bounds target = modePopoverPosition(trigger);
        double finalX = target.getMinX();
        double finalY = target.getMinY();
        card.setOpacity(0);
        card.setTranslateX(finalX);
        card.setTranslateY(finalY - 16);

        FadeTransition fade = new FadeTransition(Duration.millis(160), card);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(Interpolator.EASE_OUT);
        TranslateTransition slide = new TranslateTransition(Duration.millis(200), card);
        slide.setFromY(finalY - 16);
        slide.setToY(finalY);
        slide.setInterpolator(Interpolator.EASE_OUT);
        modePopoverTransition = new ParallelTransition(fade, slide);
        modePopoverTransition.setOnFinished(event -> {
            if (modePopover == card) {
                card.setOpacity(1);
                card.setTranslateY(finalY);
            }
        });
        modePopoverTransition.play();
    }

    private boolean menuPopoverVisible() {
        return modePopover != null && modePopover.getParent() != null;
    }

    private void positionModePopover(Button trigger) {
        if (modePopover == null || trigger == null) {
            return;
        }
        Bounds target = modePopoverPosition(trigger);
        modePopover.setTranslateX(target.getMinX());
        modePopover.setTranslateY(target.getMinY());
    }

    private Bounds modePopoverPosition(Button trigger) {
        Bounds triggerBounds = trigger.localToScene(trigger.getBoundsInLocal());
        Bounds local = menuRoot.sceneToLocal(triggerBounds);
        double x = local.getMinX();
        double y = local.getMaxY() + 8;
        double maxX = Math.max(12, menuRoot.getWidth() - MODE_POPOVER_WIDTH - 12);
        x = Math.max(12, Math.min(x, maxX));
        double maxY = Math.max(62, menuRoot.getHeight() - 120);
        y = Math.min(y, maxY);
        return new javafx.geometry.BoundingBox(x, y, 0, 0);
    }

    private void scheduleModePopoverHide() {
        if (modePopoverHideTimer == null) {
            modePopoverHideTimer = new PauseTransition(Duration.millis(180));
            modePopoverHideTimer.setOnFinished(event -> hideModePopover());
        }
        modePopoverHideTimer.playFromStart();
    }

    private void cancelModePopoverHide() {
        if (modePopoverHideTimer != null) {
            modePopoverHideTimer.stop();
        }
    }

    private void hideModePopover() {
        cancelModePopoverHide();
        if (modePopoverTransition != null) {
            modePopoverTransition.stop();
            modePopoverTransition = null;
        }
        if (modePopover != null) {
            if (menuRoot != null) {
                menuRoot.getChildren().remove(modePopover);
            }
            modePopover = null;
        }
        modePopoverKey = null;
        modePopoverTrigger = null;
    }

    private VBox buildModePopover(String mode) {
        boolean lockedMenu = !"single".equals(mode);
        VBox card = new VBox(2);
        card.setPadding(new Insets(8));
        if (lockedMenu) {
            card.getStyleClass().add("mode-popover-locked");
        }

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("mode-popover-header");
        Label title = new Label(switch (mode) {
            case "multiplayer" -> "MULTIPLAYER";
            case "party" -> "PARTY";
            default -> "SINGLEPLAYER";
        });
        title.getStyleClass().add("mode-popover-title");
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        header.getChildren().addAll(title, headerSpacer);
        if (lockedMenu) {
            HBox lockPill = new HBox(4);
            lockPill.setAlignment(Pos.CENTER);
            lockPill.getStyleClass().add("mode-popover-lock-pill");
            FontIcon lockIcon = Icons.of(Feather.LOCK, 9);
            lockIcon.getStyleClass().add("mode-popover-lock-icon");
            Label lockLabel = new Label("LOCKED");
            lockLabel.getStyleClass().add("mode-popover-lock-text");
            lockPill.getChildren().addAll(lockIcon, lockLabel);
            header.getChildren().add(lockPill);
        }
        card.getChildren().add(header);

        switch (mode) {
            case "multiplayer" -> {
                addModeItem(card, modeIcon("/assets/icons/duel-mode.png"), "Duels", "1v1 head-to-head",
                        true, () -> lockedNotice("Duels"));
                addModeItem(card, modeIcon("/assets/icons/team-duel-mode.png"), "Team Duels",
                        "2v2 squad battles", true, () -> lockedNotice("Team Duels"));
            }
            case "party" -> {
                addModeItem(card, modeIcon("/assets/icons/party-room.png"), "Private Party",
                        "Host a private room", true, () -> lockedNotice("Private Party"));
                addModeItem(card, modeIcon("/assets/icons/join-code.png"), "Join with Code",
                        "Enter a room code", true, () -> lockedNotice("Join with Code"));
            }
            default -> {
                if (Session.signedIn()) {
                    updateDailyChallengeCard();
                }
                String dailySubtitle = challengeState.available()
                        ? "New challenge every day"
                        : "Unlocks in " + hoursPhrase(
                                challengeState.hoursUntilReset(LocalDateTime.now()));
                addModeItem(card, modeIcon("/assets/icons/daily-challenge.png"), "Daily Games",
                        dailySubtitle, false, () -> {
                            hideModePopover();
                            onDailyChallengeClicked();
                        });
                addModeItem(card, modeIcon("/assets/icons/movie-mode.png"), "Movie Mode",
                        "Guess from iconic films", false, () -> {
                            hideModePopover();
                            Navigator.clear("movie");
                            Navigator.go("movie");
                        });
                addModeItem(card, modeIcon("/assets/icons/song-mode.png"), "Song Mode",
                        "Name that tune", false, () -> {
                            hideModePopover();
                            Navigator.clear("song");
                            Navigator.go("song");
                        });
                addModeItem(card, modeIcon("/assets/icons/celebrity-mode.png"), "Celebrity",
                        "Guess the star", false, () -> {
                            hideModePopover();
                            Navigator.clear("celebrity");
                            Navigator.go("celebrity");
                        });
            }
        }
        return card;
    }

    private void addModeItem(VBox card, Feather icon, String title, String subtitle,
                             boolean locked, Runnable action) {
        FontIcon glyph = Icons.of(icon, 16);
        glyph.getStyleClass().add("mode-popover-item-icon");
        if (locked) {
            glyph.getStyleClass().add("mode-popover-item-icon-locked");
        }
        addModeItem(card, glyph, title, subtitle, locked, action);
    }

    private StackPane modeIcon(String resource) {
        URL url = getClass().getResource(resource);
        ImageView view = new ImageView(url == null ? null : new Image(url.toExternalForm(), 56, 56, true, true));
        view.setFitWidth(56);
        view.setFitHeight(56);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        Rectangle clip = new Rectangle(56, 56);
        clip.setArcWidth(14);
        clip.setArcHeight(14);
        view.setClip(clip);
        StackPane holder = new StackPane(view);
        holder.setMinSize(56, 56);
        holder.setPrefSize(56, 56);
        holder.setMaxSize(56, 56);
        holder.getStyleClass().add("mode-popover-duel-icon");
        return holder;
    }

    private void addModeItem(VBox card, Node graphic, String title, String subtitle,
                             boolean locked, Runnable action) {
        boolean duel = graphic.getStyleClass().contains("mode-popover-duel-icon");
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("mode-popover-item-title");
        Label subLabel = new Label(subtitle);
        subLabel.getStyleClass().add("mode-popover-item-sub");
        VBox text = new VBox(1, titleLabel, subLabel);
        text.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox box = new HBox(12, graphic, text, spacer);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPrefWidth(264);
        if (duel) {
            box.setPrefHeight(68);
        }
        if (locked) {
            FontIcon lock = Icons.of(Feather.LOCK, 12);
            lock.getStyleClass().add("mode-popover-item-lock");
            box.getChildren().add(lock);
        }

        Button item = new Button();
        item.setGraphic(box);
        item.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setMaxWidth(Double.MAX_VALUE);
        item.getStyleClass().add("mode-popover-item");
        if (locked) {
            item.getStyleClass().add("mode-popover-item-locked");
        }
        if (duel) {
            item.getStyleClass().add("mode-popover-item-duel");
        }
        item.setOnAction(event -> action.run());
        card.getChildren().add(item);
    }

    private void lockedNotice(String name) {
        hideModePopover();
        info(name + " is coming soon.");
    }

    @FXML
    void goToGameSelection(ActionEvent event) {
        hideModePopover();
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

    @FXML
    void viewProfile(ActionEvent event) {
        if (!Session.signedIn()) {
            Navigator.clear("login");
            Navigator.go("login");
            return;
        }
        updateAccountChip();
        showAccountPopover();
    }

    @FXML
    void viewSetting(ActionEvent event) {
        User user = Session.user();
        if (user == null) {
            info("Sign in to manage account settings.");
            return;
        }
        SettingsDialog.show();
    }

    private ParallelTransition accountPopoverTransition;

    private void showAccountPopover() {
        if (accountPopover.isShowing()) {
            return;
        }
        User user = Session.user();
        if (user == null) {
            return;
        }
        // The chip may be stale after an edit made from the profile modal.
        updateAccountChip();

        VBox content = AccountMenuPopover.build(new AccountMenuPopover.Actions() {
            @Override
            public void openProfile() {
                hideAccountPopover();
                ProfileViewDialog.show();
            }

            @Override
            public void openSettings() {
                hideAccountPopover();
                SettingsDialog.show();
            }

            @Override
            public void openAccount() {
                hideAccountPopover();
                ProfileDialog.show();
            }

            @Override
            public void signOut() {
                hideAccountPopover();
                AuthLogout.run();
                Navigator.clear("menu");
                Navigator.clear("cards");
                Navigator.clear("movie");
                Navigator.clear("song");
                Navigator.clear("celebrity");
                Navigator.go("login");
            }

            @Override
            public void comingSoon(String label) {
                hideAccountPopover();
                info(label + " is coming soon.");
            }
        });
        content.getStyleClass().add("account-popover");
        content.setPrefWidth(ACCOUNT_POPOVER_WIDTH);
        Region cardBg = new Region();
        cardBg.getStyleClass().add("account-popover-bg");
        cardBg.setMouseTransparent(true);
        StackPane shell = new StackPane(cardBg, content);
        shell.setPadding(new Insets(12));
        shell.getStylesheets().setAll(MainMenuController.class
                .getResource("/fxml/MainApp/AppTheme.css").toExternalForm());
        // The popover is its own window, so it does not inherit the theme
        // tokens from the main scene; apply the current palette to it.
        PlayerTheme.apply(shell);

        accountPopover.getContent().setAll(shell);
        shell.setOpacity(0);
        shell.setTranslateY(-28);
        accountPopoverRoot = shell;
        shell.hoverProperty().addListener((obs, wasHovered, hovered) -> {
            if (hovered) {
                cancelAccountHide();
            } else {
                scheduleAccountHide();
            }
        });
        Bounds bounds = btnAccount.localToScreen(btnAccount.getBoundsInLocal());
        if (bounds != null) {
            accountPopover.show(btnAccount, bounds.getMaxX() - ACCOUNT_POPOVER_WIDTH - 12,
                    bounds.getMaxY() + 8 - 12);
            // The popup's own scene root also picks up the .root background;
            // keep it transparent so only the rounded card is visible.
            if (shell.getScene() != null) {
                shell.getScene().setFill(javafx.scene.paint.Color.TRANSPARENT);
                Node popupRoot = shell.getScene().getRoot();
                String style = popupRoot.getStyle() == null ? "" : popupRoot.getStyle();
                popupRoot.setStyle(style + " -fx-background-color: transparent;");
            }
            FadeTransition fade = new FadeTransition(Duration.millis(180), shell);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            TranslateTransition slide = new TranslateTransition(Duration.millis(230), shell);
            slide.setFromY(-28);
            slide.setToY(0);
            slide.setInterpolator(Interpolator.EASE_OUT);
            accountPopoverTransition = new ParallelTransition(fade, slide);
            accountPopoverTransition.setOnFinished(event -> {
                if (accountPopover.isShowing()) {
                    shell.setOpacity(1);
                    shell.setTranslateY(0);
                }
            });
            accountPopoverTransition.play();
        }
    }

    private void scheduleAccountHide() {
        if (accountHideTimer == null) {
            accountHideTimer = new PauseTransition(Duration.millis(160));
            accountHideTimer.setOnFinished(event -> {
                if ((btnAccount != null && btnAccount.isHover())
                        || (accountPopoverRoot != null && accountPopoverRoot.isHover())) {
                    return;
                }
                if (accountPopover.isShowing()) {
                    hideAccountPopover();
                }
            });
        }
        accountHideTimer.playFromStart();
    }

    private void cancelAccountHide() {
        if (accountHideTimer != null) {
            accountHideTimer.stop();
        }
    }

    private void hideAccountPopover() {
        cancelAccountHide();
        accountPopoverRoot = null;
        if (accountPopoverTransition != null) {
            accountPopoverTransition.stop();
            accountPopoverTransition = null;
        }
        accountPopover.hide();
    }

    @FXML
    void viewNotifications(ActionEvent event) {
        if (!Session.signedIn()) {
            Navigator.clear("login");
            Navigator.go("login");
            return;
        }
        showNotificationPopover();
    }

    /** Opens the notification popover (hover/click); never toggles it closed. */
    private void showNotificationPopover() {
        if (!Session.signedIn() || btnNotifications == null
                || notificationPopover == null || notificationPopover.isShowing()) {
            return;
        }
        String error = notificationPopover.show(btnNotifications, this::updateNotificationDot);
        if (error != null) {
            info("Could not open notifications: " + error);
            return;
        }
        Node content = notificationPopover.content();
        if (content != null) {
            notificationPopoverRoot = content;
            content.hoverProperty().addListener((obs, wasHovered, hovered) -> {
                if (hovered) {
                    cancelNotificationHide();
                } else {
                    scheduleNotificationHide();
                }
            });
        }
    }

    private void scheduleNotificationHide() {
        if (notificationHideTimer == null) {
            notificationHideTimer = new PauseTransition(Duration.millis(160));
            notificationHideTimer.setOnFinished(event -> {
                if ((btnNotifications != null && btnNotifications.isHover())
                        || (notificationPopoverRoot != null
                        && notificationPopoverRoot.isHover())) {
                    return;
                }
                notificationPopoverRoot = null;
                if (notificationPopover != null) {
                    notificationPopover.hide();
                }
            });
        }
        notificationHideTimer.playFromStart();
    }

    private void cancelNotificationHide() {
        if (notificationHideTimer != null) {
            notificationHideTimer.stop();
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

    private static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }

    private final Popup accountPopover = new Popup();
    private NotificationPopover notificationPopover;

    {
        accountPopover.setAutoHide(true);
        accountPopover.setAutoFix(true);
        accountPopover.setHideOnEscape(true);
    }
}
