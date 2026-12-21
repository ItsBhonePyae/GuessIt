package MainApp.util;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.util.List;

/**
 * Slides a player rail between its full width and an icon-only strip, the
 * same in-and-out behaviour as the admin console sidebar.
 */
public final class CollapsibleRail {

    private static final double EXPANDED = 244;
    private static final double COLLAPSED = 84;
    private static final Duration SLIDE = Duration.millis(200);

    private CollapsibleRail() {
    }

    /**
     * @param rail        the sidebar container
     * @param toggle      chevron button that opens/closes the rail
     * @param fading      nodes whose captions fade out while collapsing
     * @param iconButtons entries that keep only their glyph when collapsed
     */
    public static void install(VBox rail, Button toggle, List<Node> fading,
                               List<Button> iconButtons) {
        if (rail == null) {
            return;
        }
        DoubleProperty progress = new SimpleDoubleProperty(0);
        boolean[] collapsed = {false};

        // The rail may be narrower than the captions while they fade, so
        // clip the overflow instead of letting it push the layout.
        rail.setMinWidth(0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(rail.widthProperty());
        clip.heightProperty().bind(rail.heightProperty());
        rail.setClip(clip);

        progress.addListener((observable, before, after) -> {
            double amount = after.doubleValue();
            rail.setPrefWidth(EXPANDED + (COLLAPSED - EXPANDED) * amount);
            for (Node node : fading) {
                if (node == null) {
                    continue;
                }
                node.setOpacity(1 - amount);
                if (amount < 0.999) {
                    node.setVisible(true);
                    node.setManaged(true);
                }
            }
            for (Button button : iconButtons) {
                if (button == null) {
                    continue;
                }
                if (amount >= 0.999) {
                    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                    button.setTooltip(new Tooltip(button.getText()));
                } else if (amount <= 0.001) {
                    button.setContentDisplay(ContentDisplay.LEFT);
                    button.setTooltip(null);
                }
            }
        });

        if (toggle == null) {
            return;
        }
        toggle.setGraphic(Icons.of(Feather.CHEVRON_LEFT, 16));
        toggle.setTooltip(new Tooltip("Collapse sidebar"));
        toggle.setOnAction(event -> {
            boolean collapse = !collapsed[0];
            collapsed[0] = collapse;
            toggle.setGraphic(Icons.of(collapse ? Feather.CHEVRON_RIGHT : Feather.CHEVRON_LEFT, 16));
            toggle.setTooltip(new Tooltip(collapse ? "Expand sidebar" : "Collapse sidebar"));
            if (!collapse) {
                for (Node node : fading) {
                    if (node != null) {
                        node.setVisible(true);
                        node.setManaged(true);
                    }
                }
                for (Button button : iconButtons) {
                    if (button != null) {
                        button.setContentDisplay(ContentDisplay.LEFT);
                    }
                }
            }
            Timeline animation = new Timeline(new KeyFrame(SLIDE,
                    new KeyValue(progress, collapse ? 1 : 0, Interpolator.EASE_BOTH)));
            animation.setOnFinished(finished -> {
                if (collapse) {
                    for (Node node : fading) {
                        if (node != null) {
                            node.setVisible(false);
                            node.setManaged(false);
                        }
                    }
                }
            });
            animation.play();
        });
    }
}
