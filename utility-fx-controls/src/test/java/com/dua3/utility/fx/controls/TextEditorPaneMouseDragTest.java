package com.dua3.utility.fx.controls;

import javafx.animation.PauseTransition;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.util.Duration;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextEditorPaneMouseDragTest extends FxTestBase {

    @Test
    void draggingTheScrollbarPastTheViewportPreservesSelection() throws Exception {
        var editor = new TextEditorPane("A line of text.\n".repeat(150));
        addToScene(editor);

        runOnFxThreadAndWait(() -> {
            editor.selectRange(1, 6);
            ScrollPane scroll = scrollPane(editor);
            Node thumb = verticalThumb(scroll);
            Bounds bounds = thumb.localToScene(thumb.getBoundsInLocal());
            double x = bounds.getCenterX();
            double beyondBottom = viewportBounds(scroll).getMaxY() + 30;
            fireMouse(thumb, MouseEvent.MOUSE_PRESSED, x, bounds.getCenterY());
            fireMouse(thumb, MouseEvent.MOUSE_DRAGGED, x, beyondBottom);
            assertEquals(scroll.getVmax(), scroll.getVvalue(), 0.001, "the scrollbar should reach the bottom");
        });

        waitForAutoscroll();

        runOnFxThreadAndWait(() -> {
            ScrollPane scroll = scrollPane(editor);
            Bounds viewport = viewportBounds(scroll);
            Node thumb = verticalThumb(scroll);
            try {
                assertEquals(1, editor.getAnchor());
                assertEquals(6, editor.getCaretPosition());
                fireMouse(scroll.getContent(), MouseEvent.MOUSE_DRAGGED, viewport.getMinX() + 2, viewport.getCenterY());
                assertEquals(6, editor.getCaretPosition(), "moving over text should preserve a scrollbar gesture");
            } finally {
                fireMouse(thumb, MouseEvent.MOUSE_RELEASED, viewport.getMaxX(), viewport.getMaxY() + 30);
            }
        });
    }

    @Test
    void draggingTextPastTheViewportScrollsAndExtendsTheSelection() throws Exception {
        var editor = new TextEditorPane("A line of text.\n".repeat(150));
        addToScene(editor);
        var initialDragCaret = new AtomicInteger();

        runOnFxThreadAndWait(() -> {
            ScrollPane scroll = scrollPane(editor);
            Bounds viewport = viewportBounds(scroll);
            double x = viewport.getMinX() + 2;
            fireMouse(scroll.getContent(), MouseEvent.MOUSE_PRESSED, x, viewport.getMinY() + 5);
            fireMouse(scroll.getContent(), MouseEvent.MOUSE_DRAGGED, x, viewport.getMaxY() + 30);
            initialDragCaret.set(editor.getCaretPosition());
        });

        waitForAutoscroll();

        runOnFxThreadAndWait(() -> {
            ScrollPane scroll = scrollPane(editor);
            Bounds viewport = viewportBounds(scroll);
            fireMouse(scroll.getContent(), MouseEvent.MOUSE_RELEASED, viewport.getMinX() + 2, viewport.getMaxY() + 30);
            assertEquals(0, editor.getAnchor());
            assertTrue(scroll.getVvalue() > scroll.getVmin());
            assertTrue(editor.getCaretPosition() > initialDragCaret.get(), "the held drag should extend as the editor scrolls");
        });
    }

    @Test
    void readOnlyTextCanBeSelectedAcrossMultipleDragEvents() throws Exception {
        var editor = new TextEditorPane("A line of text.\n".repeat(20));
        editor.setEditable(false);
        addToScene(editor);

        runOnFxThreadAndWait(() -> {
            ScrollPane scroll = scrollPane(editor);
            Bounds viewport = viewportBounds(scroll);
            double x = viewport.getMinX() + 2;
            Node content = scroll.getContent();
            fireMouse(content, MouseEvent.MOUSE_PRESSED, x, viewport.getMinY() + 5);
            fireMouse(content, MouseEvent.MOUSE_DRAGGED, x, viewport.getMinY() + 32);
            int firstCaret = editor.getCaretPosition();
            fireMouse(content, MouseEvent.MOUSE_DRAGGED, x, viewport.getMinY() + 70);
            fireMouse(content, MouseEvent.MOUSE_RELEASED, x, viewport.getMinY() + 70);
            assertEquals(0, editor.getAnchor());
            assertTrue(firstCaret > 0);
            assertTrue(editor.getCaretPosition() > firstCaret);
        });
    }

    private static ScrollPane scrollPane(TextEditorPane editor) {
        return assertInstanceOf(ScrollPane.class, editor.lookup(".scroll-pane"));
    }

    private static Bounds viewportBounds(ScrollPane scroll) {
        Node viewport = scroll.lookup(".viewport");
        assertNotNull(viewport);
        return viewport.localToScene(viewport.getBoundsInLocal());
    }

    private static Node verticalThumb(ScrollPane scroll) {
        ScrollBar bar = scroll.lookupAll(".scroll-bar").stream()
                .filter(ScrollBar.class::isInstance)
                .map(ScrollBar.class::cast)
                .filter(candidate -> candidate.getOrientation() == Orientation.VERTICAL && candidate.isVisible())
                .findFirst().orElseThrow();
        Node thumb = bar.lookup(".thumb");
        assertNotNull(thumb);
        return thumb;
    }

    private static void fireMouse(Node target, EventType<MouseEvent> type, double sceneX, double sceneY) {
        boolean primaryDown = type != MouseEvent.MOUSE_RELEASED;
        Event.fireEvent(target, new MouseEvent(type, sceneX, sceneY, sceneX, sceneY,
                MouseButton.PRIMARY, 1, false, false, false, false, primaryDown, false, false,
                false, false, type == MouseEvent.MOUSE_PRESSED, new PickResult(target, sceneX, sceneY)));
    }

    private static void waitForAutoscroll() throws Exception {
        var elapsed = new CompletableFuture<Void>();
        runOnFxThreadAndWait(() -> {
            var pause = new PauseTransition(Duration.millis(200));
            pause.setOnFinished(event -> elapsed.complete(null));
            pause.play();
        });
        elapsed.get(10, TimeUnit.SECONDS);
    }
}
