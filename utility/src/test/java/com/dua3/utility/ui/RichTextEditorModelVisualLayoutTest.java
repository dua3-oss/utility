package com.dua3.utility.ui;

import com.dua3.utility.text.Font;
import com.dua3.utility.text.FontUtil;
import com.dua3.utility.text.RichText;
import com.dua3.utility.text.RichTextBuilderExtBase;
import com.dua3.utility.text.Style;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RichTextEditorModelVisualLayoutTest {
    private final FontUtil fontUtil = FontUtil.getInstance();
    private final Font font = fontUtil.getDefaultFont();
    private final List<String> measured = new ArrayList<>();

    @Test
    void remeasuresOnlyTheEditedLineOnTypingBackspaceAndUndo() {
        var model = new RichTextEditorModel("first\nsecond\n\nlast  \n");
        var initial = layout(model, false, 400);

        model.insertText(8, "x");
        var inserted = assertLayout(model, false, 400, "sexcond");
        assertEquals(initial.get(2).start() + 1, inserted.get(2).start());
        assertEquals(initial.getLast().top(), inserted.getLast().top());

        model.deletePreviousChar();
        assertEquals(initial, assertLayout(model, false, 400, "second"));

        model.undo();
        assertEquals(inserted, assertLayout(model, false, 400, "sexcond"));
        model.redo();
        assertEquals(initial, assertLayout(model, false, 400, "second"));
    }

    @Test
    void reflowsTheEditedParagraphAndPositionsTheUnchangedSuffix() {
        var model = new RichTextEditorModel("first\nfox fox\nlast  \n");
        double width = fontUtil.getTextWidth("fox fox ", font);
        var initial = layout(model, true, width);

        model.insertText(6, "fox fox fox ");
        var wrapped = assertLayout(model, true, width, "fox fox fox fox fox");
        assertTrue(wrapped.getLast().top() > initial.getLast().top());

        model.insertText(9, "\n");
        assertLayout(model, true, width, "fox", " fox fox fox fox");
        model.deleteText(9, 10);
        assertEquals(wrapped, assertLayout(model, true, width, "fox fox fox fox fox"));

        assertLayout(model, true, width * 2, "first", "fox fox fox fox fox", "last  ");
    }

    @Test
    void detectsFormattingChangesOutsideTheEditedLine() {
        RichText imported = RichText.valueOf("first\nsecond\nlast\n")
                .apply(Map.of(Style.TEXT_INDENT_LEFT, 40.0f), 7, 9);
        var model = new RichTextEditorModel(imported, 10, fontUtil);
        layout(model, false, 400);

        model.insertText(1, "x");
        // The edit also normalizes the imported indentation on the second line.
        assertLayout(model, false, 400, "fxirst", "second");
    }

    @Test
    void remeasuresDocumentsWithDynamicallySizedInlineContent() {
        RichText text = RichText.valueOf("first\nsecond")
                .apply(Style.create("inline", Map.of(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE, new Object())), 6, 12);
        var model = new RichTextEditorModel(text, 10, fontUtil);
        layout(model, false, 400);

        model.insertText(1, "x");
        assertLayout(model, false, 400, "fxirst", "second");
    }

    private List<VisualLine> assertLayout(RichTextEditorModel model, boolean wrap, double width, String... expectedBlocks) {
        List<VisualLine> actual = layout(model, wrap, width);
        assertEquals(List.of(expectedBlocks), measured);
        var blocks = RichTextVisualLayoutHelper.splitLogicalBlocks(model.getText());
        List<VisualLine> expected = RichTextVisualLayoutHelper.buildVisualLines(blocks, font.getFontData().height(),
                fontUtil, block -> measure(block, wrap, width));
        assertEquals(expected, actual);
        return actual;
    }

    private List<VisualLine> layout(RichTextEditorModel model, boolean wrap, double width) {
        measured.clear();
        return model.buildVisualLines(width, wrap, font, block -> {
            measured.add(block.toString());
            return measure(block, wrap, width);
        });
    }

    private RichTextVisualLayoutHelper.BlockLayout measure(RichText block, boolean wrap, double width) {
        var layout = RichTextPaneLayoutHelper.prepareLayout(block, font, wrap, width, "", (run, runFont) -> null, marker -> 0);
        var fragments = layout.renderFragments();
        return new RichTextVisualLayoutHelper.BlockLayout(fragments.lines(), fragments.actualHeight(),
                layout.layoutTextData()::layoutToSourcePosition);
    }
}
