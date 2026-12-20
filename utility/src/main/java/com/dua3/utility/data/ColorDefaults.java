package com.dua3.utility.data;

/**
 * Default operations for {@link Color}. Use {@code Color} as the type for color values.
 * The JVM initializes interfaces that declare default methods when it initializes their implementing
 * classes. Declaring the defaults here lets {@link RGBColor} initialize independently of the palette
 * defined in {@code Color}.
 */
public sealed interface ColorDefaults permits Color {
    /**
     * Get the color value as an integer in ARGB order.
     *
     * @return this color encoded as an integer value in ARGB order
     */
    int argb();

    /**
     * Test if this color is opaque.
     *
     * @return true if the color uses the maximum alpha value
     */
    boolean isOpaque();

    /**
     * Get hex-string in ARGB form for this color.
     *
     * @return hex-string
     */
    default String toArgb() {
        return "#" + Color.HEX_FORMAT.toHexDigits(argb());
    }

    /**
     * Get hex-string in RGBA form for this color.
     *
     * @return hex-string
     */
    default String toRgba() {
        return "#" + Color.HEX_FORMAT.toHexDigits(rgba());
    }

    /**
     * Convert this color to {@link RGBColor}.
     *
     * @return this color as RGBColor instance
     */
    default RGBColor toRGBColor() {
        return RGBColor.valueOf(argb());
    }

    /**
     * Convert this color to {@link HSVColor}.
     *
     * @return this color as an HSVColor instance
     */
    default HSVColor toHSVColor() {
        return HSVColor.valueOf(argb());
    }

    /**
     * Convert this color to {@link HSLColor}.
     *
     * @return this color as an HSLColor instance
     */
    default HSLColor toHSLColor() {
        return HSLColor.valueOf(argb());
    }

    /**
     * Get CSS compatible string representation of this color.
     * <p>
     * Opaque colors are represented as three component hex strings, i. e. "#ff0000" for red.
     * Colors using transparency are represented as four component hex strings in rrggbbaa format.
     *
     * @return this color as hex value (in rgb or rgba representation)
     */
    default String toCss() {
        if (!isOpaque()) {
            return toRgba();
        } else {
            return "#" + Color.HEX_FORMAT.toHexDigits(rgba()).substring(0, 6);
        }
    }

    /**
     * Get the color value as an integer in RGBA order.
     *
     * @return this color encoded as an integer value
     */
    default int rgba() {
        return Integer.rotateLeft(argb(), 8);
    }

    /**
     * Get the color components.
     *
     * @return byte array of size 4 containing this color's components in argb order
     */
    @SuppressWarnings("NumericCastThatLosesPrecision")
    default byte[] toByteArray() {
        int argb = argb();

        byte a = (byte) ((argb >> RGBColor.SHIFT_A) & 0xff);
        byte r = (byte) ((argb >> RGBColor.SHIFT_R) & 0xff);
        byte g = (byte) ((argb >> RGBColor.SHIFT_G) & 0xff);
        byte b = (byte) ((argb >> RGBColor.SHIFT_B) & 0xff);

        return new byte[]{a, r, g, b};
    }

    /**
     * Get the color components.
     *
     * @return byte array of size 3 containing this color's components in rgb order
     */
    @SuppressWarnings("NumericCastThatLosesPrecision")
    default byte[] toByteArrayRGB() {
        int argb = argb();

        byte r = (byte) ((argb >> RGBColor.SHIFT_R) & 0xff);
        byte g = (byte) ((argb >> RGBColor.SHIFT_G) & 0xff);
        byte b = (byte) ((argb >> RGBColor.SHIFT_B) & 0xff);

        return new byte[]{r, g, b};
    }

    /**
     * Calculates the relative luminance of the color based on its RGB components.
     * The formula used is a weighted sum of the linearized RGB components
     * following the ITU-R BT.709 standard.
     *
     * @return the relative luminance of the color, a double value in the range [0..1]
     */
    default double luminance() {
        RGBColor rgb = toRGBColor();
        return 0.2126 * linear(rgb.rf()) + 0.7152 * linear(rgb.gf()) + 0.0722 * linear(rgb.bf());
    }

    /**
     * Computes the linearized value of the input color component based on the
     * sRGB color space transformation rules.
     *
     * @param c the input color component, a double value in the range [0..1]
     * @return the linearized color component, a double value
     */
    private static double linear(double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
