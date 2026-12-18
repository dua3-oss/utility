package com.dua3.utility.math;

import com.dua3.utility.math.geometry.AffineTransformation2f;
import com.dua3.utility.math.geometry.Area2f;
import com.dua3.utility.math.geometry.Path2f;
import com.dua3.utility.math.geometry.Rectangle2f;
import com.dua3.utility.math.geometry.Vector2f;
import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Area2fTest {
    @Test
    void intersectsRotatedRectangleWithClipPath() {
        var diamond = Area2f.of(new Rectangle2f(0, 0, 1, 1), new AffineTransformation2f(2, -2, 4, 2, 2, 0));
        var clip = Path2f.builder().moveTo(4, -1).lineTo(7, -1).lineTo(7, 5).lineTo(4, 5).closePath().build();
        var clipped = diamond.intersect(clip);

        assertEquals(new Rectangle2f(4, 0, 2, 4), clipped.bounds());
        assertTrue(diamond.contains(3, 2));
        assertFalse(clipped.contains(3, 2));
        assertTrue(clipped.contains(5, 2));
        assertFalse(clipped.contains(5, 0.5));
    }

    @Test
    void clipsAgainstMultipleContoursWithNonzeroWinding() {
        var clip = Path2f.builder()
                .moveTo(0, 0).lineTo(10, 0).lineTo(10, 10).lineTo(0, 10).closePath()
                .moveTo(2, 2).lineTo(2, 8).lineTo(8, 8).lineTo(8, 2).closePath()
                .moveTo(4, 4).lineTo(6, 4).lineTo(6, 6).lineTo(4, 6).build();

        var clipped = area(0, 0, 10, 10).intersect(clip);
        assertTrue(clipped.contains(1, 1));
        assertFalse(clipped.contains(3, 3));
        assertTrue(clipped.contains(5, 5));
        assertEquals(new Rectangle2f(4, 4, 2, 2), area(3, 3, 4, 4).intersect(clip).bounds());

        var overlapping = Path2f.builder()
                .moveTo(0, 0).lineTo(3, 0).lineTo(3, 3).lineTo(0, 3)
                .moveTo(1, 1).lineTo(4, 1).lineTo(4, 4).lineTo(1, 4).build();
        assertTrue(area(0, 0, 10, 10).intersect(overlapping).contains(2, 2));
    }

    @Test
    void computesBoundsFromCrossingsAndAllowsRepeatedClipping() {
        var bowTie = Path2f.builder().moveTo(0, 0).lineTo(10, 10).lineTo(0, 10).lineTo(10, 0).build();
        var strip = Path2f.builder().moveTo(4, 1).lineTo(6, 1).lineTo(6, 9).lineTo(4, 9).build();

        var lowerLobe = area(0, 4, 10, 1).intersect(bowTie);
        assertEquals(new Rectangle2f(4, 4, 2, 1), lowerLobe.bounds());
        assertFalse(lowerLobe.contains(3.9, 4.5));
        assertTrue(lowerLobe.contains(5, 4.5));

        var clipped = area(0, 2, 10, 6).intersect(bowTie).intersect(strip);
        assertEquals(new Rectangle2f(4, 2, 2, 6), clipped.bounds());
        assertTrue(clipped.contains(5, 7));
        assertFalse(clipped.contains(4.1, 5.2));
    }

    @Test
    void hasEmptyBoundsForDisjointTouchingOrCancellingRegions() {
        var box = Path2f.builder().moveTo(2, 0).lineTo(4, 0).lineTo(4, 2).lineTo(2, 2).build();
        var cancel = Path2f.builder()
                .moveTo(2, 0).lineTo(4, 0).lineTo(4, 2).lineTo(2, 2).closePath()
                .moveTo(4, 2).lineTo(4, 0).lineTo(2, 0).lineTo(2, 2).build();

        var empty = new Rectangle2f(0, 0, 0, 0);
        assertEquals(empty, area(-1, 0, 2, 2).intersect(box).bounds());
        assertEquals(empty, area(0, 0, 2, 2).intersect(box).bounds());
        assertEquals(empty, area(0, 0, 5, 2).intersect(cancel).bounds());
        assertEquals(empty, area(0, 0, 5, 2).intersect(Path2f.builder().build()).bounds());
        assertEquals(empty, Area2f.of(new Rectangle2f(0, 0, 1, 1), AffineTransformation2f.scale(0, 1)).bounds());
    }

    @Test
    void cancelsOppositeContoursEvenWhenTheirVerticesDiffer() {
        var clip = Path2f.builder()
                .moveTo(0, 0).lineTo(45, 5).lineTo(0, 5).closePath()
                .moveTo(0, 5).lineTo(45, 5).lineTo(18, 2).lineTo(0, 0).closePath().build();
        assertEquals(new Rectangle2f(0, 0, 0, 0), area(-1, -1, 50, 10).intersect(clip).bounds());
    }

    @Test
    void cancelsOppositeCubicContours() {
        var c1 = Vector2f.of(-6, 12);
        var c2 = Vector2f.of(3, 7);
        var clip = Path2f.builder()
                .moveTo(0, 0).curveTo(c1, c2, Vector2f.of(8, 0)).closePath()
                .moveTo(8, 0).curveTo(c2, c1, Vector2f.of(0, 0)).closePath().build();
        assertEquals(new Rectangle2f(0, 0, 0, 0), area(-10, -1, 20, 20).intersect(clip).bounds());
    }

    @Test
    void clipsQuadraticAndCubicCurves() {
        var quadratic = Path2f.builder().moveTo(0, 0).curveTo(Vector2f.of(4, 8), Vector2f.of(8, 0)).build();
        var cubic = Path2f.builder().moveTo(0, 0)
                .curveTo(Vector2f.of(0, 8), Vector2f.of(8, 8), Vector2f.of(8, 0)).build();

        var clipped = area(2, 1, 4, 9).intersect(quadratic);
        assertEquals(new Rectangle2f(2, 1, 4, 3), clipped.bounds());
        assertTrue(clipped.contains(4, 3.9));
        assertFalse(clipped.contains(4, 4.1));

        clipped = area(2, 1, 4, 9).intersect(cubic);
        assertEquals(new Rectangle2f(2, 1, 4, 5), clipped.bounds());
        assertTrue(clipped.contains(4, 5.9));
        assertFalse(clipped.contains(4, 6.1));
    }

    @Test
    void retainsQuadraticBoundaryBetweenSubdivisionVertices() {
        var path = Path2f.builder().moveTo(0, 0).curveTo(Vector2f.of(4, 8), Vector2f.of(8, 0)).build();
        var clipped = area(-1, -1, 10, 10).intersect(path);

        double y = 32.0 / 9;
        assertTrue(clipped.contains(8.0 / 3, y - 0.000001));
        assertFalse(clipped.contains(8.0 / 3, y + 0.000001));
    }

    @Test
    void includesCubicExtremumAtNonDyadicParameter() {
        // The right edge is x(t) = 27t(1-t)^2, y(t) = 9t.
        var path = Path2f.builder().moveTo(0, 0)
                .curveTo(Vector2f.of(9, 3), Vector2f.of(0, 6), Vector2f.of(0, 9)).build();
        var clipped = area(-1, -1, 10, 11).intersect(path);

        assertEquals(new Rectangle2f(0, 0, 4, 9), clipped.bounds());
        assertTrue(clipped.contains(3.9999999, 3));
        assertFalse(clipped.contains(4.0000001, 3));
    }

    @Test
    void boundsFollowBothCrossingsOfQuadraticEdges() {
        // The gap is -8(t-1/4)(t-3/4) at y = 8t. Both boundaries are monotone in x and y.
        var left = Path2f.builder().moveTo(4, 0).curveTo(Vector2f.of(10, 4), Vector2f.of(20, 8))
                .lineTo(0, 8).lineTo(0, 0).build();
        var right = Path2f.builder().moveTo(5.5f, 0).curveTo(Vector2f.of(7.5f, 4), Vector2f.of(21.5f, 8))
                .lineTo(25, 8).lineTo(25, 0).build();
        var clipped = area(0, 0, 25, 8).intersect(left).intersect(right);

        assertEquals(new Rectangle2f(7.25f, 2, 8, 4), clipped.bounds());
        assertTrue(clipped.contains(10.75, 4));
        assertFalse(clipped.contains(7.25, 1.9));
        assertFalse(clipped.contains(15.25, 6.1));
    }

    @Test
    void tangencyAloneDoesNotCreateArea() {
        // The two boundaries touch at y = 2 but the filled sides do not overlap.
        var rightEdge = Path2f.builder().moveTo(0, 0).curveTo(Vector2f.of(4, 4), Vector2f.of(12, 8))
                .lineTo(-1, 8).lineTo(-1, 0).build();
        var leftEdge = Path2f.builder().moveTo(1, 0).curveTo(Vector2f.of(1, 4), Vector2f.of(21, 8))
                .lineTo(22, 8).lineTo(22, 0).build();
        var clipped = area(-1, 0, 23, 8).intersect(rightEdge).intersect(leftEdge);

        assertEquals(new Rectangle2f(0, 0, 0, 0), clipped.bounds());
        assertFalse(clipped.contains(2.25, 2));
    }

    @Test
    void cancelsCurveAgainstTheSameCurveWithDifferentSegmentBoundaries() {
        var path = Path2f.builder()
                .moveTo(0, 0).curveTo(Vector2f.of(4, 8), Vector2f.of(8, 0)).closePath()
                .moveTo(8, 0).curveTo(Vector2f.of(7, 2), Vector2f.of(6, 3))
                .curveTo(Vector2f.of(3, 6), Vector2f.of(0, 0)).build();
        assertEquals(new Rectangle2f(0, 0, 0, 0), area(-1, -1, 10, 10).intersect(path).bounds());
    }

    @Test
    void aCollinearCurveDoesNotEncloseAreaWithItsClosingLine() {
        var path = Path2f.builder().moveTo(0, 0)
                .curveTo(Vector2f.of(3, 1), Vector2f.of(18, 6), Vector2f.of(15, 5)).build();
        assertEquals(new Rectangle2f(0, 0, 0, 0), area(-1, -1, 25, 10).intersect(path).bounds());
    }

    @Test
    void cubicCrossingsSeparateMultipleFilledSpans() {
        // Right minus left is 96(t-1/4)(t-1/2)(t-3/4) at y = 12t.
        var left = Path2f.builder().moveTo(20, 0)
                .curveTo(Vector2f.of(40, 4), Vector2f.of(64, 8), Vector2f.of(92, 12))
                .lineTo(110, 12).lineTo(110, 0).build();
        var right = Path2f.builder().moveTo(11, 0)
                .curveTo(Vector2f.of(53, 4), Vector2f.of(51, 8), Vector2f.of(101, 12))
                .lineTo(0, 12).lineTo(0, 0).build();
        var clipped = area(0, 0, 110, 12).intersect(left).intersect(right);

        assertEquals(new Rectangle2f(35.75f, 3, 65.25f, 9), clipped.bounds());
        assertTrue(clipped.contains(44.4, 4.5));
        assertFalse(clipped.contains(62.0, 7.5));
        assertTrue(clipped.contains(87, 11));
    }

    @Test
    void intersectsCurvesWithDifferentYParameterizations() {
        var left = Path2f.builder().moveTo(4, 0)
                .curveTo(Vector2f.of(4, 6), Vector2f.of(20, 12)).lineTo(21, 12).lineTo(21, 0).build();
        var right = Path2f.builder().moveTo(4, 0)
                .curveTo(Vector2f.of(4, 0), Vector2f.of(4, 4), Vector2f.of(12, 12)).lineTo(0, 12).lineTo(0, 0).build();
        var clipped = area(0, 0, 21, 12).intersect(left).intersect(right);

        assertEquals(new Rectangle2f(4, 0, 1, 3), clipped.bounds());
        assertTrue(clipped.contains(4.15, 1));
        assertFalse(clipped.contains(5.8, 4));
    }

    @Test
    void clipsAnArcWithinItsContour() {
        var path = Path2f.builder().moveTo(0, -4).lineTo(0, 0)
                .arcTo(Vector2f.of(8, 0), Vector2f.of(4, 4), 0, false, false)
                .lineTo(8, -4).build();

        var clipped = area(-1, -5, 10, 10).intersect(path);
        assertEquals(-4, clipped.bounds().yMin());
        assertEquals(4, clipped.bounds().yMax(), 0.001);
        assertTrue(clipped.contains(1, -3));
        assertTrue(clipped.contains(4, 3.9));
        assertFalse(clipped.contains(4, 4.1));
    }

    @Test
    void worksWithoutDesktopOrJavaFxModules() throws Exception {
        String classpath = String.join(File.pathSeparator,
                classesOf(DesktopFreeProbe.class), classesOf(Area2f.class), classesOf(LogManager.class));
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--limit-modules", "java.base", "-cp", classpath, DesktopFreeProbe.class.getName())
                .redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Desktop-free JVM did not exit");
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally {
            process.destroyForcibly();
        }
    }

    private static String classesOf(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    private static Area2f area(float x, float y, float width, float height) {
        return Area2f.of(new Rectangle2f(x, y, width, height), AffineTransformation2f.identity());
    }

    static class DesktopFreeProbe {
        public static void main(String[] args) {
            var rectangle = area(0, 0, 4, 4);
            var path = Path2f.builder().moveTo(2, 2).lineTo(8, 2)
                    .arcTo(Vector2f.of(8, 8), Vector2f.of(3, 3), 0, false, true).lineTo(2, 8).build();
            var clipped = rectangle.intersect(path);
            if (!clipped.bounds().equals(new Rectangle2f(2, 2, 2, 2)) || !clipped.contains(3, 3) || clipped.contains(1, 1)) {
                throw new AssertionError("Unexpected bounds or containment: " + clipped.bounds());
            }
        }
    }
}