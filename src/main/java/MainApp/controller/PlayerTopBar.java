package MainApp.controller;

import MainApp.dao.DailyChallengeDao;
import MainApp.dao.GCoinDao;
import MainApp.model.User;
import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.GCoin;
import MainApp.util.Icons;
import MainApp.util.Levels;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.NotificationPopover;
import MainApp.util.PlayerNotifications;
import MainApp.util.PlayerTheme;
import MainApp.util.Session;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

import java.net.URL;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Shared behaviour for the landing top bar that is also shown on the Menu
 * Cards page and both lobby pages: mode menus, hover account/notification
 * popovers, settings and the home button.
 */
public final class PlayerTopBar {

    /** FXML-injected nodes of the shared header. Optional nodes may be null. */
    public record Parts(ImageView brandLogo,
                        Button navSingleplayer,
                        Button navMultiplayer,
                        Button navParty,
                        Button accountButton,
                        StackPane accountAvatar,
                        Label accountName,
                        Label accountLevel,
                        ImageView coinIcon,
                        Label coinBalance,
                        Button notificationsButton,
                        Circle notificationDot,
                        Button settingsButton,
                        Button homeButton) {
    }

    private static final double MODE_POPOVER_WIDTH = 300;
    private static final double ACCOUNT_POPOVER_WIDTH = 264;

    private final Parent pageRoot;
    private final Parts parts;
    private final Runnable onHome;

    private VBox modePopover;
    private Button modePopoverTrigger;
    private String modePopoverKey;
    private ParallelTransition modePopoverTransition;
    private PauseTransition modePopoverHideTimer;
    private Pane modePopoverHost;

    private PauseTransition notificationHideTimer;
    private PauseTransition accountHideTimer;
    private Node notificationPopoverRoot;
    private Node accountPopoverRoot;
    private ParallelTransition accountPopoverTransition;

    private StackPane challengeModalOverlay;
    private ParallelTransition challengeModalTransition;

    private final Popup accountPopover = new Popup();
    private final NotificationPopover notificationPopover;

    private PlayerTopBar(Parent pageRoot, Parts parts, Runnable onHome) {
        this.pageRoot = pageRoot;
        this.parts = parts;
        this.onHome = onHome;
        this.notificationPopover = new NotificationPopover(pageRoot);
    }

    /** Wires the shared landing top bar and refreshes it from the session. */
    public static PlayerTopBar install(Parent pageRoot, Parts parts, Runnable onHome) {
        PlayerTopBar bar = new PlayerTopBar(pageRoot, parts, onHome);
        bar.setUp();
        return bar;
    }

    private void setUp() {
        accountPopover.setAutoHide(true);
        accountPopover.setAutoFix(true);
        accountPopover.setHideOnEscape(true);

        Branding.install(parts.brandLogo());

        setUpModeTrigger(parts.navSingleplayer(), "single");
        setUpModeTrigger(parts.navMultiplayer(), "multiplayer");
        setUpModeTrigger(parts.navParty(), "party");
        if (pageRoot != null) {
            pageRoot.layoutBoundsProperty().addListener((obs, old, value) ->
                    positionModePopover(modePopoverTrigger));
        }

        Button account = parts.accountButton();
        if (account != null) {
            account.setOnAction(event -> {
                if (!Session.signedIn()) {
                    hideAccountPopover();
                    Navigator.clear("login");
                    Navigator.go("login");
                    return;
                }
                updateAccountChip();
                showAccountPopover();
            });
            account.hoverProperty().addListener((obs, wasHovered, hovered) -> {
                if (hovered) {
                    cancelAccountHide();
                    showAccountPopover();
                } else {
                    scheduleAccountHide();
                }
            });
        }

        Button notifications = parts.notificationsButton();
        if (notifications != null) {
            notifications.setOnAction(event -> {
                if (!Session.signedIn()) {
                    hideNotificationPopover();
                    Navigator.clear("login");
                    Navigator.go("login");
                    return;
                }
                showNotificationPopover();
            });
            notifications.hoverProperty().addListener((obs, wasHovered, hovered) -> {
                if (hovered) {
                    cancelNotificationHide();
                    showNotificationPopover();
                } else {
                    scheduleNotificationHide();
                }
            });
        }

        Button settings = parts.settingsButton();
        if (settings != null) {
            settings.setOnAction(event -> {
                hideTransientPopovers();
                if (!Session.signedIn()) {
                    info("Sign in to manage account settings.");
                    return;
                }
                SettingsDialog.show();
            });
        }

        Button home = parts.homeButton();
        if (home != null) {
            home.setOnAction(event -> {
                hideTransientPopovers();
                if (onHome != null) {
                    onHome.run();
                } else {
                    Navigator.go("menu");
                }
            });
        }

        refresh();
    }

    private void setUpModeTrigger(Button trigger, String mode) {
        if (trigger == null) {
            return;
        }
        boolean locked = !"single".equals(mode);
        FontIcon icon = Icons.of(locked ? Feather.LOCK : Feather.CHEVRON_DOWN,
                locked ? 13 : 15);
        trigger.setGraphic(icon);
        trigger.setContentDisplay(ContentDisplay.RIGHT);
        trigger.setGraphicTextGap(5);
        if (locked && !trigger.getStyleClass().contains("menu-nav-locked")) {
            trigger.getStyleClass().add("menu-nav-locked");
        }
        trigger.setOnMouseEntered(event -> {
            cancelModePopoverHide();
            showModePopover(mode, trigger);
        });
        trigger.setOnMouseExited(event -> scheduleModePopoverHide());
        trigger.setOnAction(event -> {
            cancelModePopoverHide();
            showModePopover(mode, trigger);
        });
    }

    /** Refreshes account chip, notification visibility and unread dot from the session. */
    public void refresh() {
        updateAccountChip();
        boolean signedIn = Session.signedIn();
        Button notifications = parts.notificationsButton();
        if (notifications != null) {
            notifications.setVisible(signedIn);
            notifications.setManaged(signedIn);
        }
        Button settings = parts.settingsButton();
        if (settings != null) {
            settings.setVisible(signedIn);
            settings.setManaged(signedIn);
        }
        updateNotificationDot();
    }

    /** Refreshes the bar whenever its page becomes visible again. */
    public void onPageShown() {
        refresh();
    }

    /** Closes every transient popover before the page is hidden or swapped. */
    public void onPageHidden() {
        hideTransientPopovers();
    }

    /** Releases popup windows and timers when the page is disposed. */
    public void dispose() {
        onPageHidden();
    }

    /** Closes every menu, popover and overlay opened from the top bar. */
    private void hideTransientPopovers() {
        hideModePopover();
        hideAccountPopover();
        hideNotificationPopover();
        hideDailyChallengeModal();
    }

    private void updateAccountChip() {
        updateCoinChip(Session.user());
        Label name = parts.accountName();
        Label level = parts.accountLevel();
        StackPane avatar = parts.accountAvatar();
        if (name == null || level == null || avatar == null) {
            return;
        }
        User user = Session.user();
        if (user == null) {
            name.setText("Account");
            level.setText("Sign in");
            avatar.getChildren().clear();
            return;
        }
        int currentLevel = Levels.levelFor(user.totalExp());
        name.setText(user.username());
        level.setText("Level " + currentLevel);
        level.setVisible(true);
        level.setManaged(true);
        avatar.getChildren().clear();
        AvatarPicker.fillAccountAvatar(avatar, user.id(), user.username(),
                "menu-account-avatar-letter", 38, currentLevel);
    }

    /** Refreshes the top-bar G-Coin chip (icon + wallet amount, no text label). */
    private void updateCoinChip(User user) {
        ImageView icon = parts.coinIcon();
        if (icon != null) {
            icon.setImage(GCoin.image());
            Node chip = icon.getParent();
            if (chip != null && !chip.getProperties().containsKey("coinTooltip")) {
                chip.getProperties().put("coinTooltip", Boolean.TRUE);
                Tooltip.install(chip, new Tooltip("G-Coin"));
            }
        }
        Label balance = parts.coinBalance();
        if (balance == null) {
            return;
        }
        int amount = 0;
        if (user != null) {
            try {
                amount = GCoinDao.balance(user.id());
            } catch (Exception ignored) {
                // Keep the chip usable if the database is unavailable.
            }
        }
        balance.setText(GCoin.format(amount));
    }

    private void updateNotificationDot() {
        Circle dot = parts.notificationDot();
        if (dot == null) {
            return;
        }
        try {
            dot.setVisible(PlayerNotifications.hasUnread());
        } catch (Exception e) {
            dot.setVisible(false);
        }
    }

    // ------------------------------------------------------------ mode menu

    private void showModePopover(String mode, Button trigger) {
        if (pageRoot == null || trigger == null || trigger.getScene() == null) {
            return;
        }
        if (modePopover != null && modePopover.getParent() != null
                && mode.equals(modePopoverKey)) {
            positionModePopover(trigger);
            return;
        }
        hideModePopover();
        cancelModePopoverHide();

        Pane host = overlayHost();
        if (host == null) {
            return;
        }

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
        modePopoverHost = host;
        StackPane.setAlignment(card, Pos.TOP_LEFT);
        host.getChildren().add(card);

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

    private Pane overlayHost() {
        if (pageRoot != null && pageRoot.getScene() != null) {
            Parent root = pageRoot.getScene().getRoot();
            if (root instanceof Pane pane) {
                return pane;
            }
        }
        return pageRoot instanceof Pane pane ? pane : null;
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
        Pane host = overlayHost();
        if (host == null || trigger == null) {
            return new BoundingBox(12, 12, 0, 0);
        }
        Bounds triggerBounds = trigger.localToScene(trigger.getBoundsInLocal());
        Bounds local = host.sceneToLocal(triggerBounds);
        double x = local.getMinX();
        double y = local.getMaxY() + 8;
        double maxX = Math.max(12, host.getWidth() - MODE_POPOVER_WIDTH - 12);
        x = Math.max(12, Math.min(x, maxX));
        double maxY = Math.max(62, host.getHeight() - 120);
        y = Math.min(y, maxY);
        return new BoundingBox(x, y, 0, 0);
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
            if (modePopoverHost != null) {
                modePopoverHost.getChildren().remove(modePopover);
            }
            modePopover = null;
        }
        modePopoverHost = null;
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
                addModeItem(card, modeIcon("/assets/icons/duel-mode.png"), "Duels",
                        "1v1 head-to-head", true, () -> lockedNotice("Duels"));
                addModeItem(card, modeIcon("/assets/icons/team-duel-mode.png"),
                        "Team Duels", "2v2 squad battles", true,
                        () -> lockedNotice("Team Duels"));
            }
            case "party" -> {
                addModeItem(card, modeIcon("/assets/icons/party-room.png"),
                        "Private Party", "Host a private room", true,
                        () -> lockedNotice("Private Party"));
                addModeItem(card, modeIcon("/assets/icons/join-code.png"),
                        "Join with Code", "Enter a room code", true,
                        () -> lockedNotice("Join with Code"));
            }
            default -> {
                DailyChallengeDao.State daily = loadDailyChallengeState();
                String dailySubtitle = daily.available()
                        ? "Movie + Song + Celebrity"
                        : Session.signedIn()
                                ? "Unlocks in " + hoursPhrase(daily.hoursUntilReset(LocalDateTime.now()))
                                : "Sign in to play";
                addModeItem(card, modeIcon("/assets/icons/daily-challenge.png"),
                        "Daily Games", dailySubtitle, false, () -> {
                            hideModePopover();
                            openDailyChallenge();
                        });
                addModeItem(card, modeIcon("/assets/icons/movie-mode.png"),
                        "Movie Mode", "Guess from iconic films", false, () -> {
                            hideModePopover();
                            Navigator.clear("movie");
                            Navigator.go("movie");
                        });
                addModeItem(card, modeIcon("/assets/icons/song-mode.png"),
                        "Song Mode", "Name that tune", false, () -> {
                            hideModePopover();
                            Navigator.clear("song");
                            Navigator.go("song");
                        });
                addModeItem(card, modeIcon("/assets/icons/celebrity-mode.png"),
                        "Celebrity", "Guess the star", false, () -> {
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
        URL url = PlayerTopBar.class.getResource(resource);
        ImageView view = new ImageView(url == null ? null
                : new Image(url.toExternalForm(), 56, 56, true, true));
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

    // ------------------------------------------------------- daily challenge

    private static DailyChallengeDao.State loadDailyChallengeState() {
        if (!Session.signedIn()) {
            return new DailyChallengeDao.State(DailyChallengeDao.currentChallengeDay(),
                    false, DailyChallengeDao.nextReset(LocalDateTime.now()));
        }
        try {
            return DailyChallengeDao.load(Session.userId());
        } catch (Exception e) {
            return new DailyChallengeDao.State(DailyChallengeDao.currentChallengeDay(),
                    false, DailyChallengeDao.nextReset(LocalDateTime.now()));
        }
    }

    private static String hoursPhrase(long hours) {
        return hours + (hours == 1 ? " hr" : " hrs");
    }

    /**
     * Daily Challenge entry point shared by every page with the top bar:
     * checks availability, shows the confirmation modal and starts the match.
     */
    public void openDailyChallenge() {
        if (!(pageRoot instanceof Pane host)) {
            return;
        }
        hideModePopover();
        if (!Session.signedIn()) {
            info("Sign in to play the Daily Challenge.");
            return;
        }
        DailyChallengeDao.State state;
        try {
            state = DailyChallengeDao.load(Session.userId());
        } catch (Exception e) {
            info("Could not check today's Daily Challenge. Please try again.");
            return;
        }
        if (!state.available()) {
            info("Daily Challenge complete. Unlocks in "
                    + hoursPhrase(state.hoursUntilReset(LocalDateTime.now())) + ".");
            return;
        }

        hideTransientPopovers();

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
        Label body = new Label("You'll play today's Movie, Song and Celebrity "
                + "challenge rounds. Complete every round to finish the Daily Challenge.");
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
            startDailyChallenge();
        });
        HBox actions = new HBox(10, cancel, start);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox.setMargin(actions, new Insets(8, 0, 0, 0));

        card.getChildren().addAll(kicker, title, body, reset, actions);
        overlay.getChildren().add(card);
        challengeModalOverlay = overlay;
        host.getChildren().add(overlay);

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

    private void startDailyChallenge() {
        try {
            DailyChallengeDao.State state = DailyChallengeDao.load(Session.userId());
            if (!state.available()) {
                return;
            }
        } catch (Exception e) {
            info(e.getMessage() == null
                    ? "Could not start the Daily Challenge. Please try again."
                    : e.getMessage());
            return;
        }
        Navigator.showFlowerLoader("Preparing Daily Challenge…");
        GameHost.startDailyChallengeAsync(
                Navigator::hideFlowerLoader,
                error -> {
                    Navigator.hideFlowerLoader();
                    info(error.getMessage() == null
                            ? "Could not start the Daily Challenge. Please try again."
                            : error.getMessage());
                });
    }

    private void hideDailyChallengeModal() {
        if (challengeModalTransition != null) {
            challengeModalTransition.stop();
            challengeModalTransition = null;
        }
        if (challengeModalOverlay != null) {
            if (pageRoot instanceof Pane host) {
                host.getChildren().remove(challengeModalOverlay);
            }
            challengeModalOverlay = null;
        }
    }

    // ------------------------------------------------------- account popover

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
        URL theme = PlayerTopBar.class.getResource("/fxml/MainApp/AppTheme.css");
        if (theme != null) {
            shell.getStylesheets().setAll(theme.toExternalForm());
        }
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
        Button anchor = parts.accountButton();
        if (anchor == null) {
            return;
        }
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds != null) {
            accountPopover.show(anchor, bounds.getMaxX() - ACCOUNT_POPOVER_WIDTH - 12,
                    bounds.getMaxY() + 8 - 12);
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
                Button anchor = parts.accountButton();
                if ((anchor != null && anchor.isHover())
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
        accountPopover.getContent().clear();
    }

    // -------------------------------------------------- notification popover

    private void showNotificationPopover() {
        if (!Session.signedIn() || parts.notificationsButton() == null
                || notificationPopover.isShowing()) {
            return;
        }
        String error = notificationPopover.show(parts.notificationsButton(),
                this::updateNotificationDot);
        if (error != null) {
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
                Button anchor = parts.notificationsButton();
                if ((anchor != null && anchor.isHover())
                        || (notificationPopoverRoot != null
                        && notificationPopoverRoot.isHover())) {
                    return;
                }
                hideNotificationPopover();
            });
        }
        notificationHideTimer.playFromStart();
    }

    private void cancelNotificationHide() {
        if (notificationHideTimer != null) {
            notificationHideTimer.stop();
        }
    }

    private void hideNotificationPopover() {
        cancelNotificationHide();
        notificationPopoverRoot = null;
        notificationPopover.hide();
    }

    private static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setHeaderText(null);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }
}
