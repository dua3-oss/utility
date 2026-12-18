package com.dua3.utility.math.geometry;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Set;
import java.util.function.ObjIntConsumer;

/** Double-precision Bézier calculations for the area sweep. */
final class Bezier2d {
    private final Point[] controls;

    Bezier2d(Point... controls) {
        this.controls = controls;
    }

    Point start() {
        return controls[0];
    }

    Point end() {
        return controls[controls.length - 1];
    }

    /** Emits pieces monotone in both coordinates, oriented from low to high y. */
    void monotonePieces(ObjIntConsumer<Bezier2d> emit) {
        for (Point point : controls) {
            if (!Double.isFinite(point.x) || !Double.isFinite(point.y)) {
                return;
            }
        }
        // Start the subdivision in the same direction for a contour and its reverse.
        int direction = 1;
        for (int i = 0; i < controls.length / 2; i++) {
            Point p = controls[i];
            Point q = controls[controls.length - 1 - i];
            if (p.y != q.y || p.x != q.x) {
                direction = p.y > q.y || (p.y == q.y && p.x > q.x) ? -1 : 1;
                break;
            }
        }
        Bezier2d piece = direction == 1 ? this : reversed();
        if (controls.length == 2) {
            piece.emitAscending(direction, false, emit);
            return;
        }
        boolean collinear = isCollinear();
        double[] roots = new double[4];
        int count = piece.extrema(true, roots, 0);
        count = piece.extrema(false, roots, count);
        Arrays.sort(roots, 0, count);
        double previous = 0;
        for (int i = 0; i < count; i++) {
            double t = roots[i];
            if (previous < t && t < 1) {
                Split split = piece.split((t - previous) / (1 - previous));
                split.left.emitAscending(direction, collinear, emit);
                piece = split.right;
                previous = t;
            }
        }
        piece.emitAscending(direction, collinear, emit);
    }

    private boolean isCollinear() {
        Point origin = start();
        Point distinct = end();
        for (int i = 1; origin.samePosition(distinct) && i < controls.length - 1; i++) {
            distinct = controls[i];
        }
        for (Point point : controls) {
            if (!point.samePosition(origin) && !point.samePosition(distinct) && !isCollinear(origin, distinct, point)) {
                return false;
            }
        }
        return true;
    }

    /** Tests collinearity of three finite points without rounding their determinant to zero. */
    static boolean isCollinear(Point origin, Point second, Point third) {
        if (origin.x == second.x) {
            return origin.y == second.y || origin.x == third.x;
        }
        if (origin.y == second.y) {
            return origin.y == third.y;
        }

        double left = (third.x - origin.x) * (second.y - origin.y);
        double right = (third.y - origin.y) * (second.x - origin.x);
        // Allow for rounding in the coordinate differences, products and final subtraction.
        double error = 4 * Math.ulp(Math.abs(left) + Math.abs(right));
        if (Math.abs(left - right) > error) {
            return false;
        }
        return exactDeterminantIsZero(origin, second, third);
    }

    private static boolean exactDeterminantIsZero(Point first, Point second, Point third) {
        // Expand the determinant into six products of original coordinates, avoiding rounded differences.
        BinaryProduct[] terms = {
                BinaryProduct.of(first.x, second.y), BinaryProduct.of(-first.y, second.x),
                BinaryProduct.of(second.x, third.y), BinaryProduct.of(-second.y, third.x),
                BinaryProduct.of(third.x, first.y), BinaryProduct.of(-third.y, first.x)
        };
        Arrays.sort(terms, BinaryProduct.LOWEST_EXPONENT_FIRST);

        // Each significand product has at most 106 bits. Summing six of them fits in signed 128 bits
        // because we visit exponents in ascending order and only ever shift the running sum right.
        long high = terms[0].high;
        long low = terms[0].low;
        for (int i = 1; i < terms.length; i++) {
            BinaryProduct term = terms[i];
            int shift = term.exponent - terms[i - 1].exponent;
            if (shift != 0 && (low | high) != 0) {
                int trailingZeros = low == 0 ? Long.SIZE + Long.numberOfTrailingZeros(high)
                        : Long.numberOfTrailingZeros(low);
                if (shift > trailingZeros) {
                    // No remaining term can cancel any bits below its exponent.
                    return false;
                }
                if (shift < Long.SIZE) {
                    low = (low >>> shift) | (high << (Long.SIZE - shift));
                    high >>= shift;
                } else {
                    low = high >> (shift - Long.SIZE);
                    high >>= Long.SIZE - 1;
                }
            }
            long sum = low + term.low;
            high += term.high + (Long.compareUnsigned(sum, low) < 0 ? 1 : 0);
            low = sum;
        }
        return (low | high) == 0;
    }

    /** The exact product {@code (high:low) * 2^exponent}, with a signed 128-bit significand. */
    private record BinaryProduct(long high, long low, int exponent) {
        private static final Comparator<BinaryProduct> LOWEST_EXPONENT_FIRST = Comparator.comparingInt(BinaryProduct::exponent);
        private static final long IMPLICIT_BIT = 1L << 52;

        private static BinaryProduct of(double left, double right) {
            long leftBits = Double.doubleToRawLongBits(left);
            long rightBits = Double.doubleToRawLongBits(right);
            int leftExponent = (int) ((leftBits >>> 52) & 0x7ff);
            int rightExponent = (int) ((rightBits >>> 52) & 0x7ff);
            long leftSignificand = signedSignificand(leftBits, leftExponent);
            long rightSignificand = signedSignificand(rightBits, rightExponent);
            // Subnormal values use the least normal exponent without an implicit leading bit.
            int exponent = Math.max(1, leftExponent) + Math.max(1, rightExponent) - 2 * (1023 + 52);
            return new BinaryProduct(Math.multiplyHigh(leftSignificand, rightSignificand), leftSignificand * rightSignificand, exponent);
        }

        private static long signedSignificand(long bits, int exponent) {
            long significand = (bits & (IMPLICIT_BIT - 1)) | (exponent == 0 ? 0 : IMPLICIT_BIT);
            return bits < 0 ? -significand : significand;
        }
    }

    private void emitAscending(int direction, boolean collinear, ObjIntConsumer<Bezier2d> emit) {
        Point a = start();
        Point b = end();
        // After splitting at extrema, a collinear piece covers exactly its chord.
        if (a.y < b.y) {
            emit.accept(collinear ? new Bezier2d(a, b) : this, direction);
        } else {
            if (a.y > b.y) {
                emit.accept(collinear ? new Bezier2d(b, a) : reversed(), -direction);
            }
        }
    }

    private int extrema(boolean x, double[] roots, int count) {
        double d0 = coordinate(1, x) - coordinate(0, x);
        double d1 = coordinate(2, x) - coordinate(1, x);
        double a = controls.length == 3 ? 0 : (coordinate(3, x) - coordinate(2, x) - d1) - (d1 - d0);
        double b = (controls.length - 2) * (d1 - d0);
        if (a == 0) {
            if (b != 0) {
                roots[count++] = -d0 / b;
            }
        } else {
            double discriminant = Math.fma(b, b, -4 * a * d0);
            if (discriminant > 0) {
                double q = -0.5 * (b + Math.copySign(Math.sqrt(discriminant), b));
                roots[count++] = q / a;
                roots[count++] = d0 / q;
            }
        }
        return count;
    }

    double xAt(double y) {
        return evaluate(parameterAt(y), true);
    }

    private double parameterAt(double y) {
        if (y <= start().y) {
            return 0;
        }
        if (y >= end().y) {
            return 1;
        }
        if (controls.length == 2) {
            return (y - start().y) / (end().y - start().y);
        }
        double low = 0;
        double high = 1;
        for (;;) {
            double mid = (low + high) * 0.5;
            if (!(low < mid && mid < high)) {
                // The bracket cannot shrink further. Choose by y error, not by midpoint rounding.
                return y - evaluate(low, false) <= evaluate(high, false) - y ? low : high;
            }
            double value = evaluate(mid, false);
            if (value == y) {
                return mid;
            } else if (value < y) {
                low = mid;
            } else {
                high = mid;
            }
        }
    }

    private double evaluate(double t, boolean x) {
        if (t == 0 || t == 1) {
            return coordinate(t == 0 ? 0 : controls.length - 1, x);
        }
        double a = lerp(coordinate(0, x), coordinate(1, x), t);
        if (controls.length == 2) {
            return a;
        }
        double b = lerp(coordinate(1, x), coordinate(2, x), t);
        if (controls.length == 3) {
            return lerp(a, b, t);
        }
        double c = lerp(coordinate(2, x), coordinate(3, x), t);
        return lerp(lerp(a, b, t), lerp(b, c, t), t);
    }

    private double coordinate(int index, boolean x) {
        return x ? controls[index].x : controls[index].y;
    }

    private Bezier2d reversed() {
        Point[] points = new Point[controls.length];
        for (int i = 0; i < controls.length; i++) {
            points[i] = controls[controls.length - 1 - i];
        }
        return new Bezier2d(points);
    }

    private Split split(double t) {
        Point[] left = new Point[controls.length];
        Point[] right = controls.clone();
        left[0] = right[0];
        for (int i = 1; i < controls.length; i++) {
            for (int j = 0; j < controls.length - i; j++) {
                right[j] = right[j].lerp(right[j + 1], t);
            }
            left[i] = right[0];
        }
        return new Split(new Bezier2d(left), new Bezier2d(right));
    }

    private Bezier2d slice(double low, double high) {
        double t0 = parameterAt(low);
        double t1 = parameterAt(high);
        var left = t1 == 1 ? this : split(t1).left;
        return t0 == 0 ? left : left.split(t0 / t1).right;
    }

    private double roundoff(boolean x) {
        double max = 0;
        for (int i = 0; i < controls.length; i++) {
            max = Math.max(max, Math.abs(coordinate(i, x)));
        }
        return 8 * Math.ulp(max);
    }

    private Point cubicControl(int i) {
        return switch (controls.length) {
            case 2 -> start().lerp(end(), i / 3.0);
            case 3 -> switch (i) {
                case 0 -> start();
                case 3 -> end();
                default -> (i == 1 ? start() : end()).lerp(controls[1], 2.0 / 3);
            };
            default -> controls[i];
        };
    }

    private boolean sameControls(Bezier2d other, double toleranceX, double toleranceY) {
        for (int i = 0; i < 4; i++) {
            Point a = cubicControl(i);
            Point b = other.cubicControl(i);
            if (Math.abs(a.x - b.x) > toleranceX || Math.abs(a.y - b.y) > toleranceY) {
                return false;
            }
        }
        return true;
    }

    boolean hasSpanTo(Bezier2d other, double x, double otherX, double low, double high) {
        if (x >= otherX) {
            return false;
        }
        double toleranceX = Math.max(roundoff(true), other.roundoff(true));
        return otherX - x > toleranceX || !slice(low, high).sameControls(other.slice(low, high), toleranceX,
                Math.max(roundoff(false), other.roundoff(false)));
    }

    void addCrossingLevels(Bezier2d other, double low, double high, Set<Double> levels) {
        if (Math.max(start().x, end().x) < Math.min(other.start().x, other.end().x)
                || Math.max(other.start().x, other.end().x) < Math.min(start().x, end().x)) {
            return;
        }
        if (controls.length == 2 && other.controls.length == 2) {
            double d0 = xAt(low) - other.xAt(low);
            double d1 = xAt(high) - other.xAt(high);
            if ((d0 < 0 && d1 > 0) || (d0 > 0 && d1 < 0)) {
                levels.add(lerp(low, high, d0 / (d0 - d1)));
            }
            return;
        }
        double toleranceX = Math.max(roundoff(true), other.roundoff(true));
        double toleranceY = Math.max(roundoff(false), other.roundoff(false));
        Bezier2d a = slice(low, high);
        Bezier2d b = other.slice(low, high);
        if (!a.sameControls(b, toleranceX, toleranceY)) {
            addCrossingLevels(a, b, low, high, toleranceX, toleranceY, levels);
        }
    }

    private static void addCrossingLevels(Bezier2d a, Bezier2d b, double low, double high,
                                          double toleranceX, double toleranceY, Set<Double> levels) {
        // Project the control hulls onto the normal of a's chord. Disjoint projections
        // rule out crossings, even for nearly parallel edges with overlapping x ranges.
        Point origin = a.start();
        double dx = a.end().x - origin.x;
        double dy = high - low;
        double scale = Math.max(Math.abs(dx), dy);
        double nx = dy / scale;
        double ny = -dx / scale;
        Range ra = a.project(origin, nx, ny);
        Range rb = b.project(origin, nx, ny);
        double tolerance = nx * toleranceX + Math.abs(ny) * toleranceY;
        if (ra.max < rb.min - tolerance || rb.max < ra.min - tolerance) {
            return;
        }
        double mid = low + dy * 0.5;
        if (!(low < mid && mid < high)) {
            return;
        }
        if (Math.max(ra.max - rb.min, rb.max - ra.min) <= 2 * tolerance || dy <= toleranceY) {
            double d0 = a.start().x - b.start().x;
            double d1 = a.end().x - b.end().x;
            // Refine a crossing bracket; use the midpoint for tangencies.
            levels.add((d0 < 0 && d1 > 0) || (d0 > 0 && d1 < 0) ? lerp(low, high, d0 / (d0 - d1)) : mid);
            return;
        }
        Split sa = a.split(a.parameterAt(mid));
        Split sb = b.split(b.parameterAt(mid));
        addCrossingLevels(sa.left, sb.left, low, mid, toleranceX, toleranceY, levels);
        addCrossingLevels(sa.right, sb.right, mid, high, toleranceX, toleranceY, levels);
    }

    private Range project(Point origin, double nx, double ny) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (Point point : controls) {
            double value = Math.fma(point.x - origin.x, nx, (point.y - origin.y) * ny);
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        return new Range(min, max);
    }

    private static double lerp(double a, double b, double t) {
        return t <= 0.5 ? Math.fma(b - a, t, a) : Math.fma(a - b, 1 - t, b);
    }

    record Point(double x, double y) {
        private boolean samePosition(Point other) {
            return x == other.x && y == other.y;
        }

        private Point lerp(Point other, double t) {
            return new Point(Bezier2d.lerp(x, other.x, t), Bezier2d.lerp(y, other.y, t));
        }
    }

    private record Split(Bezier2d left, Bezier2d right) {}

    private record Range(double min, double max) {}
}