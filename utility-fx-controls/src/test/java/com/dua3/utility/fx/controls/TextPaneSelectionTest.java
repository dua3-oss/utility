package com.dua3.utility.fx.controls;

import com.dua3.utility.fx.FxUtil;
import com.dua3.utility.ui.IndexRange;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextPaneSelectionTest extends FxTestBase {

    @Test
    void draggingDoesNotRecreateInlineNodesForHitTestingOrPainting() throws Exception {
        runOnFxThreadAndWait(() -> {
            AtomicInteger inlineNodesCreated = new AtomicInteger();
            RichTextBuilderFx text = new RichTextBuilderFx();
            text.append("Selectable text\n");
            text.appendInlineNode(() -> new Button("Inline node " + inlineNodesCreated.incrementAndGet()));
            TextPane pane = new TextPane(text.toRichText());
            pane.setSelectable(true);
            StackPane root = new StackPane(pane);
            new Scene(root, 500, 300);
            root.applyCss();
            root.layout();

            Node content = ((ScrollPane) pane.lookup(".scroll-pane")).getContent();
            double y = pane.getFont().getFontData().height() / 2.0;
            mouse(content, MouseEvent.MOUSE_PRESSED, 0.0, y);
            root.layout();
            int beforeDrag = inlineNodesCreated.get();
            for (double x : new double[]{20.0, 50.0, 100.0, 200.0}) {
                mouse(content, MouseEvent.MOUSE_DRAGGED, x, y);
            }
            int afterHitTesting = inlineNodesCreated.get();
            root.layout();

            assertAll(
                    () -> assertEquals("Selectable text", pane.getSelectedText().toPlainText()),
                    () -> assertEquals(beforeDrag, afterHitTesting, "drag hit testing re-created inline nodes"),
                    () -> assertEquals(afterHitTesting, inlineNodesCreated.get(), "painting the selection re-created inline nodes")
            );
        });
    }

    @Test
    void dragHitTestingUsesUpdatedGeometryAfterScaleAndTextChanges() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane pane = new TextPane("iiiiiiii");
            pane.setSelectable(true);
            StackPane root = new StackPane(pane);
            new Scene(root, 500, 300);
            root.applyCss();
            root.layout();

            Node content = ((ScrollPane) pane.lookup(".scroll-pane")).getContent();
            assertDragSelectsPrefix(pane, content, "ii");

            pane.setDisplayScale(2.0);
            root.layout();
            assertDragSelectsPrefix(pane, content, "ii");

            pane.setText("WWWWWWWW");
            root.layout();
            assertDragSelectsPrefix(pane, content, "WW");
        });
    }

    @Test
    void textSelectionAndCopyAreOptInAndReadOnly() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane pane = new TextPane("read only");

            assertFalse(pane.isSelectable());
            pane.selectAll();
            assertEquals(new IndexRange(0, 0), pane.getSelection());

            pane.setSelectable(true);
            pane.selectAll();
            assertEquals(new IndexRange(0, 9), pane.getSelection());
            pane.copy();
            assertEquals("read only", FxUtil.getTextFromClipboard().orElseThrow().toString());

            KeyEvent cut = keyPressed(KeyCode.X, false, true);
            pane.processSelectableKeyPressed(cut);
            assertTrue(cut.isConsumed());
            assertEquals("read only", pane.getText().toString());

            KeyEvent typed = keyTyped("!");
            pane.processSelectableKeyTyped(typed);
            assertTrue(typed.isConsumed());
            assertEquals("read only", pane.getText().toString());

            pane.setSelectable(false);
            assertEquals(new IndexRange(0, 0), pane.getSelection());
        });
    }

    private static KeyEvent keyTyped(String character) {
        return new KeyEvent(KeyEvent.KEY_TYPED, character, character, KeyCode.UNDEFINED, false, false, false, false);
    }

    private static void assertDragSelectsPrefix(TextPane pane, Node content, String prefix) {
        var font = pane.getTextFont().scaled((float) pane.getDisplayScale());
        double y = font.getFontData().height() / 2.0;
        mouse(content, MouseEvent.MOUSE_PRESSED, 0.0, y);
        mouse(content, MouseEvent.MOUSE_DRAGGED, TextPane.FONT_UTIL.getTextWidth(prefix, font), y);
        assertEquals(prefix, pane.getSelectedText().toPlainText());
    }

    private static void mouse(Node content, EventType<MouseEvent> type, double x, double y) {
        Point2D scene = content.localToScene(x, y);
        Event.fireEvent(content, new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(),
                MouseButton.PRIMARY, 1, false, false, false, false, true, false, false,
                false, false, type == MouseEvent.MOUSE_PRESSED, new PickResult(content, scene.getX(), scene.getY())));
    }

    private static KeyEvent keyPressed(KeyCode code, boolean shift, boolean shortcut) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, shortcut, false, shortcut);
    }
}
