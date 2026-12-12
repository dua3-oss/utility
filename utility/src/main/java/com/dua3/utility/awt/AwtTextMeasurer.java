package com.dua3.utility.awt;

import com.dua3.utility.math.geometry.Rectangle2f;
import com.dua3.utility.text.Font;
import com.dua3.utility.text.TextMeasurer;

import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;

final class AwtTextMeasurer implements TextMeasurer {
    private final Font font;
    private final java.awt.Font awtFont;
    private final FontRenderContext frc;

    AwtTextMeasurer(Font font, java.awt.Font awtFont) {
        this.font = font;
        this.awtFont = awtFont;
        frc = new FontRenderContext(awtFont.getTransform(), false, true);
    }

    @Override
    public Rectangle2f measureText(String s) {
        Rectangle2D r = awtFont.getStringBounds(s, frc);
        return new Rectangle2f((float) r.getX(), (float) r.getY(), (float) r.getWidth(), (float) r.getHeight());
    }

    @Override
    public Font getFont() {
        return font;
    }

    public java.awt.Font getAwtFont() {
        return awtFont;
    }
}
