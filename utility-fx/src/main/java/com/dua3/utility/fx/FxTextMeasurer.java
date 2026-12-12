package com.dua3.utility.fx;

import com.dua3.utility.math.geometry.Rectangle2f;
import com.dua3.utility.text.Font;
import com.dua3.utility.text.TextMeasurer;
import javafx.geometry.Bounds;
import javafx.scene.text.Text;

final class FxTextMeasurer implements TextMeasurer {
    private final Font font;
    private final javafx.scene.text.Font fxFont;
    private final Text text;

    FxTextMeasurer(Font font, javafx.scene.text.Font fxFont) {
        this.font = font;
        this.fxFont = fxFont;
        this.text = new Text();
        text.setFont(fxFont);
    }

    @Override
    public Rectangle2f measureText(String s) {
        text.setText(s);
        Bounds bounds = text.getBoundsInLocal();
        return Rectangle2f.of((float) bounds.getMinX(), (float) bounds.getMinY(), (float) bounds.getWidth(), (float) bounds.getHeight());
    }

    @Override
    public Font getFont() {
        return font;
    }

    public javafx.scene.text.Font getFxFont() {
        return fxFont;
    }
}
