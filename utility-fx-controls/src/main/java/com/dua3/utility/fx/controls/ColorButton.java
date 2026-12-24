package com.dua3.utility.fx.controls;

import com.dua3.utility.data.Color;
import com.dua3.utility.fx.FxUtil;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

/**
 * A customized ColorPicker that displays a graphic with a bar underneath that shows the selected color.
 */
public final class ColorButton extends ColorPicker {

    /**
     * Create a new ColorButton.
     * @param graphic the graphic to display
     * @param tooltipText the tooltip text
     * @param defaultColor the default color
     */
    public ColorButton(Node graphic, String tooltipText, Color defaultColor) {
        super(FxUtil.convert(defaultColor));

        setTooltip(new Tooltip(tooltipText));
        setAccessibleText(tooltipText);
        setStyle("-fx-color-label-visible: false;");

        Rectangle colorBar = new Rectangle(16, 3);
        colorBar.fillProperty().bind(valueProperty());

        VBox box = new VBox(1, graphic, colorBar);
        box.setAlignment(javafx.geometry.Pos.CENTER);
        box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        box.setMouseTransparent(true);

        Runnable installCustomGraphic = () -> {
            if (getScene() == null) {
                return;
            }
            applyCss();

            Node pickerColor = lookup(".picker-color");
            if (pickerColor != null) {
                pickerColor.setVisible(false);
                pickerColor.setManaged(false);
            }

            if (lookup(".color-picker-label") instanceof javafx.scene.control.Label label) {
                label.setGraphic(box);
                label.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
                label.setAlignment(javafx.geometry.Pos.CENTER);
            }
        };

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                Platform.runLater(installCustomGraphic);
            }
        });
        skinProperty().addListener((obs, oldSkin, newSkin) ->
                Platform.runLater(installCustomGraphic));
    }
}
