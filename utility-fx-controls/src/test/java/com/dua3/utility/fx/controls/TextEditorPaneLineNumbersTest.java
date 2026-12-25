package com.dua3.utility.fx.controls;

import com.dua3.utility.ui.RichTextVisualLayoutHelper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Parent;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Pane;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextEditorPaneLineNumbersTest extends FxTestBase {
    @Test
    void bindingShowsAndHidesNumbersIncludingBlankLines() throws Exception {
        var editor = new TextEditorPane("one\n\nthree\n");
        var scene = addToScene(editor);

        runOnFxThreadAndWait(() -> {
            var gutter = gutter(editor);
            assertFalse(editor.isShowLineNumbers());
            assertFalse(gutter.isManaged());

            var showNumbers = new SimpleBooleanProperty(true);
            editor.showLineNumbersProperty().bind(showNumbers);
            layout(scene.getRoot());
            assertEquals(List.of("1", "2", "3", "4"), numbers(gutter));
            double oneDigitWidth = gutter.getWidth();

            editor.appendText("extra\n".repeat(7));
            layout(scene.getRoot());
            assertEquals("11", numbers(gutter).getLast());
            assertTrue(gutter.getWidth() > oneDigitWidth);

            showNumbers.set(false);
            layout(scene.getRoot());
            assertFalse(gutter.isVisible());
            assertFalse(gutter.isManaged());
        });
    }

    @Test
    void wrappedContinuationsShareTheLogicalLineNumber() throws Exception {
        String firstLine = "alpha beta gamma ".repeat(24);
        var editor = new TextEditorPane(firstLine + "\nlast\n");
        editor.setWrapText(true);
        editor.setShowLineNumbers(true);
        var scene = addToScene(editor);

        runOnFxThreadAndWait(() -> {
            layout(scene.getRoot());
            var gutter = gutter(editor);
            assertEquals(List.of("1", "2", "3"), numbers(gutter));
            var scroll = assertInstanceOf(ScrollPane.class, editor.lookup(".scroll-pane"));
            var lines = editor.buildVisualLines(scroll.getViewportBounds().getWidth());
            int secondLine = RichTextVisualLayoutHelper.lineIndexForCaret(lines, firstLine.length() + 1);
            assertTrue(secondLine > 1, "the first source line must wrap");
            Text firstNumber = assertInstanceOf(Text.class, gutter.getChildren().getFirst());
            Text secondNumber = assertInstanceOf(Text.class, gutter.getChildren().get(1));
            assertEquals(lines.get(secondLine).top() - lines.getFirst().top(),
                    secondNumber.getY() - firstNumber.getY(), 0.1);
        });
    }

    @Test
    void scrollsVerticallyAndKeepsTheGutterFixedHorizontally() throws Exception {
        var editor = new TextEditorPane(("long line ".repeat(32) + "\n").repeat(100));
        editor.setShowLineNumbers(true);
        var scene = addToScene(editor);

        runOnFxThreadAndWait(() -> {
            var gutter = gutter(editor);
            var scroll = assertInstanceOf(ScrollPane.class, editor.lookup(".scroll-pane"));
            var initialNumbers = numbers(gutter);
            assertEquals("1", initialNumbers.getFirst());
            assertTrue(initialNumbers.size() < 100, "only visible lines should have number nodes");
            assertTrue(scroll.getContent().getLayoutBounds().getWidth() > scroll.getViewportBounds().getWidth());
            double gutterX = gutter.localToScene(0, 0).getX();

            scroll.setHvalue(scroll.getHmax());
            layout(scene.getRoot());
            assertEquals(initialNumbers, numbers(gutter));
            assertEquals(gutterX, gutter.localToScene(0, 0).getX(), 0.1);

            scroll.setVvalue(scroll.getVmax());
            layout(scene.getRoot());
            var scrolledNumbers = numbers(gutter);
            assertFalse(scrolledNumbers.contains("1"));
            assertEquals("101", scrolledNumbers.getLast());
            assertEquals(gutterX, gutter.localToScene(0, 0).getX(), 0.1);
        });
    }

    private static Pane gutter(TextEditorPane editor) {
        return assertInstanceOf(Pane.class, editor.lookup(".line-number-gutter"));
    }

    private static List<String> numbers(Pane gutter) {
        return gutter.getChildren().stream().map(Text.class::cast).map(Text::getText).toList();
    }

    private static void layout(Parent root) {
        root.applyCss();
        root.layout();
        root.layout();
    }
}
