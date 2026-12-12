package com.dua3.utility.fx.controls;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogEvent;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class DialogScreenBoundsTest extends FxTestBase {
    @Test
    void fitsDialogsVerticallyWithinVisualBounds() {
        Rectangle2D screen = new Rectangle2D(0, -900, 1200, 800);
        assertEquals(new Dialogs.VerticalBounds(-800, 300), Dialogs.fitVertically(screen, -800, 300));
        assertEquals(new Dialogs.VerticalBounds(-860, 300), Dialogs.fitVertically(screen, -1000, 300));
        assertEquals(new Dialogs.VerticalBounds(-400, 300), Dialogs.fitVertically(screen, -200, 300));
        assertEquals(new Dialogs.VerticalBounds(-860, 760), Dialogs.fitVertically(screen, -1200, 1000));
    }

    @Test
    void keepsTitleBarVisibleWhenDialogIsAtTopOfScreen() {
        Rectangle2D screen = new Rectangle2D(0, 0, 1200, 800);

        Dialogs.VerticalBounds fitted = Dialogs.fitVertically(screen, screen.getMinY(), 300);

        assertTrue(fitted.y() > screen.getMinY(), "dialog should leave room for its title bar");
        assertEquals(300, fitted.height());
    }

    @Test
    void shrinksWindowAndKeepsContentScrollable() throws Exception {
        CompletableFuture<Void> verified = new CompletableFuture<>();
        runOnFxThreadAndWait(() -> {
            Dialog<Void> dialog = new Dialog<>();
            dialog.setResizable(true);
            VBox content = new VBox();
            for (int i = 0; i < 100; i++) {
                content.getChildren().add(new Label("row " + i));
            }
            ScrollPane scroll = new ScrollPane(content);
            dialog.getDialogPane().setContent(scroll);
            dialog.getDialogPane().setPrefSize(400, 400);
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.show();
            Window window = dialog.getDialogPane().getScene().getWindow();
            Rectangle2D screen = Screen.getPrimary().getVisualBounds();
            Rectangle2D bounds = new Rectangle2D(screen.getMinX(), screen.getMinY() + 100, screen.getWidth(), 300);
            new AnimationTimer() {
                private boolean resized;
                private double initialWidth;
                private long started;

                @Override
                public void handle(long now) {
                    try {
                        if (!resized) {
                            started = now;
                            initialWidth = window.getWidth();
                            window.setHeight(600);
                            window.setY(bounds.getMinY() - 50);
                            Dialogs.fitOnScreen(window, bounds);
                            resized = true;
                            return;
                        }
                        double sceneHeight = dialog.getDialogPane().getScene().getHeight();
                        if (sceneHeight <= 0 || sceneHeight > 260) {
                            assertTrue(now - started < TimeUnit.SECONDS.toNanos(10),
                                    "native window resize did not reach the scene");
                            return;
                        }
                        dialog.getDialogPane().applyCss();
                        dialog.getDialogPane().layout();
                        assertEquals(initialWidth, window.getWidth(), 1);
                        assertEquals(260, window.getHeight(), 1);
                        assertEquals(bounds.getMinY() + 40, window.getY(), 1);
                        assertTrue(scroll.getViewportBounds().getHeight() > 0);
                        assertTrue(content.getBoundsInLocal().getHeight() > scroll.getViewportBounds().getHeight());
                        stop();
                        dialog.close();
                        verified.complete(null);
                    } catch (Throwable t) {
                        stop();
                        dialog.close();
                        verified.completeExceptionally(t);
                    }
                }
            }.start();
        });
        verified.get(20, TimeUnit.SECONDS);
    }

    @Test
    void dialogBuildersKeepTitleBarVisibleWhenOwnerIsAtTop() throws Exception {
        assertDialogFitsOnScreen(owner -> Dialogs.alert(owner, AlertType.INFORMATION).title("Bounds test").build());
        assertDialogFitsOnScreen(owner -> Dialogs.input(owner).title("Bounds test").build());
        assertDialogFitsOnScreen(owner -> Dialogs.about(owner).build());
    }

    private static void assertDialogFitsOnScreen(Function<Stage, Dialog<?>> createDialog) throws Exception {
        CompletableFuture<Void> verified = new CompletableFuture<>();
        runOnFxThreadAndWait(() -> {
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            Stage owner = new Stage();
            owner.setX(bounds.getMinX());
            owner.setY(bounds.getMinY());
            owner.setWidth(400);
            owner.setHeight(100);
            owner.setScene(new Scene(new Pane()));
            owner.show();

            Dialog<?> dialog = createDialog.apply(owner);
            dialog.addEventHandler(DialogEvent.DIALOG_SHOWN, event -> Platform.runLater(() -> {
                Window window = dialog.getDialogPane().getScene().getWindow();
                try {
                    assertTrue(window.getY() > bounds.getMinY(),
                            "dialog title bar is too close to the screen top: y=" + window.getY() + ", top=" + bounds.getMinY());
                    assertTrue(window.getY() + window.getHeight() <= bounds.getMaxY() + 1,
                            "dialog bottom is off-screen: y=" + window.getY() + ", height=" + window.getHeight()
                                    + ", bottom=" + bounds.getMaxY());
                    verified.complete(null);
                } catch (Throwable t) {
                    verified.completeExceptionally(t);
                } finally {
                    dialog.close();
                    owner.close();
                }
            }));
            dialog.show();
        });
        verified.get(20, TimeUnit.SECONDS);
    }
}
