package com.dua3.utility.ui;

import com.dua3.utility.data.Color;
import com.dua3.utility.ui.RichTextTableHelper.Border;
import org.jspecify.annotations.Nullable;

/**
 * Renders geometry created by {@link RichTextTableHelper} using a toolkit-neutral graphics target.
 */
public final class RichTextTableRenderer {

    private RichTextTableRenderer() {
        // utility class
    }

    /**
     * Paints cell backgrounds, grid lines, and rich cell contents in that order.
     *
     * @param graphics graphics target
     * @param layout positioned table geometry
     */
    public static void render(Graphics graphics, RichTextTableHelper.TableLayout layout) {
        for (RichTextTableHelper.RowLayout row : layout.rows()) {
            for (RichTextTableHelper.CellLayout cell : row.cells()) {
                Color background = cell.backgroundColor();
                if (background != null) {
                    graphics.setFill(background);
                    graphics.fillRect(cell.bounds());
                }
            }
        }

        renderGrid(graphics, layout);

        for (RichTextTableHelper.RowLayout row : layout.rows()) {
            for (RichTextTableHelper.CellLayout cell : row.cells()) {
                RichTextRenderer.renderFragmentLines(graphics, cell.fragments());
            }
        }
    }

    private static void renderGrid(Graphics graphics, RichTextTableHelper.TableLayout layout) {
        RichTextTableHelper.Presentation presentation = layout.table().presentation();
        Border outer = presentation.outerBorder();
        Border header = presentation.headerBorder();
        float top = layout.bounds().yMin();
        float bottom = layout.bounds().yMax();
        float left = layout.bounds().xMin();
        float right = layout.bounds().xMax();
        float headerBottom = top;
        for (RichTextTableHelper.RowLayout row : layout.rows()) {
            if (!row.row().header()) {
                break;
            }
            headerBottom = row.bounds().yMax();
        }
        boolean hasHeader = headerBottom > top;

        Border active = null;
        for (RichTextTableHelper.GridLine line : layout.gridLines()) {
            float x = line.x1();
            float y = line.y1();
            if (y == line.y2()) {
                if (hasHeader && y == headerBottom) {
                    active = strokeLine(graphics, active, presentation.headerSeparator(), x, y, line.x2(), line.y2());
                } else if (y == top) {
                    active = strokeLine(graphics, active, hasHeader ? header : outer, x, y, line.x2(), line.y2());
                } else {
                    active = strokeLine(graphics, active, y == bottom ? outer : presentation.horizontalGrid(), x, y, line.x2(), line.y2());
                }
            } else if (x != left && x != right) {
                active = strokeLine(graphics, active, presentation.verticalGrid(), x, y, line.x2(), line.y2());
            } else if (!hasHeader || header.equals(outer)) {
                active = strokeLine(graphics, active, outer, x, y, line.x2(), line.y2());
            } else {
                active = strokeLine(graphics, active, header, x, y, x, headerBottom);
                if (headerBottom < line.y2()) {
                    active = strokeLine(graphics, active, outer, x, headerBottom, x, line.y2());
                }
            }
        }
    }

    private static @Nullable Border strokeLine(
            Graphics graphics, @Nullable Border active, Border border, float x1, float y1, float x2, float y2
    ) {
        if (border.width() <= 0.0f) {
            return active;
        }

        graphics.setStroke(border.color(), border.width());
        graphics.strokeLine(x1, y1, x2, y2);

        return border;
    }
}
