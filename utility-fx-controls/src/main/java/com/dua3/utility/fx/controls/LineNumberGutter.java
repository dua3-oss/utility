package com.dua3.utility.fx.controls;

import com.dua3.utility.fx.FxFontUtil;
import com.dua3.utility.fx.FxUtil;
import com.dua3.utility.text.Font;
import com.dua3.utility.text.RichText;
import com.dua3.utility.ui.VisualLine;
import javafx.geometry.Bounds;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Displays a logical line number beside the first visual row of each visible line.
 */
final class LineNumberGutter extends Pane {
    private static final double PADDING = 8.0;
    private static final FxFontUtil FONT_UTIL = FxFontUtil.getInstance();

    private final Rectangle viewportClip = new Rectangle();
    private @Nullable RichText document;
    private @Nullable Font font;
    private double digitWidth;
    private int[] lineStarts = {0};
    private List<VisualLine> visualLines = List.of();
    private List<VisualLine> numberedLines = List.of();

    LineNumberGutter() {
        getStyleClass().add("line-number-gutter");
        setMouseTransparent(true);
        setMinSize(USE_PREF_SIZE, 0.0);
        setMaxWidth(USE_PREF_SIZE);
        setClip(viewportClip);
    }

    void prepare(RichText text, Font textFont) {
        if (document != text) {
            document = text;
            lineStarts = IntStream.concat(IntStream.of(0), IntStream.range(0, text.length())
                    .filter(index -> text.charAt(index) == '\n')
                    .map(index -> index + 1)).toArray();
            visualLines = List.of();
            numberedLines = List.of();
        }
        if (font == null || !font.getFontData().equals(textFont.getFontData())) {
            var measurer = FONT_UTIL.getTextMeasurer(textFont);
            digitWidth = 0.0;
            for (char digit = '0'; digit <= '9'; digit++) {
                digitWidth = Math.max(digitWidth, measurer.measureText(String.valueOf(digit)).width());
            }
        }
        font = textFont;
        int digits = Integer.toString(lineStarts.length).length();
        setPrefWidth(Math.ceil(2.0 * PADDING + digits * digitWidth));
    }

    void setVisualLines(List<VisualLine> lines) {
        if (visualLines == lines) {
            return;
        }
        visualLines = lines;
        List<VisualLine> firstRows = new ArrayList<>(lineStarts.length);
        int row = 0;
        for (int lineStart : lineStarts) {
            while (row < lines.size() && lines.get(row).end() < lineStart) {
                row++;
            }
            if (row == lines.size()) {
                break;
            }
            firstRows.add(lines.get(row));
        }
        numberedLines = firstRows;
    }

    void paint(Bounds viewportInContent, Bounds viewportInGutter) {
        double viewportTop = viewportInGutter.getMinY();
        viewportClip.setY(viewportTop);
        viewportClip.setWidth(getWidth());
        viewportClip.setHeight(viewportInGutter.getHeight());

        Font currentFont = font;
        double textWidth = getWidth() - 2.0 * PADDING;
        if (currentFont == null || textWidth <= 0.0 || viewportInContent.getHeight() <= 0.0) {
            return;
        }

        double scrollTop = viewportInContent.getMinY();
        var fxFont = FONT_UTIL.convert(currentFont);
        var color = FxUtil.convert(currentFont.getColor());
        var children = getChildren();
        int shown = 0;
        for (int index = firstVisibleLine(scrollTop); index < numberedLines.size(); index++) {
            VisualLine line = numberedLines.get(index);
            if (line.top() >= viewportInContent.getMaxY()) {
                break;
            }

            Text number;
            if (shown < children.size()) {
                number = (Text) children.get(shown);
            } else {
                number = new Text();
                number.setManaged(false);
                number.setTextAlignment(TextAlignment.RIGHT);
                number.setX(PADDING);
                number.setOpacity(0.72);
                children.add(number);
            }
            number.setFont(fxFont);
            number.setFill(color);
            number.setWrappingWidth(textWidth);
            number.setText(Integer.toString(index + 1));
            number.setY(viewportTop + line.top() - scrollTop + currentFont.getAscent());
            shown++;
        }
        children.remove(shown, children.size());
    }

    private int firstVisibleLine(double scrollTop) {
        int start = 0;
        int end = numberedLines.size();
        while (start < end) {
            int middle = start + (end - start) / 2;
            VisualLine line = numberedLines.get(middle);
            if (line.top() + line.height() <= scrollTop) {
                start = middle + 1;
            } else {
                end = middle;
            }
        }
        return start;
    }

    void clear() {
        document = null;
        lineStarts = new int[]{0};
        visualLines = List.of();
        numberedLines = List.of();
        getChildren().clear();
    }
}
