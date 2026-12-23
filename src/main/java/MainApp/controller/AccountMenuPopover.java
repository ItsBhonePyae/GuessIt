package MainApp.controller;

import MainApp.util.Icons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/**
 * The account hover menu, shared by the landing page and every player page so
 * the popover looks and behaves the same everywhere.
 */
public final class AccountMenuPopover {

    /** What the menu entries do; each page decides how they are handled. */
    public interface Actions {
        void openProfile();

        void openSettings();

        void openAccount();

        void signOut();

        /** Reports an entry that is not wired up yet. */
        void comingSoon(String label);
    }

    private AccountMenuPopover() {
    }

    /** Builds the menu list (no popover shell); callers place it in their popup. */
    public static VBox build(Actions actions) {
        VBox menu = new VBox(1);
        menu.getStyleClass().add("profile-menu");
        menu.getChildren().addAll(
                item("PROFILE", null, false, actions::openProfile),
                item("ANALYTICS", badge("NEW"), false, () -> actions.comingSoon("Analytics")),
                item("ACHIEVEMENTS", null, false, () -> actions.comingSoon("Achievements")),
                separator(),
                item("SETTINGS", icon(Feather.SETTINGS), false, actions::openSettings),
                item("ACCOUNT", null, false, actions::openAccount),
                separator(),
                item("SIGN OUT", null, true, actions::signOut));
        return menu;
    }

    private static Button item(String text, Node graphic, boolean danger, Runnable action) {
        Button item = new Button(text);
        item.getStyleClass().add("profile-menu-item");
        if (danger) {
            item.getStyleClass().add("profile-menu-signout");
        }
        item.setMaxWidth(Double.MAX_VALUE);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setFocusTraversable(false);
        if (graphic != null) {
            item.setGraphic(graphic);
            item.setContentDisplay(ContentDisplay.RIGHT);
            item.setGraphicTextGap(8);
        }
        item.setOnAction(event -> action.run());
        return item;
    }

    private static Label badge(String text) {
        Label badge = new Label(text);
        badge.getStyleClass().add("profile-menu-badge");
        return badge;
    }

    private static Node icon(Feather glyph) {
        Node icon = Icons.of(glyph, 12);
        icon.getStyleClass().add("profile-menu-icon");
        return icon;
    }

    private static Region separator() {
        Region line = new Region();
        line.getStyleClass().add("profile-menu-separator");
        line.setMaxWidth(Double.MAX_VALUE);
        VBox.setMargin(line, new Insets(5, 4, 5, 4));
        return line;
    }
}
