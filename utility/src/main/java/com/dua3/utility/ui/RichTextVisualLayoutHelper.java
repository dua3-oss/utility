package com.dua3.utility.ui;

import com.dua3.utility.text.Font;
import com.dua3.utility.text.FontUtil;
import com.dua3.utility.text.FragmentedText;
import com.dua3.utility.text.RichText;
import com.dua3.utility.text.Run;
import com.dua3.utility.text.Style;
import com.dua3.utility.text.TextMeasurer;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Shared helper for editor visual-line layout and caret hit testing.
 */
public final class RichTextVisualLayoutHelper {

    /**
     * Logical text block corresponding to one source line without the trailing '\n'.
     *
     * @param start start offset in source text
     * @param end end offset in source text
     * @param text detached block text
     * @param indent indentation of block
     */
    public record LogicalBlock(int start, int end, RichText text, double indent) {
        /**
         * Constructs a LogicalBlock representing a segment of text without trailing newline.
         *
         * @param start the start offset in the source text
         * @param end the end offset in the source text
         * @param text the detached block of text
         */
        public LogicalBlock(int start, int end, RichText text) {
            this(start, end, text, 0.0);
        }
    }

    /**
     * Mapping function from layout positions back to source positions.
     */
    @FunctionalInterface
    public interface LayoutToSourcePosition {
        /**
         * Maps a layout position to its corresponding source position.
         *
         * @param layoutPosition the position in the layout to be mapped
         * @return the corresponding source position
         */
        int map(int layoutPosition);
    }

    /**
     * Block layout result used to derive editor visual lines.
     *
     * @param renderLines fragment lines for this block
     * @param height rendered block height
     * @param layoutToSourcePosition layout-to-source position mapper
     */
    public record BlockLayout(
            List<List<FragmentedText.Fragment>> renderLines,
            double height,
            LayoutToSourcePosition layoutToSourcePosition
    ) {
        /**
         * Constructor.
         *
         * @param renderLines fragment lines
         * @param height rendered height
         * @param layoutToSourcePosition mapping callback
         */
        public BlockLayout {
            List<List<FragmentedText.Fragment>> immutableLines = new ArrayList<>(renderLines.size());
            for (List<FragmentedText.Fragment> line : renderLines) {
                immutableLines.add(List.copyOf(line));
            }

            renderLines = List.copyOf(immutableLines);
            height = Math.max(1.0, height);
        }
    }

    private RichTextVisualLayoutHelper() {
        // utility class
    }

    /**
     * Splits text into logical source blocks, preserving empty lines.
     *
     * @param text source text
     * @return immutable list of logical blocks
     */
    public static List<LogicalBlock> splitLogicalBlocks(RichText text) {
        return splitLogicalBlocks(text, 0, text.length(), true);
    }

    private static List<LogicalBlock> splitLogicalBlocks(RichText text, int start, int end, boolean includeLastBlock) {
        List<LogicalBlock> logicalBlocks = new ArrayList<>();
        int lineStart = start;
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == '\n') {
                logicalBlocks.add(logicalBlock(text, lineStart, i));
                lineStart = i + 1;
            }
        }
        if (includeLastBlock) {
            logicalBlocks.add(logicalBlock(text, lineStart, end));
        }
        return List.copyOf(logicalBlocks);
    }

    private static LogicalBlock logicalBlock(RichText text, int start, int end) {
        RichText blockText = RichTextEditUtil.detachedRichText(text.subSequence(start, end));
        return new LogicalBlock(start, end, blockText, paragraphIndent(text, start, end));
    }

    /**
     * Builds visual lines for logical blocks.
     *
     * @param logicalBlocks logical blocks
     * @param defaultLineHeight fallback line height
     * @param blockLayoutFactory layout factory per logical block
     * @return immutable visual lines
     */
    public static List<VisualLine> buildVisualLines(
            List<LogicalBlock> logicalBlocks,
            double defaultLineHeight,
            Function<? super RichText, BlockLayout> blockLayoutFactory
    ) {
        return buildVisualLines(logicalBlocks, defaultLineHeight, FontUtil.getInstance(), blockLayoutFactory);
    }

    /**
     * Builds visual lines for logical blocks using the given font metrics backend.
     *
     * @param logicalBlocks logical blocks
     * @param defaultLineHeight fallback line height
     * @param fontUtil font utility used for glyph metrics
     * @param blockLayoutFactory layout factory per logical block
     * @return immutable visual lines
     */
    public static List<VisualLine> buildVisualLines(
            List<LogicalBlock> logicalBlocks,
            double defaultLineHeight,
            FontUtil fontUtil,
            Function<? super RichText, BlockLayout> blockLayoutFactory
    ) {
        double lineHeight = Math.max(1.0, defaultLineHeight);
        if (logicalBlocks.isEmpty()) {
            return List.of(new VisualLine(0, 0, 0.0, lineHeight, new double[]{0.0}));
        }

        List<VisualLine> lines = new ArrayList<>();
        double yOffset = 0.0;
        for (LogicalBlock block : logicalBlocks) {
            BlockGeometry geometry = measureBlock(block, lineHeight, fontUtil, blockLayoutFactory);
            geometry.appendLines(lines, block.start(), yOffset);
            yOffset += geometry.height();
        }
        return List.copyOf(lines);
    }

    static CachedLayout layout(
            RichText text,
            double widthKey,
            boolean wrapText,
            Font baseFont,
            FontUtil fontUtil,
            Function<? super RichText, BlockLayout> blockLayoutFactory,
            @Nullable CachedLayout previous
    ) {
        if (previous != null && (previous.wrapText() != wrapText
                || Double.compare(previous.visualLines().widthKey(), widthKey) != 0
                || !Objects.equals(previous.visualLines().font(), baseFont))) {
            previous = null;
        }
        if (previous != null && previous.text() == text) {
            return previous;
        }

        // Inline controls can change size independently of their source text.
        boolean reusable = text.runStream().noneMatch(run -> RichTextPaneLayoutHelper.hasInlineNode(run)
                || run.attributes().containsKey(RichTextTableHelper.ATTRIBUTE_TABLE_ID));
        List<PositionedBlock> blocks = new ArrayList<>();
        List<PositionedBlock> suffix = List.of();
        int sourceShift = 0;
        if (reusable && previous != null && previous.reusable()) {
            ChangeRange change = RichTextEditUtil.findChangedRange(previous.text(), text);
            if (change.isEmpty()) {
                return new CachedLayout(text, wrapText, previous.visualLines(), previous.blocks(), true);
            }

            List<PositionedBlock> oldBlocks = previous.blocks();
            int prefixCount = 0;
            // A prefix block includes its terminating newline. A suffix block is only
            // reusable if its preceding newline also matches, including any indent marker.
            while (prefixCount < oldBlocks.size() && oldBlocks.get(prefixCount).end() < change.start()) {
                prefixCount++;
            }
            int suffixStart = oldBlocks.size();
            while (suffixStart > prefixCount && oldBlocks.get(suffixStart - 1).start() > change.endInCurrent()) {
                suffixStart--;
            }
            blocks.addAll(oldBlocks.subList(0, prefixCount));
            suffix = oldBlocks.subList(suffixStart, oldBlocks.size());
            sourceShift = change.endInUpdated() - change.endInCurrent();
        }

        int start = blocks.isEmpty() ? 0 : blocks.getLast().end() + 1;
        int end = suffix.isEmpty() ? text.length() : suffix.getFirst().start() + sourceShift;
        double lineHeight = Math.max(1.0, baseFont.getFontData().height());
        for (LogicalBlock block : splitLogicalBlocks(text, start, end, suffix.isEmpty())) {
            blocks.add(new PositionedBlock(block.start(), block.end(), measureBlock(block, lineHeight, fontUtil, blockLayoutFactory)));
        }
        for (PositionedBlock block : suffix) {
            blocks.add(new PositionedBlock(block.start() + sourceShift, block.end() + sourceShift, block.geometry()));
        }

        List<VisualLine> lines = new ArrayList<>(blocks.size());
        double top = 0.0;
        for (PositionedBlock block : blocks) {
            block.geometry().appendLines(lines, block.start(), top);
            top += block.geometry().height();
        }
        return new CachedLayout(text, wrapText, new VisualLineCache(widthKey, baseFont, lines), List.copyOf(blocks), reusable);
    }

    record CachedLayout(
            RichText text, boolean wrapText, VisualLineCache visualLines, List<PositionedBlock> blocks, boolean reusable
    ) {}

    private record PositionedBlock(int start, int end, BlockGeometry geometry) {}

    private record BlockGeometry(List<VisualLine> localLines, double height) {
        void appendLines(List<VisualLine> lines, int sourceStart, double top) {
            for (VisualLine line : localLines) {
                lines.add(new VisualLine(sourceStart + line.start(), sourceStart + line.end(), top + line.top(),
                        line.height(), line.boundaries()));
            }
        }
    }

    private static BlockGeometry measureBlock(
            LogicalBlock block, double lineHeight, FontUtil fontUtil, Function<? super RichText, BlockLayout> blockLayoutFactory
    ) {
        int length = block.end() - block.start();
        if (length == 0) {
            return new BlockGeometry(List.of(new VisualLine(0, 0, 0.0, lineHeight, new double[]{block.indent()})), lineHeight);
        }

        BlockLayout layout = blockLayoutFactory.apply(block.text());
        List<VisualLine> blockLines = new ArrayList<>(layout.renderLines().size());
        for (List<FragmentedText.Fragment> fragmentLine : layout.renderLines()) {
            VisualLine line = toLocalVisualLine(fragmentLine, layout.layoutToSourcePosition(), fontUtil, lineHeight);
            if (line != null) {
                blockLines.add(line);
            }
        }
        if (blockLines.isEmpty()) {
            blockLines.add(new VisualLine(0, 0, 0.0, lineHeight, new double[]{0.0}));
        } else {
            extendLastLineToBlockEnd(blockLines, length, block.text(), fontUtil);
        }
        return new BlockGeometry(blockLines, Math.max(lineHeight, layout.height()));
    }

    /**
     * Builds hit-test lines directly from positioned fragments without changing their coordinates.
     * The returned positions index the laid-out text, not the original source.
     * Lines without a text range are omitted: an empty run can carry font metrics but its offset is not meaningful.
     *
     * @param renderLines the positioned fragment lines used for rendering
     * @param fontUtil font utility used for glyph metrics
     * @return immutable visual lines in layout coordinates
     */
    public static List<VisualLine> visualLinesFromFragments(
            List<List<FragmentedText.Fragment>> renderLines, FontUtil fontUtil
    ) {
        List<VisualLine> lines = new ArrayList<>(renderLines.size());
        for (var fragments : renderLines) {
            VisualLine line = toLocalVisualLine(fragments, position -> position, fontUtil, 1.0);
            if (line != null && line.length() > 0) {
                lines.add(line);
            }
        }
        return List.copyOf(lines);
    }

    private static double paragraphIndent(RichText text, int start, int end) {
        int index = start < end ? start : start - 1;
        if (index < 0 || index >= text.length()) return 0.0;
        Object value = text.attributesAt(index).get(Style.TEXT_INDENT_LEFT);
        return value instanceof Number number ? number.doubleValue() : 0.0;
    }

    private static void extendLastLineToBlockEnd(List<VisualLine> blockLines, int length, RichText text, FontUtil fontUtil) {
        VisualLine last = blockLines.getLast();
        int missing = length - last.end();
        if (missing <= 0) {
            return;
        }

        double[] extendedBoundaries = Arrays.copyOf(last.boundaries(), last.boundaries().length + missing);
        double x = last.maxX();
        double step = estimateTrailingWhitespaceStep(text, fontUtil);
        for (int i = 0; i < missing; i++) {
            x += step;
            extendedBoundaries[last.boundaries().length + i] = x;
        }

        blockLines.set(blockLines.size() - 1,
                new VisualLine(last.start(), length, last.top(), last.height(), extendedBoundaries));
    }

    private static double estimateTrailingWhitespaceStep(RichText text, FontUtil fontUtil) {
        for (int i = text.length() - 1; i >= 0; i--) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) || ch == '\n') {
                break;
            }
            if (ch == ' ') {
                for (Run run : text) {
                    if (run.getStart() <= i && i < run.getEnd()) {
                        return Math.max(0.0, fontUtil.getTextWidth(" ", fontUtil.getFont(run.getFontDef())));
                    }
                }
            }
        }
        return 0.0;
    }

    /**
     * Resolves source index for a visual point.
     *
     * @param lines visual lines
     * @param x x coordinate
     * @param y y coordinate
     * @return nearest source index
     */
    public static int indexForPoint(List<VisualLine> lines, double x, double y) {
        if (lines.isEmpty()) {
            return 0;
        }

        if (y <= lines.getFirst().top()) {
            return indexForX(lines.getFirst(), 0.0);
        }

        for (VisualLine line : lines) {
            if (y < line.top() + line.height()) {
                return indexForX(line, x);
            }
        }

        return indexForX(lines.getLast(), Double.MAX_VALUE);
    }

    /**
     * Finds visual line index for a caret offset.
     *
     * @param lines visual lines
     * @param caret source caret position
     * @return line index
     */
    public static int lineIndexForCaret(List<VisualLine> lines, int caret) {
        int fallback = lines.size() - 1;
        for (int i = 0; i < lines.size(); i++) {
            VisualLine line = lines.get(i);
            if (caret < line.start()) {
                return Math.max(0, i - 1);
            }

            if (caret <= line.end()) {// At shared boundaries (especially empty lines), prefer the latest matching line
                // so caret positions can resolve to visually empty lines.
                int candidate = i;
                while (candidate + 1 < lines.size()) {
                    VisualLine next = lines.get(candidate + 1);
                    if (caret < next.start() || caret > next.end()) {
                        break;
                    }
                    candidate++;
                }
                return candidate;
            } else {
                fallback = i;
            }
        }
        return fallback;
    }

    /**
     * Returns the caret x coordinate for the given source index in a visual line.
     *
     * @param line visual line
     * @param index source index
     * @return x coordinate
     */
    public static double xForIndex(VisualLine line, int index) {
        int offset = Math.clamp((long) index - line.start(), 0, line.length());
        return line.boundaries()[offset];
    }

    /**
     * Resolves source index for x coordinate in a visual line.
     *
     * @param line visual line
     * @param x x coordinate
     * @return nearest source index
     */
    public static int indexForX(VisualLine line, double x) {
        if (x <= line.minX()) {
            return line.start();
        }
        if (x >= line.maxX()) {
            return line.end();
        }

        double[] boundaries = line.boundaries();
        for (int i = 0; i < line.length(); i++) {
            double midpoint = (boundaries[i] + boundaries[i + 1]) * 0.5;
            if (x < midpoint) {
                return line.start() + i;
            }
        }
        return line.end();
    }

    private static @Nullable VisualLine toLocalVisualLine(
            List<FragmentedText.Fragment> fragmentLine,
            LayoutToSourcePosition layoutToSourcePosition,
            FontUtil fontUtil,
            double defaultLineHeight
    ) {
        if (fragmentLine.isEmpty()) {
            return null;
        }

        double lineTop = fragmentLine.getFirst().y();
        double lineHeight = fragmentLine.stream()
                .mapToDouble(FragmentedText.Fragment::h)
                .max()
                .orElse(defaultLineHeight);
        Map<Integer, Double> sourceBoundaries = new LinkedHashMap<>();

        int lineStart = Integer.MAX_VALUE;
        int lineEnd = Integer.MIN_VALUE;

        Font font = null;
        TextMeasurer measurer = null;
        for (FragmentedText.Fragment fragment : fragmentLine) {
            if (fragment.text() instanceof Run run) {
                if (fragment.font() != font) {
                    font = fragment.font();
                    measurer = fontUtil.getTextMeasurer(fragment.font());
                }
                String s = run.toString();
                int fragmentStart = run.getStart();
                int fragmentEnd = run.getEnd();
                for (int layoutPos = fragmentStart; layoutPos <= fragmentEnd; layoutPos++) {
                    int rel = layoutPos - fragmentStart;
                    double x = fragment.x() + textWidth(measurer, s, rel);
                    int sourcePos = layoutToSourcePosition.map(layoutPos);
                    lineStart = Math.min(lineStart, sourcePos);
                    lineEnd = Math.max(lineEnd, sourcePos);
                    sourceBoundaries.merge(sourcePos, x, Math::min);
                }
            }

        }

        if (lineStart == Integer.MAX_VALUE) {
            return new VisualLine(0, 0, lineTop, Math.max(1.0, lineHeight), new double[]{0.0});
        }

        double[] boundaries = new double[lineEnd - lineStart + 1];
        double x = sourceBoundaries.getOrDefault(lineStart, 0.0);
        for (int sourcePos = lineStart; sourcePos <= lineEnd; sourcePos++) {
            Double mappedX = sourceBoundaries.get(sourcePos);
            if (mappedX != null) {
                x = mappedX;
            }
            boundaries[sourcePos - lineStart] = x;
        }

        return new VisualLine(lineStart, lineEnd, lineTop, Math.max(1.0, lineHeight), boundaries);
    }

    private static double textWidth(TextMeasurer measurer, CharSequence cs, int length) {
        if (length <= 0) {
            return 0.0;
        }
        if (length >= cs.length()) {
            return measurer.measureText(cs.toString()).width();
        }
        return measurer.measureText(cs.subSequence(0, length).toString()).width();
    }

}
