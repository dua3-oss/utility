package com.dua3.utility.math.geometry;

import com.dua3.utility.math.geometry.Bezier2d.Point;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Bezier2dTest {
    @Test
    void preservesANearlyCollinearCurveInBothDirections() {
        var start = new Point(1, 1);
        var control = new Point(0x1p-60, 0);
        var end = new Point(0, 0);
        double y = 0x1p-120;

        List<Double> forward = crossingsAt(new Bezier2d(start, control, end), y);
        List<Double> reverse = crossingsAt(new Bezier2d(end, control, start), y);

        assertEquals(1, forward.size());
        assertTrue(forward.getFirst() > y);
        assertEquals(forward, reverse);
    }

    @Test
    void preservesALoopWithOppositeSignedZerosAtItsEndpoints() {
        var loop = new Bezier2d(new Point(0.0, 0), new Point(1, 0), new Point(0, 1), new Point(-0.0, 0));

        List<Double> crossings = crossingsAt(loop, 0.375);

        assertEquals(2, crossings.size());
        assertTrue(crossings.stream().anyMatch(x -> x < 0.25));
        assertTrue(crossings.stream().anyMatch(x -> x > 0.35));
    }

    @Test
    void detectsAUnitDeterminantLostInRoundedProducts() {
        double base = 0x1.0p52;
        var origin = new Point(0, 0);
        var second = new Point(base, base - 1);
        var third = new Point(base + 1, base);

        assertFalse(Bezier2d.isCollinear(origin, second, third));
        assertFalse(Bezier2d.isCollinear(second, origin, third));
    }

    @Test
    void handlesUnderflowAndOverflowInTheCollinearityFilter() {
        double min = Double.MIN_VALUE;
        double max = Double.MAX_VALUE;

        assertTrue(Bezier2d.isCollinear(new Point(0, 0), new Point(min, 2 * min), new Point(3 * min, 6 * min)));
        assertFalse(Bezier2d.isCollinear(new Point(0, 0), new Point(min, 2 * min), new Point(3 * min, 5 * min)));
        assertTrue(Bezier2d.isCollinear(new Point(-max, -max), new Point(max, max), new Point(min, min)));
        assertFalse(Bezier2d.isCollinear(new Point(-max, -max), new Point(max, max), new Point(min, 0)));
    }

    @Test
    void handlesExactProductsSeparatedByMoreThanOneWord() {
        // Both products underflow in double, but their exact binary exponents differ by 80.
        var origin = new Point(0, 0);
        var second = new Point(0x1.0p-700, 0x1.0p-740);
        var third = new Point(0x1.0p-740, 0x1.0p-700);

        assertFalse(Bezier2d.isCollinear(origin, second, third));
        assertFalse(Bezier2d.isCollinear(origin, third, second));
    }

    @Test
    void agreesWithAnExactIntegerDeterminantAcrossDoubleExponents() {
        RandomGenerator random = new SplittableRandom(0xBE21E2L);
        for (int i = 0; i < 256; i++) {
            var first = new Point(randomCoordinate(random), randomCoordinate(random));
            var second = new Point(randomCoordinate(random), randomCoordinate(random));
            var third = new Point(randomCoordinate(random), randomCoordinate(random));
            assertExactCollinearity(first, second, third);

            // Exercise exact cancellations and their one-ulp perturbations, not just random nonzero determinants.
            var onLineFirst = new Point(first.x(), -first.x());
            var onLineSecond = new Point(second.x(), -second.x());
            var onLineThird = new Point(third.x(), -third.x());
            assertExactCollinearity(onLineFirst, onLineSecond, onLineThird);
            assertExactCollinearity(onLineFirst, onLineSecond, new Point(onLineThird.x(), Math.nextUp(onLineThird.y())));
        }
    }

    @Test
    void picksTheCloserEndpointWhenBisectionCannotProgress() {
        // x(t) = t and y(t) = t²; the adjacent parameters map to y values three ulps apart.
        var curve = new Bezier2d(new Point(0, 0), new Point(0.5, 0), new Point(1, 1));
        double low = 0.625;
        double high = Math.nextUp(low);
        double y = low * low;

        assertEquals(low, curve.xAt(Math.nextUp(y)));
        assertEquals(high, curve.xAt(Math.nextUp(Math.nextUp(y))));
    }

    private static double randomCoordinate(RandomGenerator random) {
        return Math.scalb(random.nextDouble(-1, 1), random.nextInt(-1074, 1024));
    }

    private static void assertExactCollinearity(Point first, Point second, Point third) {
        BigInteger dx1 = inMinValueUnits(second.x()).subtract(inMinValueUnits(first.x()));
        BigInteger dy1 = inMinValueUnits(second.y()).subtract(inMinValueUnits(first.y()));
        BigInteger dx2 = inMinValueUnits(third.x()).subtract(inMinValueUnits(first.x()));
        BigInteger dy2 = inMinValueUnits(third.y()).subtract(inMinValueUnits(first.y()));
        assertEquals(dx1.multiply(dy2).equals(dy1.multiply(dx2)), Bezier2d.isCollinear(first, second, third),
                () -> "Unexpected collinearity for " + List.of(first, second, third));
    }

    private static BigInteger inMinValueUnits(double coordinate) {
        long bits = Double.doubleToRawLongBits(coordinate);
        int exponent = (int) ((bits >>> 52) & 0x7ff);
        long significand = bits & ((1L << 52) - 1);
        if (exponent != 0) {
            significand |= 1L << 52;
        }
        return BigInteger.valueOf(bits < 0 ? -significand : significand).shiftLeft(Math.max(0, exponent - 1));
    }

    private static List<Double> crossingsAt(Bezier2d curve, double y) {
        List<Double> crossings = new ArrayList<>();
        curve.monotonePieces((piece, direction) -> {
            if (piece.start().y() <= y && y < piece.end().y()) {
                crossings.add(piece.xAt(y));
            }
        });
        return crossings;
    }
}