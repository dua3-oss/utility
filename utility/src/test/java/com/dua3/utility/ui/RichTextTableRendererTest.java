package com.dua3.utility.ui;

import com.dua3.utility.data.Color;
import com.dua3.utility.math.geometry.Rectangle2f;
import com.dua3.utility.text.Font;
import com.dua3.utility.text.FontUtil;
import com.dua3.utility.text.RichText;
import com.dua3.utility.text.RichTextBuilder;
import com.dua3.utility.text.Style;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RichTextTableRendererTest {

    record LineCall(float x1, float y1, float x2, float y2) {}

    @Test
    void testRenderTable() {
        List<List<String>> rows = List.of(
                List.of("Name", "Color", "Size"),
                List.of("Apple", "Red", "Small"),
                List.of("Pear", "Green", "Medium"),
                List.of("Plum", "Purple", "Tiny")
        );
        Style background = Style.create("bg", Map.of(Style.BACKGROUND_COLOR, Color.YELLOW));
        RichTextBuilder builder = new RichTextBuilder();
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ID, 1);
        for (int row = 0; row < rows.size(); row++) {
            builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ROW, row);
            builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER, row == 0);
            List<String> cells = rows.get(row);
            for (int column = 0; column < cells.size(); column++) {
                builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN, column);
                builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN_ALIGNMENT, "LEFT");
                if (row == 0 && column == 0) {
                    builder.push(background);
                }
                builder.append(cells.get(column)).append('\t');
                if (row == 0 && column == 0) {
                    builder.pop(background);
                }
                builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN_ALIGNMENT);
                builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN);
            }
            builder.append('\n');
            builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER);
            builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ROW);
        }
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ID);

        RichText text = builder.toRichText();
        List<RichTextTableHelper.Table> tables = RichTextTableHelper.tables(text);
        assertEquals(1, tables.size());

        Font font = FontUtil.getInstance().getDefaultFont();
        RichTextTableHelper.TableLayout layout = RichTextTableHelper.layout(
                tables.getFirst(),
                FontUtil.getInstance(),
                font,
                200.0f,
                true,
                2.0f
        );

        List<Rectangle2f> filledRects = new ArrayList<>();
        List<LineCall> strokedLines = new ArrayList<>();
        List<String> renderedTexts = new ArrayList<>();

        Graphics graphics = (Graphics) Proxy.newProxyInstance(
                Graphics.class.getClassLoader(),
                new Class<?>[]{Graphics.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("fillRect".equals(name) && args.length == 1 && args[0] instanceof Rectangle2f r) {
                        filledRects.add(r);
                    }
                    if ("strokeLine".equals(name) && args.length == 4) {
                        strokedLines.add(new LineCall((Float) args[0], (Float) args[1], (Float) args[2], (Float) args[3]));
                    }
                    if ("drawText".equals(name) && args.length == 5) {
                        renderedTexts.add((String) args[0]);
                    }
                    return null;
                }
        );

        RichTextTableRenderer.render(graphics, layout);

        assertFalse(filledRects.isEmpty(), "Background color should be filled");
        assertEquals(9, strokedLines.size(), "The grid should have four vertical and five horizontal lines");
        assertEquals(rows.stream().flatMap(List::stream).toList(), renderedTexts,
                "Every cell should be rendered in row order");
    }
}
