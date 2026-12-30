package com.dua3.utility.ui;

import com.dua3.utility.data.Color;
import com.dua3.utility.text.FragmentedText;
import com.dua3.utility.text.Run;
import com.dua3.utility.text.Style;

import java.util.List;
import java.util.function.Predicate;

/**
 * Shared rich-text rendering helpers for toolkit-specific controls.
 */
public final class RichTextRenderer {

    private RichTextRenderer() {
        // utility class
    }

    /**
     * Renders fragment lines using the current {@link Graphics} state.
     *
     * @param graphics graphics target
     * @param lines fragmented lines
     */
    public static void renderFragmentLines(Graphics graphics, List<List<FragmentedText.Fragment>> lines) {
        renderFragmentLines(graphics, lines, fragment -> false);
    }

    /**
     * Renders fragment lines using the current {@link Graphics} state.
     *
     * <p>Fragments matching {@code excludedFromBaseline} are still rendered, but are ignored when
     * computing the shared line baseline.
     *
     * @param graphics graphics target
     * @param lines fragmented lines
     * @param excludedFromBaseline predicate selecting fragments to exclude from baseline computation
     */
    public static void renderFragmentLines(
            Graphics graphics,
            List<List<FragmentedText.Fragment>> lines,
            Predicate<FragmentedText.Fragment> excludedFromBaseline
    ) {
        renderFragmentLines(graphics, lines, excludedFromBaseline, 1.0f);
    }

    /**
     * Renders fragment lines and scales inline border widths to the display.
     *
     * @param graphics graphics target
     * @param lines fragmented lines
     * @param excludedFromBaseline predicate selecting fragments to exclude from baseline computation
     * @param displayScale logical-to-display scale
     */
    public static void renderFragmentLines(
            Graphics graphics,
            List<List<FragmentedText.Fragment>> lines,
            Predicate<FragmentedText.Fragment> excludedFromBaseline,
            float displayScale
    ) {
        for (List<FragmentedText.Fragment> line : lines) {
            double lineBaseline = line.stream()
                    .filter(excludedFromBaseline.negate())
                    .mapToDouble(fragment -> fragment.font().getAscent())
                    .max()
                    .orElseGet(() -> line.stream()
                            .mapToDouble(fragment -> fragment.font().getAscent())
                            .max()
                            .orElse(0.0));

            for (FragmentedText.Fragment fragment : line) {
                graphics.setFont(fragment.font());
                graphics.drawText(
                        fragment.text().toString(),
                        fragment.x(),
                        (float) (fragment.y() + lineBaseline),
                        HAnchor.LEFT,
                        VAnchor.BASELINE
                );
                if (!excludedFromBaseline.test(fragment)) {
                    renderInlineBorder(graphics, fragment, displayScale);
                }
            }
        }
    }

    private static void renderInlineBorder(Graphics graphics, FragmentedText.Fragment fragment, float displayScale) {
        if (!(fragment.text() instanceof Run run)) {
            return;
        }
        for (Style style : run.getStyles().reversed()) {
            if (style.get("inline-border-width") instanceof Number width
                    && style.get("inline-border-color") instanceof Color color) {
                float w = Math.min(width.floatValue() * displayScale, Math.min(fragment.w(), fragment.h()));
                if (Float.isFinite(w) && w > 0.0f) {
                    graphics.setStroke(color, w);
                    graphics.strokeRect(fragment.x() + w / 2, fragment.y() + w / 2, fragment.w() - w, fragment.h() - w);
                }
                return;
            }
        }
    }
}
