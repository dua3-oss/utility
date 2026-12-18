package com.dua3.utility.math.geometry;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Represents a 2-dimensional arc curve.
 */
public final class Arc2f extends AbstractCurve2f {
    /**
     * The name of the segment type.
     */
    public static final String NAME = "ARC";

    private final float rx;
    private final float ry;
    private final float angle;
    private final boolean largeArc;
    private final boolean sweep;

    /**
     * Represents a 2-dimensional arc curve.
     *
     * @param path     the path this curve belongs to
     * @param b0       the index of the starting vertex
     * @param b1       the index of the ending vertex
     * @param rx       the x-radius of the arc
     * @param ry       the y-radius of the arc
     * @param angle    the angle of the arc in radians
     * @param largeArc true if the arc is greater than 180 degrees, false otherwise
     * @param sweep    true if the arc sweeps in a positive angle direction, false otherwise
     */
    Arc2f(Path2fImpl path, int b0, int b1, float rx, float ry, float angle, boolean largeArc, boolean sweep) {
        super(path, b0, b1);
        this.rx = rx;
        this.ry = ry;
        this.angle = angle;
        this.largeArc = largeArc;
        this.sweep = sweep;
    }

    @Override
    public String name() {
        return NAME;
    }

    /**
     * Returns the x-radius of the arc curve.
     *
     * @return the x-radius of the arc curve
     */
    public float rx() {
        return rx;
    }

    /**
     * Returns the y-radius of the arc curve.
     *
     * @return the y-radius of the arc curve
     */
    public float ry() {
        return ry;
    }

    /**
     * Returns the angle of the arc curve in radians.
     *
     * @return the angle of the arc curve in radians
     */
    public float angle() {
        return angle;
    }

    /**
     * Returns the value of the largeArc property for the {@code Arc2f} object.
     *
     * @return true if the arc is greater than 180 degrees, false otherwise
     */
    public boolean largeArc() {
        return largeArc;
    }

    /**
     * Returns the value of the sweep property for the {@code Arc2f} object.
     *
     * @return true if the arc sweeps in a positive angle direction, false otherwise
     */
    public boolean sweep() {
        return sweep;
    }

    /**
     * Approximates an elliptical arc with cubic Bézier segments.
     *
     * @param p0 the starting point of the arc
     * @param p1 the ending point of the arc
     * @param r the radii of the ellipse
     * @param angle the rotation of the ellipse in radians
     * @param largeArc whether to draw the larger arc segment
     * @param sweep whether to sweep in the positive angular direction
     * @param moveTo receives the initial point of a nondegenerate arc
     * @param generateBezierSegment receives the two controls and endpoint of each cubic segment
     */
    public static void approximate(
            Vector2f p0, Vector2f p1, Vector2f r, float angle, boolean largeArc, boolean sweep,
            Consumer<Vector2f> moveTo, Consumer<Vector2f[]> generateBezierSegment) {
        if (r.x() == 0.0f || r.y() == 0.0f || p0.equals(p1)) {
            if (2 * Math.max(r.x(), r.y()) <= p1.subtract(p0).length()) {
                throw new IllegalArgumentException("no solution: points are equal or rx or ry is zero and the distance between points is too great");
            }
            Vector2f center = Vector2f.of((p0.x() + p1.x()) / 2, (p0.y() + p1.y()) / 2);
            generateBezierSegment.accept(new Vector2f[]{center, center, p1});
            return;
        }

        // Rotate and scale to the unit circle before finding the center and sweep.
        AffineTransformation2f at = AffineTransformation2f.combine(
                AffineTransformation2f.rotate(-angle),
                AffineTransformation2f.scale(1 / r.x(), 1 / r.y())
        );
        AffineTransformation2f atI = AffineTransformation2f.combine(
                AffineTransformation2f.scale(r.x(), r.y()),
                AffineTransformation2f.rotate(angle)
        );
        Vector2f p0l = at.transform(p0);
        Vector2f p1l = at.transform(p1);

        double sign = sweep == largeArc ? 1.0 : -1.0;
        double mx = (p1l.x() - p0l.x()) / 2;
        double my = (p1l.y() - p0l.y()) / 2;
        double slen2 = Math.min(1.0, mx * mx + my * my);
        double factor = sign * Math.sqrt((1 - slen2) / slen2);
        double cx = p0l.x() + mx + factor * my;
        double cy = p0l.y() + my - factor * mx;
        Vector2f cl = Vector2f.of((float) cx, (float) cy);
        double startAngle = Math.atan2(p0l.y() - cy, p0l.x() - cx);
        double endAngle = Math.atan2(p1l.y() - cl.y(), p1l.x() - cl.x());
        float sweepSign = sweep ? 1 : -1;
        if (sweepSign * endAngle < sweepSign * startAngle) {
            endAngle += sweepSign * 2 * Math.PI;
        }
        double sweepAngle = endAngle - startAngle;
        if (sweepSign * sweepAngle <= Math.PI && largeArc) {
            sweepAngle = 2 * Math.PI - sweepAngle;
        }

        int segments = (int) Math.ceil(Math.abs(sweepAngle) / (Math.PI / 4));
        AffineTransformation2f atB = AffineTransformation2f.combine(AffineTransformation2f.translate(cl.x(), cl.y()), atI);
        double cosCurrent = Math.cos(startAngle);
        double sinCurrent = Math.sin(startAngle);
        double f = (4.0 / 3.0) * Math.tan(sweepAngle / segments / 4.0);
        moveTo.accept(atB.transform(Vector2f.of((float) cosCurrent, (float) sinCurrent)));
        for (int i = 0; i < segments; i++) {
            double nextAngle = startAngle + (i + 1) * sweepAngle / segments;
            double cosNext = Math.cos(nextAngle);
            double sinNext = Math.sin(nextAngle);
            generateBezierSegment.accept(new Vector2f[]{
                    atB.transform(Vector2f.of((float) (cosCurrent - f * sinCurrent), (float) (sinCurrent + f * cosCurrent))),
                    atB.transform(Vector2f.of((float) (cosNext + f * sinNext), (float) (sinNext - f * cosNext))),
                    atB.transform(Vector2f.of((float) cosNext, (float) sinNext)),
            });
            sinCurrent = sinNext;
            cosCurrent = cosNext;
        }
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(16 + 16 * numberOfControls());

        sb.append(getClass().getSimpleName()).append("{");
        appendControlPoints(sb);
        sb.append(String.format(Locale.ROOT, ", [r](%f,%f)", rx, ry));
        sb.append(String.format(Locale.ROOT, ", %frad", angle));
        sb.append(String.format(Locale.ROOT, ", largeArc(%d)", largeArc ? 1 : 0));
        sb.append(String.format(Locale.ROOT, ", sweep(%d)", sweep ? 1 : 0));
        sb.append("}");

        return sb.toString();
    }
}
