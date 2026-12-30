package com.dua3.utility.fx.controls;

import com.dua3.utility.data.Color;
import com.dua3.utility.text.RichTextBuilder;
import com.dua3.utility.text.Style;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextPaneTextureTest extends FxTestBase {
    private static final String WIDE_LINE = "M".repeat(700);
    private static final String LARGE_TEXT = WIDE_LINE + "\n" + "line\n".repeat(600) + WIDE_LINE;

    @Test
    void textPaneTilesOversizedContent() throws Exception {
        runOnFxThreadAndWait(() -> checkScrolling(new TextPane(LARGE_TEXT)));
    }

    @Test
    void editorTilesOversizedContent() throws Exception {
        runOnFxThreadAndWait(() -> checkScrolling(new TextEditorPane(LARGE_TEXT)));
    }

    @Test
    void scrollingDoesNotRebuildDocumentLayout() throws Exception {
        runOnFxThreadAndWait(() -> {
            String text = "A long line of text to wrap and scroll. ".repeat(30) + "\n" + "line\n".repeat(500);
            for (boolean editor : new boolean[]{false, true}) {
                for (boolean wrap : new boolean[]{false, true}) {
                    TextPane pane = editor ? new TextEditorPane(text) : new TextPane(text);
                    pane.setWrapText(wrap);
                    StackPane root = new StackPane(pane);
                    new Scene(root, 400, 300);
                    root.applyCss();
                    for (int i = 0; i < 3; i++) {
                        root.layout();
                    }

                    ScrollPane scroll = Objects.requireNonNull(pane.getScrollPane());
                    TiledCanvas canvas = descendants(scroll.getContent())
                            .filter(TiledCanvas.class::isInstance)
                            .map(TiledCanvas.class::cast)
                            .findFirst().orElseThrow();
                    Object painter = painter(canvas);
                    double viewportWidth = scroll.getViewportBounds().getWidth();
                    double viewportX = scroll.getViewportBounds().getMinX();
                    double viewportY = scroll.getViewportBounds().getMinY();

                    scroll.setHvalue(scroll.getHmax());
                    scroll.setVvalue(scroll.getVmax());
                    root.layout();
                    pane.requestLayout();
                    pane.layout();

                    assertTrue(scroll.getViewportBounds().getMinY() < viewportY, "the viewport must actually scroll");
                    if (!wrap) {
                        assertTrue(scroll.getViewportBounds().getMinX() < viewportX, "the viewport must scroll horizontally");
                    }
                    assertEquals(viewportWidth, scroll.getViewportBounds().getWidth(), 0.01);
                    assertSame(painter, painter(canvas), "scrolling must not rebuild the document layout");

                    if (wrap) {
                        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
                        root.layout();
                        pane.requestLayout();
                        pane.layout();
                        assertTrue(scroll.getViewportBounds().getWidth() > viewportWidth, "hiding the scrollbar must change the viewport width");
                        assertNotSame(painter, painter(canvas), "changing the wrapping width must rebuild the layout");
                    }
                }
            }
        });
    }

    @Test
    void wrappedContentBackgroundIsLimitedToViewport() throws Exception {
        runOnFxThreadAndWait(() -> {
            TextPane pane = new TextPane("word ".repeat(20_000));
            pane.setWrapText(true);
            StackPane root = new StackPane(pane);
            new Scene(root, 240, 600);
            root.applyCss();
            root.layout();

            ScrollPane scroll = pane.getScrollPane();
            assertNotNull(scroll);
            assertTrue(scroll.getContent().getLayoutBounds().getHeight() > 4096,
                    "Narrow wrapped content must exceed the texture limit");
            double scale = outputScale();
            List<Region> backgrounds = pane.lookupAll(".content").stream()
                    .map(Region.class::cast)
                    .toList();
            assertTrue(!backgrounds.isEmpty());
            for (Region background : backgrounds) {
                assertTrue(background.getWidth() * scale <= TiledCanvas.MAX_TEXTURE_SIZE);
                assertTrue(background.getHeight() * scale <= TiledCanvas.MAX_TEXTURE_SIZE);
            }
        });
    }

    @Test
    void innerBlockDecorationOverridesOuterBorderWidth() throws Exception {
        runOnFxThreadAndWait(() -> {
            var outer = Style.create("outer", Map.of(Style.BLOCK_BACKGROUND_COLOR, Color.WHITE,
                    Style.BLOCK_BORDER_COLOR, Color.BLACK, Style.BLOCK_BORDER_WIDTH, 0.0f));
            var inner = Style.create("inner", Map.of(Style.BLOCK_BACKGROUND_COLOR, Color.WHITE,
                    Style.BLOCK_BORDER_COLOR, Color.valueOf("#ff00ff"), Style.BLOCK_BORDER_WIDTH, 4.0f, Style.BLOCK_PADDING, 8.0f));
            var text = new RichTextBuilder();
            text.push(outer).push(inner).append("Inner block").pop(inner).pop(outer);
            TextPane pane = new TextPane(text.toRichText());
            StackPane root = new StackPane(pane);
            new Scene(root, 320, 160);
            root.applyCss();
            root.layout();

            assertTrue(canvases(pane).anyMatch(canvas -> {
                var snapshot = canvas.snapshot(null, null);
                var pixels = snapshot.getPixelReader();
                for (int y = 0; y < snapshot.getHeight(); y++) {
                    for (int x = 0; x < snapshot.getWidth(); x++) {
                        if (pixels.getArgb(x, y) == 0xffff00ff) {
                            return true;
                        }
                    }
                }
                return false;
            }), "The inner block must render a magenta border even though the outer block has no border");
        });
    }

    private static void checkScrolling(TextPane pane) {
        pane.setWrapText(false);
        StackPane root = new StackPane(pane);
        new Scene(root, 800, 600);
        root.applyCss();
        root.layout();

        ScrollPane scroll = pane.getScrollPane();
        assertNotNull(scroll);
        Node content = scroll.getContent();
        double width = content.getLayoutBounds().getWidth();
        double height = content.getLayoutBounds().getHeight();
        assertTrue(width > 4096 && height > 4096, "Test content must exceed the limit in both axes");
        List<Canvas> initial = checkedCanvases(content);
        assertTrue(initial.stream().anyMatch(tile -> tile.getLayoutX() == 0 && tile.getLayoutY() == 0));

        scroll.setHvalue(scroll.getHmax());
        scroll.setVvalue(scroll.getVmax());
        root.layout();

        List<Canvas> end = checkedCanvases(content);
        assertTrue(end.stream().anyMatch(tile -> tile.getLayoutX() > 0 && tile.getLayoutY() > 0
                && tile.getLayoutX() + tile.getWidth() >= width - 1
                && tile.getLayoutY() + tile.getHeight() >= height - 1), "Bottom-right content must still be rendered");
    }

    private static List<Canvas> checkedCanvases(Node content) {
        double scale = outputScale();
        List<Canvas> tiles = canvases(content).toList();
        assertFalse(tiles.isEmpty());
        for (Canvas tile : tiles) {
            assertTrue(tile.getWidth() * scale <= 4096, "Oversized canvas width: " + tile.getWidth());
            assertTrue(tile.getHeight() * scale <= 4096, "Oversized canvas height: " + tile.getHeight());
        }
        return tiles;
    }

    private static double outputScale() {
        return Math.ceil(Screen.getScreens().stream()
                .mapToDouble(screen -> Math.max(screen.getOutputScaleX(), screen.getOutputScaleY()))
                .max().orElse(1.0));
    }

    private static Stream<Canvas> canvases(Node node) {
        if (node instanceof Canvas canvas) {
            return Stream.of(canvas);
        }
        if (node instanceof Parent parent) {
            return parent.getChildrenUnmodifiable().stream().flatMap(TextPaneTextureTest::canvases);
        }
        return Stream.empty();
    }

    private static Stream<Node> descendants(Node node) {
        if (node instanceof Parent parent) {
            return Stream.concat(Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(TextPaneTextureTest::descendants));
        }
        return Stream.of(node);
    }

    private static Object painter(TiledCanvas canvas) {
        try {
            Field field = TiledCanvas.class.getDeclaredField("painter");
            field.setAccessible(true);
            return field.get(canvas);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}