package com.dua3.utility.math.geometry;

import com.dua3.utility.math.geometry.Bezier2d.Point;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * An immutable region in two-dimensional space.
 */
public final class Area2f {
    private static final Rectangle2f EMPTY_BOUNDS = new Rectangle2f(0, 0, 0, 0);
    private static final Area2f EMPTY = new Area2f(List.of(), 0);

    private final List<Edge> edges;
    private final int shapeCount;
    private final Rectangle2f bounds;

    private Area2f(List<Edge> edges, int shapeCount) {
        this.edges = List.copyOf(edges);
        this.shapeCount = shapeCount;
        this.bounds = computeBounds(edges, shapeCount);
    }

    /**
     * Creates the region covered by a transformed rectangle.
     *
     * @param rectangle the rectangle before transformation
     * @param transformation the transformation to apply
     * @return the transformed region
     */
    public static Area2f of(Rectangle2f rectangle, AffineTransformation2f transformation) {
        double determinant = (double) transformation.a() * transformation.e() - (double) transformation.b() * transformation.d();
        if (rectangle.width() <= 0 || rectangle.height() <= 0 || determinant == 0) {
            return EMPTY;
        }
        double x0 = rectangle.xMin();
        double y0 = rectangle.yMin();
        double x1 = x0 + rectangle.width();
        double y1 = y0 + rectangle.height();
        Point p0 = transform(x0, y0, transformation);
        Point p1 = transform(x1, y0, transformation);
        Point p2 = transform(x1, y1, transformation);
        Point p3 = transform(x0, y1, transformation);
        List<Edge> edges = new ArrayList<>(4);
        addEdge(edges, 0, p0, p1);
        addEdge(edges, 0, p1, p2);
        addEdge(edges, 0, p2, p3);
        addEdge(edges, 0, p3, p0);
        return new Area2f(edges, 1);
    }

    /**
     * Intersects this region with the filled area of a path using the nonzero winding rule.
     * Open contours are implicitly closed. Quadratic and cubic Bézier boundaries are preserved;
     * elliptical arcs use the same cubic approximation as rendering.
     *
     * @param path the path to intersect with this region
     * @return the intersection, without changing this region
     */
    public Area2f intersect(Path2f path) {
        if (bounds == EMPTY_BOUNDS || path.segments().isEmpty()) {
            return EMPTY;
        }
        List<Edge> clipped = new ArrayList<>(edges);
        appendPath(clipped, path, shapeCount);
        if (clipped.size() == edges.size()) {
            return EMPTY;
        }
        var intersection = new Area2f(clipped, shapeCount + 1);
        return intersection.bounds == EMPTY_BOUNDS ? EMPTY : intersection;
    }

    /**
     * Returns the axis-aligned bounds of this region.
     *
     * @return the bounding rectangle
     */
    public Rectangle2f bounds() {
        return bounds;
    }

    /**
     * Tests whether a point is inside this region.
     *
     * @param x the x-coordinate of the point
     * @param y the y-coordinate of the point
     * @return whether the point is inside the region
     */
    public boolean contains(double x, double y) {
        if (bounds == EMPTY_BOUNDS || !Double.isFinite(x) || !Double.isFinite(y)) {
            return false;
        }
        int[] winding = new int[shapeCount];
        for (Edge edge : edges) {
            if (edge.lowY() <= y && y < edge.highY() && x >= edge.curve.xAt(y)) {
                winding[edge.shape] += edge.direction;
            }
        }
        for (int count : winding) {
            if (count == 0) {
                return false;
            }
        }
        return true;
    }

    private static Rectangle2f computeBounds(List<Edge> edges, int shapeCount) {
        var sorted = new ArrayList<>(edges);
        sorted.sort(Comparator.comparingDouble(Edge::lowY));
        var levels = sweepLevels(sorted);

        // Between vertices, extrema and crossings, the order of the edges is constant.
        // Intersect the filled spans at the midpoint; each edge is monotone in x and y.
        var active = new ArrayList<Edge>();
        var crossings = new ArrayList<Crossing>();
        int[] winding = new int[shapeCount];
        int next = 0;
        double lowY = Double.NEGATIVE_INFINITY;
        double xMin = Double.POSITIVE_INFINITY;
        double yMin = Double.POSITIVE_INFINITY;
        double xMax = Double.NEGATIVE_INFINITY;
        double yMax = Double.NEGATIVE_INFINITY;
        for (double highY : levels) {
            double y = lowY + (highY - lowY) / 2;
            double startY = lowY;
            lowY = highY;
            if (!(startY < y && y < highY)) {
                continue;
            }
            active.removeIf(edge -> edge.highY() <= startY);
            while (next < sorted.size() && sorted.get(next).lowY() <= startY) {
                Edge edge = sorted.get(next++);
                if (edge.highY() > startY) {
                    active.add(edge);
                }
            }
            crossings.clear();
            for (Edge edge : active) {
                crossings.add(new Crossing(edge, edge.curve.xAt(y)));
            }
            crossings.sort(Comparator.comparingDouble(Crossing::x));
            Arrays.fill(winding, 0);
            int inside = 0;
            for (int i = 0; i + 1 < crossings.size(); i++) {
                Crossing leftCrossing = crossings.get(i);
                Crossing rightCrossing = crossings.get(i + 1);
                Edge left = leftCrossing.edge;
                Edge right = rightCrossing.edge;
                int before = winding[left.shape];
                int after = before + left.direction;
                winding[left.shape] = after;
                if (before == 0) {
                    inside++;
                } else {
                    if (after == 0) {
                        inside--;
                    }
                }
                if (inside == shapeCount && left.curve.hasSpanTo(right.curve, leftCrossing.x, rightCrossing.x, startY, highY)) {
                    xMin = Math.min(xMin, Math.min(left.curve.xAt(startY), left.curve.xAt(highY)));
                    xMax = Math.max(xMax, Math.max(right.curve.xAt(startY), right.curve.xAt(highY)));
                    yMin = Math.min(yMin, startY);
                    yMax = highY;
                }
            }
        }
        return xMin < xMax
                ? new Rectangle2f((float) xMin, (float) yMin, (float) (xMax - xMin), (float) (yMax - yMin))
                : EMPTY_BOUNDS;
    }

    private static TreeSet<Double> sweepLevels(List<Edge> sorted) {
        var levels = new TreeSet<Double>();
        for (int i = 0; i < sorted.size(); i++) {
            Edge a = sorted.get(i);
            levels.add(a.lowY());
            levels.add(a.highY());
            for (int j = i + 1; j < sorted.size(); j++) {
                Edge b = sorted.get(j);
                double low = b.lowY();
                if (low >= a.highY()) {
                    break;
                }
                a.curve.addCrossingLevels(b.curve, low, Math.min(a.highY(), b.highY()), levels);
            }
        }
        return levels;
    }

    private static void appendPath(List<Edge> edges, Path2f path, int shape) {
        Point start = new Point(0, 0);
        Point current = start;
        for (Segment2f segment : path.segments()) {
            switch (segment) {
                case MoveTo2f move -> {
                    addEdge(edges, shape, current, start);
                    start = current = point(move.end());
                }
                case ClosePath2f ignored -> {
                    addEdge(edges, shape, current, start);
                    current = start;
                }
                case Line2f line -> {
                    Point end = point(line.end());
                    addEdge(edges, shape, current, end);
                    current = end;
                }
                case Curve2f curve -> {
                    Point end = point(curve.end());
                    Point control = point(curve.control(1));
                    if (curve.numberOfControls() == 3) {
                        addEdge(edges, shape, current, control, end);
                    } else {
                        addEdge(edges, shape, current, control, point(curve.control(2)), end);
                    }
                    current = end;
                }
                case Arc2f arc -> {
                    appendArc(edges, arc, current, shape);
                    current = point(arc.end());
                }
                default -> throw new IllegalArgumentException("Unsupported path segment: " + segment);
            }
        }
        addEdge(edges, shape, current, start);
    }

    private static void appendArc(List<Edge> edges, Arc2f arc, Point start, int shape) {
        Point end = point(arc.end());
        if (arc.rx() == 0 || arc.ry() == 0 || arc.start().equals(arc.end())) {
            addEdge(edges, shape, start, end);
            return;
        }
        List<Vector2f[]> cubics = new ArrayList<>();
        Arc2f.approximate(arc.start(), arc.end(), Vector2f.of(arc.rx(), arc.ry()), arc.angle(), arc.largeArc(), arc.sweep(),
                ignored -> { }, cubics::add);
        Point current = start;
        for (var it = cubics.iterator(); it.hasNext(); ) {
            var cubic = it.next();
            Point next = it.hasNext() ? point(cubic[2]) : end;
            addEdge(edges, shape, current, point(cubic[0]), point(cubic[1]), next);
            current = next;
        }
    }


    private static void addEdge(List<Edge> edges, int shape, Point... controls) {
        new Bezier2d(controls).monotonePieces((curve, direction) -> edges.add(new Edge(curve, direction, shape)));
    }

    private static Point point(Vector2f v) {
        return new Point(v.x(), v.y());
    }

    private static Point transform(double x, double y, AffineTransformation2f t) {
        return new Point(t.a() * x + t.b() * y + t.c(), t.d() * x + t.e() * y + t.f());
    }

    private record Edge(Bezier2d curve, int direction, int shape) {
        double lowY() {
            return curve.start().y();
        }

        double highY() {
            return curve.end().y();
        }
    }

    private record Crossing(Edge edge, double x) {}
}