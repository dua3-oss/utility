package com.dua3.utility.text;

import com.dua3.utility.math.geometry.Rectangle2f;

/**
 * An interface defining a text measuring operation.
 */
public interface TextMeasurer {
    /**
     * Measure the supplied text dimension using the {@link Font} this measurer corresponds to.
     * @param s the string to be measured
     * @return the bounds when s is rendered with the corresponding {@code Font}.
     */
    Rectangle2f measureText(String s);

    /**
     * Return the {@link Font} this instance belongs to.
     * @return the {@code Font}
     */
    Font getFont();
}
