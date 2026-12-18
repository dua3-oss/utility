package com.dua3.utility.math.geometry;

import com.dua3.utility.awt.AwtGraphics;
import com.dua3.utility.awt.AwtUtil;

import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;

/**
 * An immutable region in two-dimensional space.
 */
public final class Area2f {
    private final Area area;

    private Area2f(Area area) {
        this.area = area;
    }

    /**
     * Creates the region covered by a transformed rectangle.
     *
     * @param rectangle the rectangle before transformation
     * @param transformation the transformation to apply
     * @return the transformed region
     */
    public static Area2f of(Rectangle2f rectangle, AffineTransformation2f transformation) {
        var rect = new Rectangle2D.Float(rectangle.xMin(), rectangle.yMin(), rectangle.width(), rectangle.height());
        return new Area2f(new Area(AwtGraphics.convert(transformation).createTransformedShape(rect)));
    }

    /**
     * Intersects this region with the filled area of a path.
     *
     * @param path the path to intersect with this region
     * @return the intersection, without changing this region
     */
    public Area2f intersect(Path2f path) {
        var intersection = new Area(area);
        intersection.intersect(new Area(AwtUtil.convertToAwtPath(path)));
        return new Area2f(intersection);
    }

    /**
     * Returns the axis-aligned bounds of this region.
     *
     * @return the bounding rectangle
     */
    public Rectangle2f bounds() {
        Rectangle2D r = area.getBounds2D();
        return new Rectangle2f((float) r.getX(), (float) r.getY(), (float) r.getWidth(), (float) r.getHeight());
    }

    /**
     * Tests whether a point is inside this region.
     *
     * @param x the x-coordinate of the point
     * @param y the y-coordinate of the point
     * @return whether the point is inside the region
     */
    public boolean contains(double x, double y) {
        return area.contains(x, y);
    }
}