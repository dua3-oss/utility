package com.dua3.utility.fx.controls;

import com.dua3.utility.data.Image;
import com.dua3.utility.data.ImageUtil;
import com.dua3.utility.fx.FxFontUtil;
import com.dua3.utility.text.FragmentedText;
import com.dua3.utility.text.RichText;
import com.dua3.utility.text.RichTextBuilder;
import com.dua3.utility.text.RichTextBuilderExtBase;
import com.dua3.utility.text.Run;
import com.dua3.utility.text.Style;
import com.dua3.utility.ui.RichTextPaneLayoutHelper;
import com.dua3.utility.ui.RichTextTableHelper;
import com.dua3.utility.ui.VAnchor;
import com.dua3.utility.ui.VisualLine;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class TextPaneInlineAnchorLayoutTest extends FxTestBase {

    @Test
    void testTextPaneInlineAnchorsUseLineMetricsOnMixedFontLines() throws Exception {
        runOnFxThreadAndWait(() -> assertInlineAnchorsUseLineMetrics(new TextPane(createMixedFontInlineAnchorText())));
    }

    @Test
    void testTextEditorPaneInlineAnchorsUseLineMetricsOnMixedFontLines() throws Exception {
        runOnFxThreadAndWait(() -> assertInlineAnchorsUseLineMetrics(new TextEditorPane(createMixedFontInlineAnchorText())));
    }

    @Test
    void testInlineButtonDoesNotOverlapAdjacentTextLines() throws Exception {
        runOnFxThreadAndWait(() -> {
            RichTextBuilderFx builder = new RichTextBuilderFx();
            builder.append("previous text line\ntext before ");
            builder.appendButton("Inline button", () -> {});
            builder.append(" text after\nnext text line");
            assertInlineButtonFitsAdjacentLines(builder.toRichText(), false, 640, false);
        });
    }

    @Test
    void testTallInlineButtonOnMixedFontLineDoesNotOverlapAdjacentLines() throws Exception {
        runOnFxThreadAndWait(() -> {
            Style large = Style.create("large-button-line", Map.entry(Style.FONT_SIZE, 30f));
            RichTextBuilderFx builder = new RichTextBuilderFx();
            builder.push(large).append("large previous line").pop(large).append("\nsmall ");
            builder.push(large).append("large ").pop(large);
            appendTallButton(builder);
            builder.append(" small tail\nnext text line");
            assertInlineButtonFitsAdjacentLines(builder.toRichText(), false, 640, false);
        });
    }

    @Test
    void testTallInlineButtonOnWrappedLineDoesNotOverlapAdjacentLines() throws Exception {
        runOnFxThreadAndWait(() -> {
            RichTextBuilderFx builder = new RichTextBuilderFx();
            builder.append("previous line\nwords before the button that force wrapping ");
            appendTallButton(builder);
            builder.append(" words after the button that also wrap\nnext line");
            assertInlineButtonFitsAdjacentLines(builder.toRichText(), true, 180, true);
        });
    }

    @Test
    void testWrappedInlineNodesStayInsideContentArea() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane control = new TextPane(createWrappedInlineRegressionText());
            control.setWrapText(true);

            addToScene(control);

            boolean sawWrappedInlinePlacement = false;
            double minPlacementX = Double.POSITIVE_INFINITY;
            for (int width = 140; width <= 680; width += 2) {
                control.setPrefWidth(width);
                control.setMinWidth(width);
                control.setMaxWidth(width);
                control.applyCss();
                control.layout();

                RichTextPaneLayoutHelper.Layout<?> layout = control.createLayout(width);
                double firstLineTop = firstLineTop(layout.renderLines());
                for (Object placement : layout.placements()) {
                    double x = asDouble(placementValue(placement, "x"));
                    double y = asDouble(placementValue(placement, "y"));
                    minPlacementX = Math.min(minPlacementX, x);
                    if (y > firstLineTop + 0.5) {
                        sawWrappedInlinePlacement = true;
                    }
                }
            }

            assertTrue(Double.isFinite(minPlacementX), "expected inline node placements");
            assertTrue(sawWrappedInlinePlacement, "expected inline placement on a wrapped line");
            assertTrue(minPlacementX >= -0.5, "inline placement must stay inside content area (minX=" + minPlacementX + ")");
        });
    }

    @Test
    void testTableTextIsRenderedAsOneInlineGridNode() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane control = new TextPane(createTableText());
            control.setPrefWidth(480);
            control.setMinWidth(480);
            control.setMaxWidth(480);
            addToScene(control);

            RichTextPaneLayoutHelper.Layout<?> layout = control.createLayout(480);
            assertEquals(1, layout.placements().size());
            Node node = (Node) placementValue(layout.placements().getFirst(), "node");
            assertTrue(node.prefWidth(-1) > 0.0);
            assertTrue(node.prefHeight(-1) > 0.0);
        });
    }

    @Test
    void testRenderPreparationPreservesNewlinesAndTheirAttributes() throws Exception {
        RichTextBuilder builder = new RichTextBuilder();
        builder.append("prefix\n");
        createTableText().appendTo(builder);
        builder.push("newline-attribute", "preserved").append('\n').pop("newline-attribute");
        builder.append("suffix");
        RichText source = builder.toRichText().subSequence(2);

        Method method = TextPane.class.getDeclaredMethod("inheritParagraphIndentationForRendering", RichText.class);
        method.setAccessible(true);
        for (RichText input : List.of(source, source.subSequence(0, source.length() - "suffix".length()), RichText.emptyText())) {
            RichText rendered = (RichText) method.invoke(null, input);
            assertEquals(input.toString(), rendered.toString());
            for (int i = 0; i < input.length(); i++) {
                assertEquals(input.attributesAt(i), rendered.attributesAt(i), "attributes at index " + i);
            }
        }
    }

    @Test
    void testTableHitTestingRetainsOriginalCellOffsets() throws Exception {
        runOnFxThreadAndWait(() -> {
            RichText text = createTableText();
            TextPane control = new TextPane(text);
            control.setPrefWidth(480);
            control.setMinWidth(480);
            control.setMaxWidth(480);
            addToScene(control);

            RichTextPaneLayoutHelper.Layout<?> renderLayout = control.createLayout(480);
            Object placement = renderLayout.placements().getFirst();
            Node node = (Node) placementValue(placement, "node");
            node.applyCss();
            node.autosize();

            RichTextTableHelper.Table table = RichTextTableHelper.tables(text).getFirst();
            RichTextTableHelper.TableLayout tableLayout = RichTextTableHelper.layout(
                    table,
                    FxFontUtil.getInstance(),
                    control.getFont().scaled((float) control.getDisplayScale()),
                    Float.MAX_VALUE,
                    false,
                    4.0f
            );
            RichTextTableHelper.CellLayout secondCell = tableLayout.rows().getFirst().cells().get(1);
            double x = asDouble(placementValue(placement, "x")) + secondCell.contentBounds().x();
            double y = computeInlineNodeY(placement, node.prefHeight(-1), node.getBaselineOffset())
                    + secondCell.contentBounds().y();

            assertEquals(secondCell.cell().start(), control.sourcePositionForPoint(
                    new Point2D(x, y), 480, List.of(new VisualLine(0, 0, 0.0, 1.0, new double[]{0.0}))
            ));
        });
    }

    @Test
    void testWideTableFitsAvailablePaneWidth() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane control = new TextPane(createWideTableText());
            control.setWrapText(true);
            control.setPrefWidth(280);
            control.setMinWidth(280);
            control.setMaxWidth(280);
            addToScene(control);

            RichTextPaneLayoutHelper.Layout<?> layout = control.createLayout(280);
            Node node = (Node) placementValue(layout.placements().getFirst(), "node");
            assertTrue(node.prefWidth(-1) <= 280.0);
        });
    }

    @Test
    void testNonWrappingTableUsesNaturalWidth() throws Exception {
        runOnFxThreadAndWait(() -> {
            RichText text = createTableText();
            TextPane control = new TextPane(text);

            // A non-wrapping TextPane uses a one-pixel layout hint to measure ordinary text.
            RichTextPaneLayoutHelper.Layout<?> layout = control.createLayout(1.0);
            Node node = (Node) placementValue(layout.placements().getFirst(), "node");

            RichTextTableHelper.Table table = RichTextTableHelper.tables(text).getFirst();
            RichTextTableHelper.TableLayout naturalLayout = RichTextTableHelper.layout(
                    table,
                    FxFontUtil.getInstance(),
                    control.getFont().scaled((float) control.getDisplayScale()),
                    Float.MAX_VALUE,
                    false,
                    4.0f
            );

            assertEquals(naturalLayout.bounds().width(), node.prefWidth(-1), 0.01);
        });
    }

    private static void appendTallButton(RichTextBuilderFx builder) {
        builder.appendInlineNode(() -> {
            Button button = new Button("Inline button");
            button.setStyle("-fx-padding: 14px 8px;");
            return button;
        });
    }

    private static void assertInlineButtonFitsAdjacentLines(RichText text, boolean wrap, double width, boolean expectWrapped) {
        TextPane control = new TextPane(text);
        control.setWrapText(wrap);
        control.setPrefWidth(width);
        control.setMinWidth(width);
        control.setMaxWidth(width);
        addToScene(control);
        control.applyCss();
        control.layout();

        Button button = control.lookupAll(".button").stream()
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .filter(node -> "Inline button".equals(node.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("inline button not rendered"));
        ScrollPane scrollPane = assertInstanceOf(ScrollPane.class, control.lookup(".scroll-pane"));
        double layoutWidth = wrap ? scrollPane.getViewportBounds().getWidth() : 1.0;
        RichTextPaneLayoutHelper.Layout<?> layout = control.createLayout(layoutWidth);
        assertEquals(1, layout.placements().size(), "expected one inline button");

        List<List<FragmentedText.Fragment>> lines = layout.renderLines();
        int buttonLine = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).stream().anyMatch(TextPaneInlineAnchorLayoutTest::isInvisibleInlinePlaceholder)) {
                buttonLine = i;
                break;
            }
        }
        assertTrue(buttonLine > 0 && buttonLine < lines.size() - 1, "button must have lines above and below");
        if (expectWrapped) {
            assertTrue(buttonLine > 1, "button must be on a wrapped line");
        }

        LineMetrics previous = computeLineMetrics(List.of(lines.get(buttonLine - 1))).getFirst();
        LineMetrics current = computeLineMetrics(List.of(lines.get(buttonLine))).getFirst();
        LineMetrics next = computeLineMetrics(List.of(lines.get(buttonLine + 1))).getFirst();
        Bounds buttonBounds = button.getParent().getParent().sceneToLocal(button.localToScene(button.getLayoutBounds()));
        double buttonBaseline = buttonBounds.getMinY() + button.getBaselineOffset();
        assertAll(
                () -> assertTrue(buttonBounds.getHeight() > 0.0, "button must have a positive rendered height"),
                () -> assertEquals(button.prefHeight(-1), buttonBounds.getHeight(), 0.75, "button must be sized to its preferred height"),
                () -> assertEquals(current.baseline(), buttonBaseline, 0.75, "button and text baselines must align"),
                () -> assertTrue(buttonBounds.getMinY() >= previous.bottom() - 0.75,
                        "button overlaps previous text line: button top=" + buttonBounds.getMinY() + ", previous bottom=" + previous.bottom()),
                () -> assertTrue(buttonBounds.getMaxY() <= next.top() + 0.75,
                        "button overlaps next text line: button bottom=" + buttonBounds.getMaxY() + ", next top=" + next.top()),
                () -> assertTrue(buttonBounds.getMinY() >= -0.75 && buttonBounds.getMaxY() <= layout.height() + 0.75,
                        "button must fit within rendered content height")
        );
    }

    private static void assertInlineAnchorsUseLineMetrics(TextPane control) {
        control.setWrapText(false);
        control.setPrefWidth(640);
        control.setMinWidth(640);
        control.setMaxWidth(640);

        addToScene(control);

        RichTextPaneLayoutHelper.Layout<?> layout = control.createLayout(control.getWidth());
        List<LineMetrics> lineMetrics = computeLineMetrics(layout.renderLines());
        List<?> placements = layout.placements();

        assertEquals(VAnchor.values().length, placements.size(), "expected one inline node placement per vAnchor");

        EnumSet<VAnchor> anchorsSeen = EnumSet.noneOf(VAnchor.class);
        for (Object placement : placements) {
            Node node = (Node) placementValue(placement, "node");
            VAnchor anchor = (VAnchor) placementValue(placement, "vAnchor");
            anchorsSeen.add(anchor);

            double lineTop = asDouble(placementValue(placement, "y"));
            LineMetrics metrics = findLineMetrics(lineMetrics, lineTop);
            assertNotNull(metrics, "unable to resolve line metrics for inline node");

            node.applyCss();
            node.autosize();
            double nodeHeight = Math.max(node.prefHeight(-1), node.getLayoutBounds().getHeight());
            double baselineOffset = node.getBaselineOffset();
            double actualY = computeInlineNodeY(placement, nodeHeight, baselineOffset);

            double configuredDescent = asDouble(placementValue(placement, "descent"));
            double inlineDescent = Double.isFinite(configuredDescent) ? Math.max(0.0, configuredDescent) : 0.0;
            double expectedY = switch (anchor) {
                case TOP -> metrics.top();
                case BOTTOM -> metrics.bottom() - nodeHeight;
                case MIDDLE -> metrics.center() - nodeHeight / 2.0;
                case BASELINE -> metrics.baseline() - (nodeHeight - inlineDescent);
            };

            assertEquals(expectedY, actualY, 0.75, "incorrect inline node y for vAnchor=" + anchor);
        }

        assertEquals(EnumSet.allOf(VAnchor.class), anchorsSeen, "missing inline node anchor(s)");
    }

    private static RichText createMixedFontInlineAnchorText() {
        RichTextBuilderFx builder = new RichTextBuilderFx();
        Style big = Style.create("big-inline-anchor-test", Map.entry(Style.FONT_SIZE, 30f));
        Image image = createTestImage(32, 18);

        VAnchor[] anchors = VAnchor.values();
        for (int i = 0; i < anchors.length; i++) {
            VAnchor anchor = anchors[i];
            builder.append("line ").append(anchor.name()).append(": ");
            builder.push(big).append("BIG").pop(big);
            builder.append(" inline ");
            builder.appendImage(image, 28f, 14f, anchor);
            builder.append(" tail");
            if (i < anchors.length - 1) {
                builder.append('\n');
            }
        }

        return builder.toRichText();
    }

    private static RichText createTableText() {
        RichTextBuilder builder = new RichTextBuilder();
        appendTableCell(builder, 1, 0, true, 0, "Name");
        appendTableCell(builder, 1, 0, true, 1, "Value");
        appendTableRowEnd(builder, 1, 0, true);
        appendTableCell(builder, 1, 1, false, 0, "first");
        appendTableCell(builder, 1, 1, false, 1, "one");
        appendTableRowEnd(builder, 1, 1, false);
        return builder.toRichText();
    }

    private static RichText createWideTableText() {
        RichTextBuilder builder = new RichTextBuilder();
        appendTableCell(builder, 1, 0, true, 0, "ID");
        appendTableCell(builder, 1, 0, true, 1, "Description");
        appendTableRowEnd(builder, 1, 0, true);
        appendTableCell(builder, 1, 1, false, 0, "7");
        appendTableCell(builder, 1, 1, false, 1,
                "A long description that must wrap rather than make the table wider than the pane.");
        appendTableRowEnd(builder, 1, 1, false);
        return builder.toRichText();
    }

    private static void appendTableCell(RichTextBuilder builder, int table, int row, boolean header, int column, String value) {
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ID, table);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ROW, row);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER, header);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN, column);
        builder.append(value).append('\t');
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_COLUMN);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ROW);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ID);
    }

    private static void appendTableRowEnd(RichTextBuilder builder, int table, int row, boolean header) {
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ID, table);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_ROW, row);
        builder.push(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER, header);
        builder.append('\n');
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_HEADER);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ROW);
        builder.pop(RichTextTableHelper.ATTRIBUTE_TABLE_ID);
    }

    private static RichText createWrappedInlineRegressionText() {
        RichTextBuilderFx builder = new RichTextBuilderFx();
        builder.append("wrap regression: ");
        builder.append("prefix ".repeat(24));
        builder.appendImage(createTestImage(96, 48));
        builder.append(" suffix");
        return builder.toRichText();
    }

    private static Image createTestImage(int width, int height) {
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean upperLeft = x < width / 2 && y < height / 2;
                argb[y * width + x] = upperLeft ? 0xFF1E88E5 : 0xFF43A047;
            }
        }
        return ImageUtil.getInstance().createImage(width, height, argb);
    }

    private static List<LineMetrics> computeLineMetrics(List<List<FragmentedText.Fragment>> lines) {
        List<LineMetrics> metrics = new ArrayList<>();
        for (List<FragmentedText.Fragment> line : lines) {
            if (line.isEmpty()) {
                continue;
            }

            double top = line.getFirst().y();
            double bottom = line.stream()
                    .mapToDouble(fragment -> fragment.y() + fragment.h())
                    .max()
                    .orElse(top);

            double ascent = line.stream()
                    .filter(fragment -> !isInvisibleInlinePlaceholder(fragment))
                    .mapToDouble(fragment -> fragment.font().getAscent())
                    .max()
                    .orElseGet(() -> line.stream()
                            .mapToDouble(fragment -> fragment.font().getAscent())
                            .max()
                            .orElse(0.0));

            metrics.add(new LineMetrics(top, bottom, top + ascent));
        }
        return metrics;
    }

    private static double firstLineTop(List<List<FragmentedText.Fragment>> lines) {
        for (List<FragmentedText.Fragment> line : lines) {
            if (!line.isEmpty()) {
                return line.getFirst().y();
            }
        }
        return 0.0;
    }

    private static @Nullable LineMetrics findLineMetrics(List<LineMetrics> lines, double top) {
        LineMetrics best = null;
        double bestDelta = Double.MAX_VALUE;
        for (LineMetrics metrics : lines) {
            double delta = Math.abs(metrics.top() - top);
            if (delta < bestDelta) {
                bestDelta = delta;
                best = metrics;
            }
        }
        return bestDelta <= 0.5 ? best : null;
    }

    private static boolean isInvisibleInlinePlaceholder(FragmentedText.Fragment fragment) {
        if (!(fragment.text() instanceof Run run)) {
            return false;
        }
        if (run.toString().indexOf(RichTextBuilderExtBase.INLINE_NODE_MARKER) < 0) {
            return false;
        }
        for (Style style : run.getStyles()) {
            if (style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_FACTORY) != null
                    || style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE) != null) {
                return true;
            }
        }
        return false;
    }

    private static Object placementValue(Object placement, String accessorName) {
        try {
            Method method = placement.getClass().getDeclaredMethod(accessorName);
            method.setAccessible(true);
            return method.invoke(placement);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError("failed to read inline placement accessor: " + accessorName, ex);
        }
    }

    private static double computeInlineNodeY(Object placement, double prefH, double baselineOffset) {
        try {
            Method method = TextPane.class.getDeclaredMethod("computeInlineNodeY", placement.getClass(), double.class, double.class);
            method.setAccessible(true);
            return (double) method.invoke(null, placement, prefH, baselineOffset);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError("failed to invoke TextPane.computeInlineNodeY", ex);
        }
    }

    private static double asDouble(Object value) {
        return ((Number) value).doubleValue();
    }

    private record LineMetrics(double top, double bottom, double baseline) {
        double center() {
            return (top + bottom) / 2.0;
        }
    }
}
