package com.dua3.utility.ui;

import com.dua3.utility.data.Color;
import com.dua3.utility.math.geometry.Rectangle2f;
import com.dua3.utility.text.Font;
import com.dua3.utility.text.FontUtil;
import com.dua3.utility.text.RichText;
import com.dua3.utility.text.RichTextBuilder;
import com.dua3.utility.text.Style;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RichTextTableHelperTest {

    private static final Style TABLE_THEME = Style.create("table-theme", Map.of(
            RichTextTableHelper.STYLE_ATTRIBUTE_BORDER_COLOR, Color.DARKCYAN,
            RichTextTableHelper.STYLE_ATTRIBUTE_BORDER_WIDTH, 2.5f,
            Style.BACKGROUND_COLOR, Color.YELLOW
    ));

    @Test
    void extractsRowsCellsRangesAlignmentAndPresentation() {
        RichText text = tableText();

        List<RichTextTableHelper.Table> tables = RichTextTableHelper.tables(text);

        assertEquals(1, tables.size());
        RichTextTableHelper.Table table = tables.getFirst();
        assertEquals(7, table.id());
        assertEquals(0, table.start());
        assertEquals(text.length(), table.end());
        assertEquals(new RichTextTableHelper.Presentation(Color.DARKCYAN, 2.5f), table.presentation());

        assertEquals(3, table.rows().size());
        RichTextTableHelper.Row header = table.rows().getFirst();
        assertTrue(header.header());
        assertEquals(2, header.cells().size());
        assertEquals("Title", header.cells().getFirst().text().toString());
        assertEquals(RichTextTableHelper.ColumnAlignment.LEFT, header.cells().getFirst().alignment());
        assertEquals("Value", header.cells().get(1).text().toString());
        assertEquals(RichTextTableHelper.ColumnAlignment.RIGHT, header.cells().get(1).alignment());

        RichTextTableHelper.Row secondBodyRow = table.rows().get(2);
        assertEquals(2, secondBodyRow.index());
        assertEquals("second", secondBodyRow.cells().getFirst().text().toString());
        assertEquals(RichTextTableHelper.ColumnAlignment.CENTER, secondBodyRow.cells().getFirst().alignment());
    }

    @Test
    void resolvesPartialBorderOverridesAndIgnoresInvalidWidths() {
        Style headerStyle = Style.create("header", Map.of(
                RichTextTableHelper.STYLE_ATTRIBUTE_HEADER_BORDER_COLOR, Color.BLUE,
                RichTextTableHelper.STYLE_ATTRIBUTE_HEADER_BORDER_WIDTH, -1,
                RichTextTableHelper.STYLE_ATTRIBUTE_HORIZONTAL_GRID_WIDTH, Double.POSITIVE_INFINITY
        ));
        Style bodyStyle = Style.create("body", Map.of(
                RichTextTableHelper.STYLE_ATTRIBUTE_HEADER_BORDER_WIDTH, 4,
                RichTextTableHelper.STYLE_ATTRIBUTE_VERTICAL_GRID_WIDTH, 0
        ));
        RichTextBuilder builder = new RichTextBuilder();
        appendCell(builder, 7, 0, true, 0, "LEFT", "Title", headerStyle);
        appendRowEnd(builder, 7, 0, true);
        appendCell(builder, 7, 1, false, 0, "LEFT", "Value", bodyStyle);
        appendRowEnd(builder, 7, 1, false);

        var presentation = RichTextTableHelper.tables(builder.toRichText()).getFirst().presentation();
        var outer = new RichTextTableHelper.Border(Color.DARKCYAN, 2.5f);
        assertEquals(outer, presentation.outerBorder());
        assertEquals(Color.DARKCYAN, presentation.borderColor());
        assertEquals(2.5f, presentation.borderWidth());
        assertEquals(new RichTextTableHelper.Border(Color.BLUE, 4.0f), presentation.headerBorder());
        assertEquals(outer, presentation.headerSeparator());
        assertEquals(outer, presentation.horizontalGrid());
        assertEquals(new RichTextTableHelper.Border(Color.DARKCYAN, 0.0f), presentation.verticalGrid());
    }

    @Test
    void ignoresIncompleteTableFragments() {
        RichTextBuilder builder = new RichTextBuilder();
        appendCell(builder, 9, 0, true, 0, "LEFT", "incomplete");

        assertTrue(RichTextTableHelper.tables(builder.toRichText()).isEmpty());
    }

    @Test
    void exportsOnlySelectedTextAndKeepsClippedRowsAligned() {
        RichText source = tableText();
        String original = source.toString();
        RichText selection = source.subSequence(original.indexOf("Value") + 2, original.indexOf("first") + 3);

        var table = RichTextTableHelper.tablesForExport(selection).getFirst();
        assertEquals(0, table.start());
        assertEquals(selection.length(), table.end());
        assertEquals(List.of("", "lue"), cellTexts(table.rows().getFirst()));
        assertEquals(List.of("fir", ""), cellTexts(table.rows().getLast()));
        assertEquals(RichTextTableHelper.ColumnAlignment.RIGHT, table.rows().getLast().cells().getLast().alignment());
        assertTrue(RichTextTableHelper.tablesForExport(source.subSequence(1, 4)).isEmpty());
    }

    @Test
    void keepsTabsAndLineBreaksInsideAnExportedCell() {
        RichTextBuilder builder = new RichTextBuilder();
        appendCell(builder, 7, 0, true, 0, "LEFT", "\tTitle\ncontinued");
        appendCell(builder, 7, 0, true, 1, "RIGHT", "");
        appendRowEnd(builder, 7, 0, true);

        var table = RichTextTableHelper.tablesForExport(builder.toRichText()).getFirst();
        assertEquals(List.of("\tTitle\ncontinued", ""), cellTexts(table.rows().getFirst()));
    }

    private static List<String> cellTexts(RichTextTableHelper.Row row) {
        return row.cells().stream().map(cell -> cell.text().toString()).toList();
    }

    @Test
    void laysOutCellsWithPaddingAndCompleteGrid() {
        RichTextTableHelper.Table table = RichTextTableHelper.tables(tableText()).getFirst();
        Font font = FontUtil.getInstance().getDefaultFont();

        RichTextTableHelper.TableLayout layout = RichTextTableHelper.layout(
                table,
                FontUtil.getInstance(),
                font,
                400.0f,
                true,
                3.0f
        );

        assertEquals(table, layout.table());
        assertTrue(layout.bounds().width() > 0.0f);
        assertTrue(layout.bounds().height() > 0.0f);
        assertEquals(3, layout.rows().size());
        assertEquals(7, layout.gridLines().size()); // 3 vertical column boundaries plus 4 horizontal row boundaries

        RichTextTableHelper.CellLayout title = layout.rows().getFirst().cells().getFirst();
        assertEquals(3.0f, title.contentBounds().x());
        assertEquals(3.0f, title.contentBounds().y());
        assertEquals(Color.YELLOW, title.backgroundColor());
        assertTrue(!title.fragments().isEmpty());

        RichTextTableHelper.CellLayout value = layout.rows().getFirst().cells().get(1);
        assertEquals(title.bounds().x() + title.bounds().width(), value.bounds().x());
    }

    @Test
    void getRowLayoutAtFindsRowsAndRejectsOutsideCoordinates() {
        var layout = tableLayout();

        for (var row : layout.rows()) {
            float y = row.bounds().yMin() + row.bounds().height() / 2;
            assertEquals(Optional.of(row), layout.getRowLayoutAt(y), "Row at y=" + y);
        }
        assertEquals(Optional.of(layout.rows().getFirst()), layout.getRowLayoutAt(layout.bounds().yMin()));
        assertEquals(Optional.of(layout.rows().getLast()), layout.getRowLayoutAt(layout.bounds().yMax()));
        assertEquals(Optional.empty(), layout.getRowLayoutAt(layout.bounds().yMin() - 1.0f));
        assertEquals(Optional.empty(), layout.getRowLayoutAt(layout.bounds().yMax() + 1.0f));
    }

    @Test
    void getCellLayoutAtFindsEachCellByItsCoordinates() {
        var layout = tableLayout();

        for (var row : layout.rows()) {
            for (var cell : row.cells()) {
                float x = cell.bounds().xMin() + cell.bounds().width() / 2;
                float y = cell.bounds().yMin() + cell.bounds().height() / 2;
                assertEquals(Optional.of(cell), layout.getCellLayoutAt(x, y), "Cell at (" + x + ", " + y + ")");
            }
        }
    }

    @Test
    void getCellLayoutAtRejectsPointsOutsideTheTable() {
        var layout = tableLayout();
        var bounds = layout.bounds();
        var row = layout.rows().get(1);
        float x = bounds.xMin() + bounds.width() / 2;
        float y = row.bounds().yMin() + row.bounds().height() / 2;

        assertAll(
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(bounds.xMin() - 1.0f, y), "Left of table"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(bounds.xMax() + 1.0f, y), "Right of table"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(x, bounds.yMin() - 1.0f), "Above table"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(x, bounds.yMax() + 1.0f), "Below table")
        );
    }

    @Test
    void getCellLayoutAtRejectsUnusedSpaceWithinARow() {
        var builder = new RichTextBuilder();
        appendCell(builder, 7, 0, true, 0, "LEFT", "A");
        appendRowEnd(builder, 7, 0, true);
        var table = RichTextTableHelper.tables(builder.toRichText()).getFirst();
        var sourceRow = table.rows().getFirst();
        var rowBounds = new Rectangle2f(0, 0, 20, 10);
        var cellBounds = new Rectangle2f(2, 3, 4, 5);
        var cell = new RichTextTableHelper.CellLayout(
                sourceRow.cells().getFirst(), cellBounds, cellBounds, List.of(), Color.YELLOW
        );
        var row = new RichTextTableHelper.RowLayout(sourceRow, rowBounds, List.of(cell));
        var layout = new RichTextTableHelper.TableLayout(table, rowBounds, List.of(row), List.of());

        assertAll(
                () -> assertEquals(Optional.of(cell), layout.getCellLayoutAt(4, 5), "Inside cell"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(1, 5), "Left of cell"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(7, 5), "Right of cell"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(4, 2), "Above cell"),
                () -> assertEquals(Optional.empty(), layout.getCellLayoutAt(4, 9), "Below cell")
        );
    }

    @Test
    void fitsLongContentToAvailableWidthWithoutInflatingNaturallyNarrowColumns() {
        RichTextBuilder builder = new RichTextBuilder();
        appendCell(builder, 8, 0, true, 0, "LEFT", "ID");
        appendCell(builder, 8, 0, true, 1, "LEFT", "Description");
        appendRowEnd(builder, 8, 0, true);
        appendCell(builder, 8, 1, false, 0, "LEFT", "7");
        appendCell(builder, 8, 1, false, 1, "LEFT", "A description with enough words to require wrapping in a narrow table column.");
        appendRowEnd(builder, 8, 1, false);

        RichTextTableHelper.TableLayout layout = RichTextTableHelper.layout(
                RichTextTableHelper.tables(builder.toRichText()).getFirst(),
                FontUtil.getInstance(),
                FontUtil.getInstance().getDefaultFont(),
                280.0f,
                true,
                4.0f
        );
        RichTextTableHelper.CellLayout id = layout.rows().getFirst().cells().getFirst();
        RichTextTableHelper.CellLayout description = layout.rows().getFirst().cells().get(1);

        assertTrue(layout.bounds().width() <= 280.01f);
        assertTrue(id.contentBounds().width() < RichTextTableHelper.DEFAULT_MINIMUM_COLUMN_WIDTH);
        assertTrue(description.contentBounds().width() >= RichTextTableHelper.DEFAULT_MINIMUM_COLUMN_WIDTH);
        assertTrue(layout.rows().get(1).bounds().height() > layout.rows().getFirst().bounds().height());
    }

    @Test
    void wrapsInlineCodeAtWhitespaceWithoutCrossingCellBounds() {
        RichTextBuilder builder = new RichTextBuilder();
        appendCell(builder, 10, 0, true, 0, "LEFT", "Option");
        appendCell(builder, 10, 0, true, 1, "LEFT", "Description");
        appendRowEnd(builder, 10, 0, true);
        Style inlineCode = Style.create("inline-code", Map.entry(
                Style.FONT_FAMILIES, Style.FONT_FAMILIES_VALUE_MONOSPACED
        ));
        appendCell(builder, 10, 1, false, 0, "LEFT", "--enable-assertions, -ea", inlineCode);
        appendCell(builder, 10, 1, false, 1, "LEFT", "A long description that makes the option column narrow.");
        appendRowEnd(builder, 10, 1, false);

        RichTextTableHelper.TableLayout layout = RichTextTableHelper.layout(
                RichTextTableHelper.tables(builder.toRichText()).getFirst(),
                FontUtil.getInstance(),
                FontUtil.getInstance().getDefaultFont(),
                300.0f,
                true,
                4.0f
        );
        RichTextTableHelper.CellLayout option = layout.rows().get(1).cells().getFirst();
        float right = option.contentBounds().x() + option.contentBounds().width();

        assertTrue(option.fragments().size() > 1);
        assertEquals(List.of("--enable-assertions,", "-ea"), option.fragments().stream()
                .map(line -> line.stream().map(fragment -> fragment.text().toString()).collect(Collectors.joining()))
                .toList());
        assertTrue(option.fragments().stream()
                .flatMap(List::stream)
                .allMatch(fragment -> fragment.x() + fragment.w() <= right + 0.01f));
    }

    @Test
    void replacesCompleteTablesWithOneInlineNode() {
        RichText table = tableText();

        RichText replacement = RichTextTableHelper.replaceTablesWithInlineNodes(table);

        assertEquals("\uFFFC\n", replacement.toString());
        var styles = replacement.runStream().findFirst().orElseThrow().getStyles();
        assertTrue(styles.stream().anyMatch(style -> style.get(com.dua3.utility.text.RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE)
                instanceof RichTextTableHelper.InlineTable));
        assertTrue(styles.stream().anyMatch(style -> VAnchor.TOP.equals(
                style.get(com.dua3.utility.text.RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_V_ANCHOR)
        )));
    }

    @Test
    void replacementKeepsFollowingTextOnTheLineAfterTheTable() {
        RichTextBuilder builder = new RichTextBuilder();
        builder.append("before\n");
        tableText().appendTo(builder);
        builder.append("after");

        assertEquals("before\n\uFFFC\nafter", RichTextTableHelper.replaceTablesWithInlineNodes(builder.toRichText()).toString());
    }

    @Test
    void mapsTablePointsCaretsAndSelectionsToOriginalSourcePositions() {
        RichText text = tableText();
        RichTextTableHelper.Table table = RichTextTableHelper.tables(text).getFirst();
        RichTextTableHelper.TableLayout layout = RichTextTableHelper.layout(
                table, FontUtil.getInstance(), FontUtil.getInstance().getDefaultFont(), 400.0f, true, 3.0f
        );
        RichTextTableHelper.CellLayout title = layout.rows().getFirst().cells().getFirst();
        RichTextTableHelper.CellLayout value = layout.rows().getFirst().cells().get(1);

        assertEquals(title.cell().start(), RichTextTableHelper.sourcePositionForPoint(
                layout, title.contentBounds().x(), title.contentBounds().y(), FontUtil.getInstance()
        ).orElseThrow());
        assertEquals(value.cell().start(), RichTextTableHelper.sourcePositionForPoint(
                layout, value.contentBounds().x(), value.contentBounds().y(), FontUtil.getInstance()
        ).orElseThrow());
        assertTrue(RichTextTableHelper.sourcePositionForPoint(
                layout, -1.0f, -1.0f, FontUtil.getInstance()
        ).isEmpty());

        RichTextTableHelper.Caret caret = RichTextTableHelper.caretForSourcePosition(
                layout, value.cell().start(), FontUtil.getInstance()
        ).orElseThrow();
        assertTrue(caret.x() >= value.contentBounds().x());
        assertTrue(caret.y() >= value.contentBounds().y());

        assertEquals(List.of(value.bounds()), RichTextTableHelper.selectionBounds(
                layout, value.cell().start(), value.cell().end() + 1
        ));
        // The final row delimiter belongs visually to the row's last cell.
        RichTextTableHelper.CellLayout last = layout.rows().getLast().cells().getLast();
        int newline = layout.rows().getLast().row().end() - 1;
        assertEquals(List.of(last.bounds()), RichTextTableHelper.selectionBounds(layout, newline, newline + 1));
    }

    private static RichTextTableHelper.TableLayout tableLayout() {
        var fontUtil = FontUtil.getInstance();
        return RichTextTableHelper.layout(
                RichTextTableHelper.tables(tableText()).getFirst(), fontUtil, fontUtil.getDefaultFont(), 400.0f, true, 3.0f
        );
    }

    private static RichText tableText() {
        RichTextBuilder builder = new RichTextBuilder();
        appendCell(builder, 7, 0, true, 0, "LEFT", "Title");
        appendCell(builder, 7, 0, true, 1, "RIGHT", "Value");
        appendRowEnd(builder, 7, 0, true);
        appendCell(builder, 7, 1, false, 0, "LEFT", "first");
        appendCell(builder, 7, 1, false, 1, "RIGHT", "one");
        appendRowEnd(builder, 7, 1, false);
        appendCell(builder, 7, 2, false, 0, "CENTER", "second");
        appendCell(builder, 7, 2, false, 1, "RIGHT", "two");
        appendRowEnd(builder, 7, 2, false);
        return builder.toRichText();
    }

    private static void appendCell(
            RichTextBuilder builder,
            int tableId,
            int row,
            boolean header,
            int column,
            String alignment,
            String value
    ) {
        appendCell(builder, tableId, row, header, column, alignment, value, Style.EMPTY);
    }

    private static void appendCell(
            RichTextBuilder builder,
            int tableId,
            int row,
            boolean header,
            int column,
            String alignment,
            String value,
            Style contentStyle
    ) {
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ID, tableId);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ROW, row);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER, header);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN, column);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN_ALIGNMENT, alignment);
        builder.push(TABLE_THEME);
        builder.push(contentStyle);
        builder.append(value).append('\t');
        builder.pop(contentStyle);
        builder.pop(TABLE_THEME);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN_ALIGNMENT);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ROW);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ID);
    }

    private static void appendRowEnd(RichTextBuilder builder, int tableId, int row, boolean header) {
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ID, tableId);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ROW, row);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER, header);
        builder.append('\n');
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ROW);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ID);
    }
}
