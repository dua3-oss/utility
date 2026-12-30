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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RichTextTableRendererTest {

    private static final List<List<String>> ROWS = List.of(
            List.of("Name", "Color", "Size"),
            List.of("Apple", "Red", "Small"),
            List.of("Pear", "Green", "Medium"),
            List.of("Plum", "Purple", "Tiny")
    );

    private static final Map<String, Object> DISTINCT_BORDERS = Map.of(
            "markdown-table-border-color", Color.BLACK,
            "markdown-table-border-width", 2,
            "markdown-table-header-border-color", Color.BLUE,
            "markdown-table-header-border-width", 3.5,
            "markdown-table-header-separator-color", Color.RED,
            "markdown-table-header-separator-width", 4.5f,
            "markdown-table-horizontal-grid-color", Color.GREEN,
            "markdown-table-horizontal-grid-width", 0.5f,
            "markdown-table-vertical-grid-color", Color.DARKCYAN,
            "markdown-table-vertical-grid-width", 1.5f
    );

    @Test
    void testRenderTable() {
        Map<Integer, Color> backgrounds = Map.of(0, Color.YELLOW, 1, Color.WHITE, 2, Color.GRAY);
        var layout = layout(ROWS, true, Map.of(), backgrounds);
        var graphics = render(layout);

        assertEquals(layout.gridLines().stream()
                .map(line -> new LineCall(line.x1(), line.y1(), line.x2(), line.y2(), Color.GRAY, 1.0f))
                .toList(), graphics.strokedLines);
        assertEquals(layout.rows().subList(0, 3).stream()
                .flatMap(row -> row.cells().stream().map(cell -> new FillCall(cell.bounds(), backgrounds.get(row.row().index()))))
                .toList(), graphics.filledRects);
        assertEquals(ROWS.stream().flatMap(List::stream).toList(), graphics.renderedTexts,
                "Every cell should be rendered in row order");
    }

    @Test
    void testDistinctBordersAndInnerGrid() {
        var layout = layout(ROWS, true, DISTINCT_BORDERS, Map.of());
        float right = layout.bounds().xMax();
        float bottom = layout.bounds().yMax();
        var header = layout.rows().getFirst();
        float headerBottom = header.bounds().yMax();

        assertLines(render(layout), Set.of(
                new LineCall(0, headerBottom, 0, bottom, Color.BLACK, 2.0f),
                new LineCall(right, headerBottom, right, bottom, Color.BLACK, 2.0f),
                new LineCall(0, bottom, right, bottom, Color.BLACK, 2.0f),
                new LineCall(0, 0, 0, headerBottom, Color.BLUE, 3.5f),
                new LineCall(right, 0, right, headerBottom, Color.BLUE, 3.5f),
                new LineCall(0, 0, right, 0, Color.BLUE, 3.5f),
                new LineCall(0, headerBottom, right, headerBottom, Color.RED, 4.5f),
                new LineCall(0, layout.rows().get(1).bounds().yMax(), right, layout.rows().get(1).bounds().yMax(), Color.GREEN, 0.5f),
                new LineCall(0, layout.rows().get(2).bounds().yMax(), right, layout.rows().get(2).bounds().yMax(), Color.GREEN, 0.5f),
                new LineCall(header.cells().get(1).bounds().xMin(), 0, header.cells().get(1).bounds().xMin(), bottom, Color.DARKCYAN, 1.5f),
                new LineCall(header.cells().get(2).bounds().xMin(), 0, header.cells().get(2).bounds().xMin(), bottom, Color.DARKCYAN, 1.5f)
        ));
    }

    @Test
    void testHeaderOnlyBottomUsesSeparator() {
        var layout = layout(List.of(List.of("Header")), true, DISTINCT_BORDERS, Map.of());
        float right = layout.bounds().xMax();
        float bottom = layout.bounds().yMax();

        assertLines(render(layout), Set.of(
                new LineCall(0, 0, 0, bottom, Color.BLUE, 3.5f),
                new LineCall(right, 0, right, bottom, Color.BLUE, 3.5f),
                new LineCall(0, 0, right, 0, Color.BLUE, 3.5f),
                new LineCall(0, bottom, right, bottom, Color.RED, 4.5f)
        ));
    }

    @Test
    void testNoHeaderUsesOuterBorderAndInteriorGrid() {
        var layout = layout(List.of(List.of("First"), List.of("Second")), false, DISTINCT_BORDERS, Map.of());
        float right = layout.bounds().xMax();
        float bottom = layout.bounds().yMax();
        float rowBreak = layout.rows().getFirst().bounds().yMax();

        assertLines(render(layout), Set.of(
                new LineCall(0, 0, 0, bottom, Color.BLACK, 2.0f),
                new LineCall(right, 0, right, bottom, Color.BLACK, 2.0f),
                new LineCall(0, 0, right, 0, Color.BLACK, 2.0f),
                new LineCall(0, bottom, right, bottom, Color.BLACK, 2.0f),
                new LineCall(0, rowBreak, right, rowBreak, Color.GREEN, 0.5f)
        ));
    }

    @Test
    void testZeroWidthDisablesEdgesWithoutFallingBackToAnotherStroke() {
        var layout = layout(ROWS, true, Map.of(
                "markdown-table-border-width", 2,
                "markdown-table-header-border-width", 0,
                "markdown-table-header-separator-width", 0.0,
                "markdown-table-horizontal-grid-width", 0.0f,
                "markdown-table-vertical-grid-width", 0L
        ), Map.of());
        float right = layout.bounds().xMax();
        float bottom = layout.bounds().yMax();
        float headerBottom = layout.rows().getFirst().bounds().yMax();

        assertLines(render(layout), Set.of(
                new LineCall(0, headerBottom, 0, bottom, Color.GRAY, 2.0f),
                new LineCall(right, headerBottom, right, bottom, Color.GRAY, 2.0f),
                new LineCall(0, bottom, right, bottom, Color.GRAY, 2.0f)
        ));

        var outerDisabled = layout(List.of(List.of("A", "B")), true, Map.of(
                "markdown-table-border-width", 0,
                "markdown-table-vertical-grid-width", 1
        ), Map.of());
        float columnBreak = outerDisabled.rows().getFirst().cells().get(1).bounds().xMin();
        assertLines(render(outerDisabled), Set.of(
                new LineCall(columnBreak, 0, columnBreak, outerDisabled.bounds().yMax(), Color.GRAY, 1.0f)
        ));
    }

    private static void assertLines(RecordingGraphics graphics, Set<LineCall> expected) {
        assertEquals(expected, Set.copyOf(graphics.strokedLines));
        assertEquals(expected.size(), graphics.strokedLines.size(), "Each line should be painted only once");
    }

    private static RichTextTableHelper.TableLayout layout(
            List<List<String>> rows,
            boolean hasHeader,
            Map<String, Object> borders,
            Map<Integer, Color> cellBackgrounds
    ) {
        Style tableStyle = Style.create("table", borders);
        RichTextBuilder builder = new RichTextBuilder();
        builder.push(tableStyle);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ID, 1);
        for (int row = 0; row < rows.size(); row++) {
            builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ROW, row);
            builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER, hasHeader && row == 0);
            Color color = cellBackgrounds.get(row);
            Style background = color == null ? null : Style.create("bg", Map.of(Style.BACKGROUND_COLOR, color));
            List<String> cells = rows.get(row);
            for (int column = 0; column < cells.size(); column++) {
                builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN, column);
                builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN_ALIGNMENT, "LEFT");
                if (background != null) {
                    builder.push(background);
                }
                builder.append(cells.get(column)).append('\t');
                if (background != null) {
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
        builder.pop(tableStyle);

        RichText text = builder.toRichText();
        List<RichTextTableHelper.Table> tables = RichTextTableHelper.tables(text);
        assertEquals(1, tables.size());

        FontUtil fontUtil = FontUtil.getInstance();
        Font font = fontUtil.getDefaultFont();
        return RichTextTableHelper.layout(tables.getFirst(), fontUtil, font, 200.0f, true, 2.0f);
    }

    private static RecordingGraphics render(RichTextTableHelper.TableLayout layout) {
        RecordingGraphics recording = new RecordingGraphics();
        Graphics graphics = (Graphics) Proxy.newProxyInstance(
                Graphics.class.getClassLoader(),
                new Class<?>[]{Graphics.class},
                (proxy, method, args) -> {
                    recording.record(method.getName(), args);
                    return null;
                }
        );
        RichTextTableRenderer.render(graphics, layout);
        return recording;
    }

    private record LineCall(float x1, float y1, float x2, float y2, Color color, float width) {}

    private record FillCall(Rectangle2f bounds, Color color) {}

    private static final class RecordingGraphics {
        private final List<FillCall> filledRects = new ArrayList<>();
        private final List<LineCall> strokedLines = new ArrayList<>();
        private final List<String> renderedTexts = new ArrayList<>();
        private Color fillColor;
        private Color strokeColor;
        private float strokeWidth;

        private void record(String name, Object[] args) {
            if ("setFill".equals(name) && args[0] instanceof Color color) {
                fillColor = color;
            } else if ("fillRect".equals(name) && args.length == 1 && args[0] instanceof Rectangle2f bounds) {
                filledRects.add(new FillCall(bounds, fillColor));
            } else if ("setStroke".equals(name) && args.length == 2) {
                strokeColor = (Color) args[0];
                strokeWidth = (Float) args[1];
            } else if ("strokeLine".equals(name) && args.length == 4) {
                strokedLines.add(new LineCall((Float) args[0], (Float) args[1], (Float) args[2], (Float) args[3], strokeColor, strokeWidth));
            } else if ("drawText".equals(name) && args.length == 5) {
                renderedTexts.add((String) args[0]);
            }
        }
    }
}
