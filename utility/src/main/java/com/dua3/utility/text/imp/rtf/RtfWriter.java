package com.dua3.utility.text.imp.rtf;

import com.dua3.utility.data.Color;
import com.dua3.utility.data.Image;
import com.dua3.utility.data.ImageUtil;
import com.dua3.utility.data.Pair;
import com.dua3.utility.data.RGBColor;
import com.dua3.utility.lang.LangUtil;
import com.dua3.utility.math.MathUtil;
import com.dua3.utility.text.AttributeBasedConverter;
import com.dua3.utility.text.FontDef;
import com.dua3.utility.text.RichText;
import com.dua3.utility.text.RichTextBuilderExtBase;
import com.dua3.utility.text.RichTextBuilderExtBase.ButtonData;
import com.dua3.utility.text.RichTextBuilderExtBase.HyperlinkData;
import com.dua3.utility.text.RichTextList;
import com.dua3.utility.text.Run;
import com.dua3.utility.text.Style;
import com.dua3.utility.text.TextUtil;
import com.dua3.utility.text.ToRichText;
import com.dua3.utility.ui.InlineNode;
import com.dua3.utility.ui.RichTextTableHelper;
import com.dua3.utility.ui.RichTextTableHelper.Cell;
import com.dua3.utility.ui.RichTextTableHelper.Row;
import com.dua3.utility.ui.RichTextTableHelper.Table;
import com.dua3.utility.ui.VAnchor;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Writes {@link RichText} as RTF.
 */
public final class RtfWriter extends AttributeBasedConverter<String> {
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    /*
     * RTF control words may only contain letters. This deliberately uses a
     * private, unknown destination so compliant readers ignore the metadata.
     */
    private static final String STYLE_NAME_METADATA_COMMAND = "duastyles";
    private static final String STYLE_NAME_METADATA_PREFIX = "DUA3STYLES:";
    private static final double TWIPS_PER_PIXEL = 15.0;
    private static final double POINTS_PER_TWIP = 1.0 / 20.0;
    private static final double TWIPS_PER_POINT = 20.0;
    private static final double POINTS_PER_PIXEL = 0.75;
    private static final double DEFAULT_FONT_SIZE_PT = 12.0;
    private static final double DEFAULT_ASCENT_RATIO = 0.8;
    private static final double DEFAULT_DESCENT_RATIO = 0.2;
    private static final int DEFAULT_TABLE_WIDTH_TWIPS = 8640;
    private static final int TABLE_HALF_CELL_GAP_TWIPS = 90;
    private static final int LIST_HANGING_INDENT_TWIPS = 360;
    private static final int MAX_LIST_LEVELS = 9;
    private static final Base64.Encoder STYLE_NAMES_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private final Map<String, Integer> fontIndexByName;
    private final Map<Color, Integer> colorIndexByColor;
    private final List<ListDefinition> lists = new ArrayList<>();
    private final Map<RichTextList.Item, ListDefinition> listByItem = new HashMap<>();

    private RtfWriter(RichText text) {
        LinkedHashMap<String, Integer> fonts = new LinkedHashMap<>();
        LinkedHashMap<Color, Integer> colors = new LinkedHashMap<>();

        ListDefinition currentList = null;
        for (Run run : text) {
            FontDef fontDef = run.getFontDef();

            String family = fontDef.getFamily();
            if (family != null && !family.isBlank()) {
                fonts.computeIfAbsent(family, key -> fonts.size() + 1);
            }

            Color color = fontDef.getColor();
            if (color != null) {
                colors.computeIfAbsent(color, key -> colors.size() + 1);
            }
            Color backgroundColor = normalizeBackgroundColor(fontDef.getBackgroundColor());
            if (backgroundColor != null) {
                colors.computeIfAbsent(backgroundColor, key -> colors.size() + 1);
            }
            RichTextList.Item item = RichTextList.item(run).orElse(null);
            if (item != null && !listByItem.containsKey(item) && RichTextList.hasContent(run)) {
                if (currentList == null || !currentList.accepts(item)) {
                    currentList = new ListDefinition(lists.size() + 1, item);
                    lists.add(currentList);
                }
                currentList.add(item, indentationTwips(run));
                listByItem.put(item, currentList);
            }
        }

        this.fontIndexByName = Map.copyOf(fonts);
        this.colorIndexByColor = Map.copyOf(colors);
    }

    private static final class ListDefinition {
        private final int id;
        private final RichTextList.Item first;
        private final RichTextList root;
        private final Map<Integer, ListLevel> levels = new HashMap<>();
        private int deepestLevel;

        private ListDefinition(int id, RichTextList.Item first) {
            this.id = id;
            this.first = first;
            this.root = first.path().getFirst().list();
        }

        private boolean accepts(RichTextList.Item item) {
            if (item.path().getFirst().list() != root) {
                return false;
            }
            ListLevel level = levels.get(listLevel(item));
            if (level == null || level.previous.list() == item.list()) {
                return true;
            }
            if (level.first.list().ordered() != item.list().ordered()) {
                return false;
            }
            // RTF restarts a lower level when the containing item advances.
            return !item.list().ordered() || (item.number() == level.first.number()
                    && !Objects.equals(level.previous.list().parent(), item.list().parent()));
        }

        private void add(RichTextList.Item item, int markerIndent) {
            int depth = listLevel(item);
            deepestLevel = Math.max(deepestLevel, depth);
            ListLevel level = levels.computeIfAbsent(depth, key -> new ListLevel(item, markerIndent));
            level.previous = item;
            level.hangingIndent = Math.max(level.hangingIndent, item.marker().length() * 120);
        }
    }

    private static final class ListLevel {
        private final RichTextList.Item first;
        private final int markerIndent;
        private RichTextList.Item previous;
        private int hangingIndent = LIST_HANGING_INDENT_TWIPS;

        private ListLevel(RichTextList.Item first, int markerIndent) {
            this.first = first;
            this.previous = first;
            this.markerIndent = markerIndent;
        }

        private int textIndent() {
            return markerIndent + hangingIndent;
        }
    }

    private static int listLevel(RichTextList.Item item) {
        return Math.min(item.depth(), MAX_LIST_LEVELS) - 1;
    }

    /**
     * Convert rich text to RTF.
     *
     * @param text the text to convert
     * @return the generated RTF string
     */
    public static String write(ToRichText text) {
        RichText source = text.toRichText();
        return new RtfWriter(source).convert(source);
    }

    @Override
    protected AttributeBasedConverterImpl<String> createConverter() {
        return new RtfWriterImpl();
    }

    private final class RtfWriterImpl extends AttributeBasedConverterImpl<String> {
        private final StringBuilder buffer;
        private final Set<RichTextList.Item> exportedItems = new HashSet<>();
        private boolean closed;

        private RtfWriterImpl() {
            super(Map.of());
            this.buffer = new StringBuilder(256);
            appendHeader();
        }

        @Override
        protected String get() {
            if (!closed) {
                buffer.append('}');
                closed = true;
            }
            return buffer.toString();
        }

        @Override
        protected void apply(Map<String, Pair<@Nullable Object, @Nullable Object>> changedAttributes) {
            // not used; this implementation writes one self-contained group per run
        }

        @Override
        protected void appendChars(CharSequence s) {
            appendEscapedText(buffer, s);
        }

        @Override
        protected AttributeBasedConverterImpl<String> append(ToRichText text) {
            RichText source = text.toRichText();
            List<Table> tables = RichTextTableHelper.tablesForExport(source);
            if (tables.isEmpty()) {
                appendRuns(source);
                return this;
            }

            int position = 0;
            for (Table table : tables) {
                if (position < table.start()) {
                    appendRuns(source.subSequence(position, table.start()));
                    finishParagraphBeforeTable(source, position, table.start());
                }
                appendTable(table);
                position = table.end();
            }
            if (position < source.length()) {
                appendRuns(source.subSequence(position));
            }
            return this;
        }

        private void appendRuns(RichText text) {
            if (lists.isEmpty()) {
                text.forEach(run -> appendRun(run, true));
                return;
            }
            var lineEnds = TextUtil.PATTERN_LINE_END.matcher(text);
            int start = 0;
            while (lineEnds.find()) {
                appendParagraph(text.subSequence(start, lineEnds.start()));
                appendControlWord("par");
                start = lineEnds.end();
            }
            if (start < text.length()) {
                appendParagraph(text.subSequence(start));
            }
        }

        private void appendParagraph(RichText paragraph) {
            appendControlWord("pard");
            RichTextList.Item item = RichTextList.firstItem(paragraph).orElse(null);
            if (item == null) {
                paragraph.forEach(run -> {
                    if (!RichTextList.isMarker(run)) {
                        appendRun(run, true);
                    }
                });
                return;
            }

            ListDefinition definition = listByItem.get(item);
            int depth = listLevel(item);
            ListLevel level = definition.levels.get(depth);
            int textIndent = level.textIndent();
            if (exportedItems.add(item)) {
                appendControlWord("ls", definition.id);
                appendControlWord("ilvl", depth);
                appendControlWord("fi", -level.hangingIndent);
                appendControlWord("jclisttab");
                appendControlWord("tx", textIndent);
                appendControlWord("li", textIndent);
                buffer.append("{\\listtext ");
                appendEscapedText(buffer, item.marker());
                buffer.append("\\tab }");
            } else {
                appendControlWord("li", textIndent);
            }
            for (Run run : paragraph) {
                if (!RichTextList.isMarker(run)) {
                    appendRun(run, false);
                }
            }
        }

        private void finishParagraphBeforeTable(RichText source, int start, int end) {
            // Ensure text preceding the table does not become part of its first cell.
            for (int i = end - 1; i >= start; i--) {
                switch (source.charAt(i)) {
                    case RichText.SPLIT_MARKER -> {/* ignore */}
                    case '\r', '\n' -> {
                        return;
                    }
                    default -> {
                        appendControlWord("par");
                        return;
                    }
                }
            }
        }

        private void appendTable(Table table) {
            for (Row row : table.rows()) {
                appendControlWord("trowd");
                appendControlWord("trgaph", TABLE_HALF_CELL_GAP_TWIPS);
                appendControlWord("trleft", 0);
                if (row.header()) {
                    appendControlWord("trhdr");
                }

                int columns = row.cells().size();
                int tableWidth = Math.max(DEFAULT_TABLE_WIDTH_TWIPS, columns);
                for (int column = 1; column <= columns; column++) {
                    appendControlWord("cellx", (int) ((long) tableWidth * column / columns));
                }

                for (Cell cell : row.cells()) {
                    appendControlWord("pard");
                    appendControlWord("intbl");
                    appendControlWord(switch (cell.alignment()) {
                        case NONE, LEFT -> "ql";
                        case CENTER -> "qc";
                        case RIGHT -> "qr";
                    });
                    if (!cell.text().isEmpty()) {
                        cell.text().forEach(run -> appendRun(run, true));
                    }
                    appendControlWord("cell");
                }
                appendControlWord("row");
            }
            appendControlWord("pard");
        }

        private void appendHeader() {
            buffer.append("{\\rtf1\\ansi\\deff0");

            buffer.append("{\\fonttbl");
            buffer.append("{\\f0 ;}");
            for (Map.Entry<String, Integer> entry : fontEntries()) {
                buffer.append("{\\f").append(entry.getValue()).append(' ');
                appendEscapedText(buffer, entry.getKey());
                buffer.append(";}");
            }
            buffer.append('}');

            buffer.append("{\\colortbl ;");
            for (Map.Entry<Color, Integer> entry : colorEntries()) {
                RGBColor color = entry.getKey().toRGBColor();
                buffer.append("\\red").append(color.r())
                        .append("\\green").append(color.g())
                        .append("\\blue").append(color.b())
                        .append(';');
            }
            buffer.append('}');

            appendListTables();
            buffer.append("\\pard ");
        }

        private void appendListTables() {
            if (lists.isEmpty()) {
                return;
            }
            buffer.append("{\\*\\listtable");
            for (ListDefinition definition : lists) {
                List<RichTextList.Item> path = definition.first.path();
                buffer.append("{\\list\\listtemplateid").append(definition.id);
                if (definition.deepestLevel == 0) {
                    buffer.append("\\listsimple1");
                }
                int levels = definition.deepestLevel == 0 ? 1 : MAX_LIST_LEVELS;
                int fallbackIndent = definition.levels.get(definition.deepestLevel).markerIndent;
                for (int i = 0; i < levels; i++) {
                    ListLevel level = definition.levels.get(i);
                    if (level == null) {
                        level = new ListLevel(path.get(Math.min(i, path.size() - 1)), fallbackIndent);
                    }
                    appendListLevel(level, i);
                }
                buffer.append("{\\listname ;}\\listid").append(definition.id).append('}');
            }
            buffer.append("}{\\*\\listoverridetable");
            for (ListDefinition definition : lists) {
                buffer.append("{\\listoverride\\listid").append(definition.id)
                        .append("\\listoverridecount0\\ls").append(definition.id).append('}');
            }
            buffer.append('}');
        }

        private void appendListLevel(ListLevel style, int level) {
            RichTextList.Item item = style.first;
            int numberFormat = item.list().ordered() ? 0 : 23;
            buffer.append("{\\listlevel\\levelnfc").append(numberFormat)
                    .append("\\levelnfcn").append(numberFormat)
                    .append("\\leveljc0\\leveljcn0\\levelfollow0\\levelstartat")
                    .append(item.list().ordered() ? item.number() : 1);
            if (item.list().ordered()) {
                buffer.append("{\\leveltext\\'02\\'0").append(level).append(".;}{\\levelnumbers\\'01;}");
            } else {
                buffer.append("{\\leveltext\\'01\\u8226 ?;}{\\levelnumbers;}");
            }
            buffer.append("\\fi").append(-style.hangingIndent)
                    .append("\\li").append(style.textIndent())
                    .append("\\jclisttab\\tx").append(style.textIndent())
                    .append('}');
        }

        private void appendRun(Run run, boolean writeIndent) {
            buffer.append('{');
            appendStyleNameMetadata(run);

            if (writeIndent) {
                appendControlWord("li", indentationTwips(run));
            }

            FontDef fontDef = run.getFontDef();

            String family = fontDef.getFamily();
            if (family != null && !family.isBlank()) {
                int fontIndex = fontIndexByName.getOrDefault(family, 0);
                appendControlWord("f", fontIndex);
            }

            Float size = fontDef.getSize();
            if (size != null && size > 0.0f) {
                appendControlWord("fs", Math.max(1, Math.round(size * 2.0f)));
            }

            Color color = fontDef.getColor();
            if (color != null) {
                int colorIndex = colorIndexByColor.getOrDefault(color, 0);
                appendControlWord("cf", colorIndex);
            }
            Color backgroundColor = normalizeBackgroundColor(fontDef.getBackgroundColor());
            if (backgroundColor != null) {
                int colorIndex = colorIndexByColor.getOrDefault(backgroundColor, 0);
                appendControlWord("highlight", colorIndex);
            }

            if (Boolean.TRUE.equals(fontDef.getBold())) {
                appendControlWord("b");
            }
            if (Boolean.TRUE.equals(fontDef.getItalic())) {
                appendControlWord("i");
            }
            if (Boolean.TRUE.equals(fontDef.getUnderline())) {
                appendControlWord("ul");
            }
            if (Boolean.TRUE.equals(fontDef.getStrikeThrough())) {
                appendControlWord("strike");
            }

            appendRunContent(run, fontDef);
            buffer.append('}');
        }

        private void appendStyleNameMetadata(Run run) {
            String encodedStyleNames = encodeStyleNames(run.getStyles());
            if (encodedStyleNames.isEmpty()) {
                return;
            }

            buffer.append("{\\*\\")
                    .append(STYLE_NAME_METADATA_COMMAND)
                    .append(' ')
                    .append(STYLE_NAME_METADATA_PREFIX)
                    .append(encodedStyleNames)
                    .append('}');
        }

        private void appendRunContent(Run run, FontDef fontDef) {
            InlineButtonExportData buttonData = findInlineButtonExportData(run);
            if (buttonData != null) {
                appendHyperlinkRunContent(run, buttonData.target(), buttonData.text());
                return;
            }

            InlineHyperlinkExportData hyperlinkData = findInlineHyperlinkExportData(run);
            if (hyperlinkData != null) {
                appendHyperlinkRunContent(run, hyperlinkData.target(), hyperlinkData.text());
                return;
            }

            InlineImageExportData imageData = findInlineImageExportData(run);
            if (imageData == null) {
                appendChars(run);
                return;
            }

            int length = run.length();
            int segmentStart = 0;
            for (int i = 0; i < length; i++) {
                char ch = run.charAt(i);
                if (ch == RichTextBuilderExtBase.INLINE_NODE_MARKER) {
                    if (segmentStart < i) {
                        appendEscapedText(buffer, run.subSequence(segmentStart, i));
                    }
                    if (!appendPicture(imageData, fontDef)) {
                        appendEscapedCodePoint(buffer, ch);
                    }
                    segmentStart = i + 1;
                }
            }

            if (segmentStart < length) {
                appendEscapedText(buffer, run.subSequence(segmentStart, length));
            }
        }

        private void appendHyperlinkRunContent(Run run, String target, String displayText) {
            int length = run.length();
            int segmentStart = 0;
            boolean hasMarker = false;
            for (int i = 0; i < length; i++) {
                if (run.charAt(i) == RichTextBuilderExtBase.INLINE_NODE_MARKER) {
                    hasMarker = true;
                    if (segmentStart < i) {
                        appendEscapedText(buffer, run.subSequence(segmentStart, i));
                    }
                    appendHyperlinkField(target, displayText);
                    segmentStart = i + 1;
                }
            }

            if (!hasMarker) {
                appendHyperlinkField(target, run.toString());
                return;
            }

            if (segmentStart < length) {
                appendEscapedText(buffer, run.subSequence(segmentStart, length));
            }
        }

        private static @Nullable InlineButtonExportData findInlineButtonExportData(Run run) {
            String text = run.toString();
            List<Style> styles = run.getStyles();
            for (int i = styles.size() - 1; i >= 0; i--) {
                Style style = styles.get(i);
                InlineNode<?> fromFactory = evaluateInlineNodeFactory(style, text);
                InlineButtonExportData data = toInlineButtonExportData(fromFactory);
                if (data != null) {
                    return data;
                }
                Object value = style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE);
                data = value instanceof InlineNode<?> inlineNode ? toInlineButtonExportData(inlineNode) : null;
                if (data != null) {
                    return data;
                }
            }
            return null;
        }

        private static @Nullable InlineButtonExportData toInlineButtonExportData(@Nullable InlineNode<?> inlineNode) {
            if (inlineNode == null) {
                return null;
            }

            if (RichTextBuilderExtBase.INLINE_NODE_MIME_TYPE_BUTTON.equals(inlineNode.getMimeType())) {
                ButtonData data = RichTextBuilderExtBase.decodeInlineButtonData(inlineNode.getData());
                String displayText = buttonDisplayText(inlineNode, data);
                if (displayText.isBlank()) {
                    return null;
                }
                String target = data.target().isBlank()
                        ? RichTextBuilderExtBase.createInlineButtonFallbackUri(displayText).toString()
                        : data.target();
                return new InlineButtonExportData(target, displayText);
            }

            String wrappedType = inlineNode.getWrapped().getClass().getName();
            if (!"javafx.scene.control.Button".equals(wrappedType)) {
                return null;
            }

            String textFromData = new String(inlineNode.getData(), StandardCharsets.UTF_8);
            String displayText = textFromData.isBlank() ? extractHyperlinkTextReflectively(inlineNode.getWrapped()) : textFromData;
            if (displayText.isBlank()) {
                return null;
            }
            return new InlineButtonExportData(
                    RichTextBuilderExtBase.createInlineButtonFallbackUri(displayText).toString(),
                    displayText
            );
        }

        private void appendHyperlinkField(String target, CharSequence displayText) {
            String resolvedTarget = target.isBlank() ? displayText.toString() : target;
            String resolvedDisplayText = displayText.isEmpty() ? resolvedTarget : displayText.toString();

            buffer.append("{\\field{\\*\\fldinst HYPERLINK \"");
            appendEscapedFieldInstructionLiteral(buffer, resolvedTarget);
            buffer.append("\"}{\\fldrslt ");
            appendEscapedText(buffer, resolvedDisplayText);
            buffer.append("}}");
        }

        private static @Nullable InlineHyperlinkExportData findInlineHyperlinkExportData(Run run) {
            String text = run.toString();
            List<Style> styles = run.getStyles();
            for (int i = styles.size() - 1; i >= 0; i--) {
                Style style = styles.get(i);
                InlineNode<?> fromFactory = evaluateInlineNodeFactory(style, text);
                InlineHyperlinkExportData data = toInlineHyperlinkExportData(fromFactory);
                if (data != null) {
                    return data;
                }
                Object value = style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE);
                data = value instanceof InlineNode<?> inlineNode ? toInlineHyperlinkExportData(inlineNode) : null;
                if (data != null) {
                    return data;
                }
            }
            return null;
        }

        private static @Nullable InlineHyperlinkExportData toInlineHyperlinkExportData(@Nullable InlineNode<?> inlineNode) {
            if (inlineNode == null) {
                return null;
            }

            if (RichTextBuilderExtBase.INLINE_NODE_MIME_TYPE_HYPERLINK.equals(inlineNode.getMimeType())) {
                HyperlinkData data = RichTextBuilderExtBase.decodeInlineHyperlinkData(inlineNode.getData());
                String displayText = hyperlinkDisplayText(inlineNode, data);
                String target = data.target().isBlank() ? displayText : data.target();
                if (!target.isBlank()) {
                    return new InlineHyperlinkExportData(target, displayText);
                }
                return null;
            }

            String wrappedType = inlineNode.getWrapped().getClass().getName();
            if (!"javafx.scene.control.Hyperlink".equals(wrappedType)) {
                return null;
            }

            String textFromData = new String(inlineNode.getData(), StandardCharsets.UTF_8);
            String displayText = textFromData.isBlank() ? extractHyperlinkTextReflectively(inlineNode.getWrapped()) : textFromData;
            if (displayText.isBlank()) {
                return null;
            }
            return new InlineHyperlinkExportData(displayText, displayText);
        }

        private static String hyperlinkDisplayText(InlineNode<?> inlineNode, HyperlinkData data) {
            Object wrapped = inlineNode.getWrapped();
            if (wrapped instanceof CharSequence cs && !cs.isEmpty()) {
                return cs.toString();
            }
            return data.text().isBlank() ? data.target() : data.text();
        }

        private static String buttonDisplayText(InlineNode<?> inlineNode, ButtonData data) {
            Object wrapped = inlineNode.getWrapped();
            if (wrapped instanceof CharSequence cs && !cs.isEmpty()) {
                return cs.toString();
            }
            return data.text().isBlank() ? data.target() : data.text();
        }

        private static String extractHyperlinkTextReflectively(Object wrapped) {
            try {
                Object value = wrapped.getClass().getMethod("getText").invoke(wrapped);
                return value == null ? "" : value.toString();
            } catch (ReflectiveOperationException ex) {
                return "";
            }
        }

        private static @Nullable InlineImageExportData findInlineImageExportData(Run run) {
            String text = run.toString();
            List<Style> styles = run.getStyles();
            for (int i = styles.size() - 1; i >= 0; i--) {
                Style style = styles.get(i);
                InlineNode<?> fromFactory = evaluateInlineNodeFactory(style, text);
                if (fromFactory != null) {
                    return new InlineImageExportData(
                            fromFactory,
                            style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_V_ANCHOR) instanceof VAnchor vAnchor ? vAnchor : null,
                            toDouble(style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_DESCENT)),
                            toDouble(style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_MAX_WIDTH)),
                            toDouble(style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_MAX_HEIGHT))
                    );
                }
                Object value = style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE);
                if (value instanceof InlineNode<?> inlineNode) {
                    return new InlineImageExportData(
                            inlineNode,
                            style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_V_ANCHOR) instanceof VAnchor vAnchor ? vAnchor : null,
                            toDouble(style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_DESCENT)),
                            toDouble(style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_MAX_WIDTH)),
                            toDouble(style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_MAX_HEIGHT))
                    );
                }
            }
            return null;
        }

        private static @Nullable Double toDouble(@Nullable Object value) {
            if (value instanceof Number n) {
                double v = n.doubleValue();
                return Double.isFinite(v) ? v : null;
            }
            return null;
        }

        private static @Nullable InlineNode<?> evaluateInlineNodeFactory(Style style, String text) {
            Object factory = style.get(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE_FACTORY);
            if (!(factory instanceof Function<?, ?> f)) {
                return null;
            }

            try {
                @SuppressWarnings("unchecked")
                Function<String, ?> fn = (Function<String, ?>) f;
                Object value = fn.apply(text);
                return value instanceof InlineNode<?> inlineNode ? inlineNode : null;
            } catch (RuntimeException ex) {
                return null;
            }
        }

        private boolean appendPicture(InlineImageExportData imageData, FontDef fontDef) {
            Image image = toImage(imageData.inlineNode());
            if (image == null) {
                return false;
            }

            var imageSize = imageData.inlineNode().getImageSize();
            byte[] png = encodeImageAsPng(image, imageSize);
            if (png.length == 0) {
                return false;
            }

            int nativeWidth = Math.max(1, image.width());
            int nativeHeight = Math.max(1, image.height());
            PictureTarget target = computePictureTarget(nativeWidth, nativeHeight, imageData.maxWidth(), imageData.maxHeight(),
                    imageSize);
            int baselineShiftHalfPoints = computeBaselineShiftHalfPoints(imageData.vAnchor(), imageData.descent(), fontDef, target.displayHeightTwips());

            boolean hasBaselineShift = baselineShiftHalfPoints != 0;
            if (hasBaselineShift) {
                buffer.append('{');
                if (baselineShiftHalfPoints > 0) {
                    appendControlWord("up", baselineShiftHalfPoints);
                } else {
                    appendControlWord("dn", -baselineShiftHalfPoints);
                }
            }

            buffer.append("{\\pict\\pngblip");
            appendControlWord("picw", nativeWidth);
            appendControlWord("pich", nativeHeight);
            appendControlWord("picwgoal", target.widthGoalTwips());
            appendControlWord("pichgoal", target.heightGoalTwips());
            if (target.scaled()) {
                appendControlWord("picscalex", target.scaleXPercent());
                appendControlWord("picscaley", target.scaleYPercent());
            }
            appendHexBytes(buffer, png);
            buffer.append('}');
            if (hasBaselineShift) {
                buffer.append('}');
            }
            return true;
        }

        private static @Nullable Image toImage(InlineNode<?> inlineNode) {
            try {
                return InlineNode.decodeArgbImageData(inlineNode.getData());
            } catch (IllegalArgumentException ignored) {
                Object wrapped = inlineNode.getWrapped();
                return wrapped instanceof Image image ? image : null;
            }
        }

        private static byte[] encodeImageAsPng(Image image, InlineNode.@Nullable ImageSize imageSize) {
            try (ByteArrayOutputStream out = new ByteArrayOutputStream(1024)) {
                var imageUtil = ImageUtil.getInstance();
                if (imageSize == null) {
                    imageUtil.write(image, out, ImageUtil.MIME_TYPE_PNG);
                } else {
                    imageUtil.writePng(image, out, imageSize.dpiX(image.width()), imageSize.dpiY(image.height()));
                }
                return out.toByteArray();
            } catch (IOException | RuntimeException ex) {
                return LangUtil.EMPTY_BYTE_ARRAY;
            }
        }

        private static PictureTarget computePictureTarget(
                int nativeWidth,
                int nativeHeight,
                @Nullable Double maxWidth,
                @Nullable Double maxHeight,
                InlineNode.@Nullable ImageSize imageSize
        ) {
            if (imageSize != null) {
                int widthTwips = Math.max(1, MathUtil.roundToInt(imageSize.width() * TWIPS_PER_PIXEL));
                int heightTwips = Math.max(1, MathUtil.roundToInt(imageSize.height() * TWIPS_PER_PIXEL));
                return new PictureTarget(widthTwips, heightTwips, widthTwips, heightTwips, 100, 100, false);
            }
            double width = nativeWidth;
            double height = nativeHeight;

            boolean hasMaxWidth = maxWidth != null && maxWidth > 0;
            boolean hasMaxHeight = maxHeight != null && maxHeight > 0;
            if (hasMaxWidth || hasMaxHeight) {
                double sx = hasMaxWidth ? maxWidth / nativeWidth : Double.POSITIVE_INFINITY;
                double sy = hasMaxHeight ? maxHeight / nativeHeight : Double.POSITIVE_INFINITY;
                double scale = Math.min(sx, sy);
                if (!Double.isFinite(scale) || scale <= 0.0) {
                    scale = 1.0;
                }
                width = nativeWidth * scale;
                height = nativeHeight * scale;
            }

            int widthGoalTwips = Math.max(1, MathUtil.roundToInt(nativeWidth * TWIPS_PER_PIXEL));
            int heightGoalTwips = Math.max(1, MathUtil.roundToInt(nativeHeight * TWIPS_PER_PIXEL));
            int displayWidthTwips = Math.max(1, MathUtil.roundToInt(width * TWIPS_PER_PIXEL));
            int displayHeightTwips = Math.max(1, MathUtil.roundToInt(height * TWIPS_PER_PIXEL));

            int scaleXPercent = Math.max(1, MathUtil.roundToInt(width * 100.0 / nativeWidth));
            int scaleYPercent = Math.max(1, MathUtil.roundToInt(height * 100.0 / nativeHeight));
            boolean scaled = Math.abs(width - nativeWidth) > 1.0e-6 || Math.abs(height - nativeHeight) > 1.0e-6;
            return new PictureTarget(widthGoalTwips, heightGoalTwips, displayWidthTwips, displayHeightTwips, scaleXPercent, scaleYPercent, scaled);
        }

        private static int computeBaselineShiftHalfPoints(
                @Nullable VAnchor vAnchor,
                @Nullable Double inlineDescent,
                FontDef fontDef,
                int pictureHeightTwips
        ) {
            VAnchor anchor = vAnchor == null ? VAnchor.BASELINE : vAnchor;

            double fontSizePt = ifPositiveOrElse(fontDef.getSize(), DEFAULT_FONT_SIZE_PT);
            double ascentPt = fontSizePt * DEFAULT_ASCENT_RATIO;
            double descentPt = fontSizePt * DEFAULT_DESCENT_RATIO;
            double pictureHeightPt = pictureHeightTwips * POINTS_PER_TWIP;
            double explicitDescentPt = ifPositiveOrElse(inlineDescent, 0.0) * POINTS_PER_PIXEL;

            double deltaDownPt = switch (anchor) {
                case BASELINE -> explicitDescentPt;
                case BOTTOM -> descentPt;
                case TOP -> pictureHeightPt - ascentPt;
                case MIDDLE -> (pictureHeightPt + descentPt - ascentPt) / 2.0;
            };

            double upShiftPt = -deltaDownPt;
            return MathUtil.roundToInt(upShiftPt * 2.0);
        }

        private static double ifPositiveOrElse(@Nullable Number number, double defaultValue) {
            double value = number != null ? number.doubleValue() : 0.0;
            return value > 0.0 ? value : defaultValue;
        }

        private void appendControlWord(String command) {
            buffer.append('\\').append(command).append(' ');
        }

        private void appendControlWord(String command, int value) {
            buffer.append('\\').append(command).append(value).append(' ');
        }

        private List<Map.Entry<String, Integer>> fontEntries() {
            List<Map.Entry<String, Integer>> entries = new ArrayList<>(fontIndexByName.entrySet());
            entries.sort(Map.Entry.comparingByValue());
            return entries;
        }

        private List<Map.Entry<Color, Integer>> colorEntries() {
            List<Map.Entry<Color, Integer>> entries = new ArrayList<>(colorIndexByColor.entrySet());
            entries.sort(Map.Entry.comparingByValue());
            return entries;
        }
    }

    private static int indentationTwips(Run run) {
        int directIndentation = indentationTwips(run.getAttributes().get(Style.TEXT_INDENT_LEFT));
        int styledIndentation = run.getStyles().stream()
                .map(style -> style.get(Style.TEXT_INDENT_LEFT))
                .mapToInt(RtfWriter::indentationTwips)
                .max()
                .orElse(0);
        return Math.max(directIndentation, styledIndentation);
    }

    private static int indentationTwips(@Nullable Object value) {
        return value instanceof Number number
                ? Math.max(0, MathUtil.roundToInt(number.doubleValue() * TWIPS_PER_POINT))
                : 0;
    }

    private static void appendEscapedText(StringBuilder buffer, CharSequence text) {
        int i = 0;
        int length = text.length();
        while (i < length) {
            int codePoint = Character.codePointAt(text, i);
            i += Character.charCount(codePoint);

            switch (codePoint) {
                case RichText.SPLIT_MARKER -> { /* do nothing */ }
                case '\\' -> buffer.append("\\\\");
                case '{' -> buffer.append("\\{");
                case '}' -> buffer.append("\\}");
                case '\t' -> buffer.append("\\tab ");
                // Use a paragraph break so paragraph properties such as \li
                // are applied by word processors to the following paragraph.
                case '\n' -> buffer.append("\\par ");
                case '\r' -> {
                    if (i < length && text.charAt(i) == '\n') {
                        i++;
                    }
                    buffer.append("\\par ");
                }
                default -> appendEscapedCodePoint(buffer, codePoint);
            }
        }
    }

    private static void appendEscapedCodePoint(StringBuilder buffer, int codePoint) {
        if (codePoint >= 0x20 && codePoint <= 0x7E) {
            buffer.append((char) codePoint);
            return;
        }

        if (codePoint <= 0xFFFF) {
            appendUnicodeEscape(buffer, codePoint);
            return;
        }

        char[] surrogates = Character.toChars(codePoint);
        for (char surrogate : surrogates) {
            appendUnicodeEscape(buffer, surrogate);
        }
    }

    private static void appendUnicodeEscape(StringBuilder buffer, int utf16Unit) {
        int signedValue = utf16Unit > 0x7FFF ? utf16Unit - 0x10000 : utf16Unit;
        buffer.append("\\u").append(signedValue).append('?');
    }

    private static void appendEscapedFieldInstructionLiteral(StringBuilder buffer, CharSequence text) {
        int i = 0;
        while (i < text.length()) {
            int codePoint = Character.codePointAt(text, i);
            i += Character.charCount(codePoint);
            switch (codePoint) {
                case '\\' -> buffer.append("\\\\");
                case '{' -> buffer.append("\\{");
                case '}' -> buffer.append("\\}");
                case '"' -> buffer.append("\\\"");
                default -> appendEscapedCodePoint(buffer, codePoint);
            }
        }
    }

    private static void appendHexBytes(StringBuilder buffer, byte[] data) {
        for (byte value : data) {
            int b = value & 0xFF;
            buffer.append(HEX[b >>> 4]).append(HEX[b & 0x0F]);
        }
    }

    private static @Nullable Color normalizeBackgroundColor(@Nullable Color color) {
        if (color == null || color.isTransparent()) {
            return null;
        }
        return color;
    }

    private static String encodeStyleNames(List<Style> styles) {
        StringBuilder joined = new StringBuilder();
        for (Style style : styles) {
            String name = style.name();
            if (!name.isBlank()) {
                if (!joined.isEmpty()) {
                    joined.append('\n');
                }
                joined.append(name);
            }
        }
        if (joined.isEmpty()) {
            return "";
        }
        return STYLE_NAMES_ENCODER.encodeToString(joined.toString().getBytes(StandardCharsets.UTF_8));
    }

    private record InlineImageExportData(
            InlineNode<?> inlineNode,
            @Nullable VAnchor vAnchor,
            @Nullable Double descent,
            @Nullable Double maxWidth,
            @Nullable Double maxHeight
    ) {}

    private record InlineHyperlinkExportData(
            String target,
            String text
    ) {}

    private record InlineButtonExportData(
            String target,
            String text
    ) {}

    private record PictureTarget(
            int widthGoalTwips,
            int heightGoalTwips,
            int displayWidthTwips,
            int displayHeightTwips,
            int scaleXPercent,
            int scaleYPercent,
            boolean scaled
    ) {}
}
