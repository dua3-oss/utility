package com.dua3.utility.fx.controls;

import com.dua3.utility.data.Image;
import com.dua3.utility.data.ImageUtil;
import com.dua3.utility.fx.FxUtil;
import com.dua3.utility.text.RichTextBuilder;
import com.dua3.utility.text.Style;
import com.dua3.utility.ui.IndexRange;
import com.dua3.utility.ui.InlineNode;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.dua3.utility.text.RichTextBuilderExtBase.INLINE_NODE_MARKER;
import static com.dua3.utility.text.RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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
    void selectingOnlyTheInlineImageMarksItsFullVisualBounds() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane pane = createPaneWithInlineImage();
            pane.processSelectableKeyPressed(keyPressed(KeyCode.RIGHT, false, false));
            pane.processSelectableKeyPressed(keyPressed(KeyCode.RIGHT, true, false));
            assertEquals(new IndexRange(1, 2), pane.getSelection());

            pane.getParent().layout();
            ImageView image = assertInstanceOf(ImageView.class, pane.lookup(".image-view"));
            Pane content = assertInstanceOf(Pane.class, image.getParent().getParent());
            var markers = content.getChildren().stream().filter(Pane.class::isInstance).map(Pane.class::cast)
                    .flatMap(layer -> layer.getChildren().stream())
                    .filter(Rectangle.class::isInstance).toList();
            assertEquals(1, markers.size());
            Node marker = markers.getFirst();
            Bounds marked = marker.localToScene(marker.getBoundsInLocal());
            Bounds shown = image.localToScene(image.getBoundsInLocal());
            assertAll(
                    () -> assertEquals(shown.getMinX(), marked.getMinX(), 0.01),
                    () -> assertEquals(shown.getMinY(), marked.getMinY(), 0.01),
                    () -> assertEquals(shown.getWidth(), marked.getWidth(), 0.01),
                    () -> assertEquals(shown.getHeight(), marked.getHeight(), 0.01)
            );
        });
    }

    @Test
    void draggingAcrossTheTopOfAnInlineImageSelectsItAsOneCharacter() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane pane = createPaneWithInlineImage();
            ImageView image = assertInstanceOf(ImageView.class, pane.lookup(".image-view"));
            Bounds bounds = image.getBoundsInLocal();
            double y = bounds.getMinY() + 2.0;
            double left = bounds.getMinX() + bounds.getWidth() * 0.49;
            double right = bounds.getMinX() + bounds.getWidth() * 0.51;

            mouse(image, MouseEvent.MOUSE_PRESSED, left, y);
            assertEquals(new IndexRange(1, 1), pane.getSelection());
            mouse(image, MouseEvent.MOUSE_DRAGGED, right, y);
            assertEquals(new IndexRange(1, 2), pane.getSelection());
            mouse(image, MouseEvent.MOUSE_PRESSED, right, y);
            assertEquals(new IndexRange(2, 2), pane.getSelection());
            mouse(image, MouseEvent.MOUSE_DRAGGED, left, y);
            assertEquals(new IndexRange(1, 2), pane.getSelection());
        });
    }

    private static TextPane createPaneWithInlineImage() {
        int[] pixels = new int[96 * 80];
        Arrays.fill(pixels, 0xffa05030);
        Image image = ImageUtil.getInstance().createImage(96, 80, pixels);
        Style imageStyle = Style.create("inline-image", Map.entry(STYLE_ATTRIBUTE_INLINE_NODE,
                new InlineNode<>(image, image.mimeType(), InlineNode.encodeArgbImageData(image))));
        RichTextBuilder text = new RichTextBuilder();
        text.append("A").push(imageStyle).append(INLINE_NODE_MARKER).pop(imageStyle).append("B\nNext line");
        TextPane pane = new TextPane(text.toRichText());
        pane.setSelectable(true);
        pane.setWrapText(true);
        StackPane root = new StackPane(pane);
        new Scene(root, 500, 300);
        root.applyCss();
        root.layout();
        // The first layout sizes the ScrollPane viewport and invalidates the wrapped text layout.
        root.layout();
        return pane;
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
