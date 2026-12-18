package com.dua3.utility.math;

import com.dua3.utility.math.geometry.AffineTransformation2f;
import com.dua3.utility.math.geometry.Area2f;
import com.dua3.utility.math.geometry.Path2f;
import com.dua3.utility.math.geometry.Rectangle2f;
import org.junit.jupiter.api.Test;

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
}