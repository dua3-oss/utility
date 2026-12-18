package com.dua3.utility.data;

import com.dua3.utility.awt.AwtGraphics;
import com.dua3.utility.awt.AwtImageUtil;
import com.dua3.utility.io.IoUtil;
import com.dua3.utility.io.Payload;
import com.dua3.utility.spi.SpiLoader;
import com.dua3.utility.ui.Graphics;
import org.jspecify.annotations.Nullable;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.awt.image.WritableRaster;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Interface for Image handling utility classes. The concrete implementation is automatically chosen at runtime.
 * @param <I> the image type returned by methods that create new images, i.e., {@link #load(Payload)},
 * @param <M> the image type returned by methods that create new buffered images, i.e.,
 * {@link #createImage(int, int)} (int, int)}, {@link #createImage(int, int)} (int, int, int[])}, etc.
 */
public interface ImageUtil<I extends Image, M extends MutableImage> {
    /**
     * Represents the MIME type for PNG (Portable Network Graphics) image files.
     */
    String MIME_TYPE_PNG = "image/png";
    /**
     * Represents the MIME type for JPEG image files.
     */
    String MIME_TYPE_JPEG = "image/jpeg";
    /**
     * Represents the MIME type for GIF (Graphics Interchange Format) images.
     */
    String MIME_TYPE_GIF = "image/gif";
    /**
     * Represents the MIME type for BMP image files.
     */
    String MIME_TYPE_BMP = "image/bmp";
    /**
     * Represents the MIME type shared by lossy, lossless, and extended WebP images.
     */
    String MIME_TYPE_WEBP = "image/webp";
    /**
     * A constant representing the MIME type for TIFF (Tagged Image File Format) images.
     */
    String MIME_TYPE_TIFF = "image/tiff";
    /**
     * A constant that represents the MIME type for icon images (image/x-icon).
     */
    String MIME_TYPE_X_ICON = "image/x-icon";

    /**
     * Defines the options available for loading images. These options determine
     * how the image loading process handles memory and data retention.
     */
    enum LoadOption {
        /**
         * Automatically determines whether to retain the original data. JPEG and lossy WebP images retain their
         * original bytes. Other images use PNG as their default output format.
         */
        AUTOMATIC,
        /**
         * Retain the original image data to be written out again later in {@link #write(Image, OutputStream, String)}.
         */
        RETAIN_DATA,
        /**
         * Retain only the decoded pixels and use PNG as the default output format.
         */
        DONT_RETAIN_DATA
    }

    /** The compression to use when encoding an image for saving. */
    enum SaveOption {
        /** Allow lossy compression. */
        LOSSY,
        /** Preserve the decoded pixels. */
        LOSSLESS;

        private SaveFormat fallbackFormat() {
            return switch (this) {
                case LOSSY -> new SaveFormat(MIME_TYPE_JPEG, "jpg");
                case LOSSLESS -> new SaveFormat(MIME_TYPE_PNG, "png");
            };
        }
    }

    /**
     * The suggested format for saving an image.
     *
     * @param mimeType the MIME type
     * @param extension the filename extension without a leading dot
     */
    record SaveFormat(String mimeType, String extension) {}

    /**
     * Magic numbers for known image formats. Use {@link Magic#getMimeType(Payload)} to include
     * signatures longer than eight bytes, such as WebP.
     */
    Magic MAGIC = new Magic(List.of(
            // PNG: 89 50 4E 47 0D 0A 1A 0A
            Magic.MagicNumber.of(MIME_TYPE_PNG, 0x89504E470D0A1A0AL, 0xFFFFFFFFFFFFFFFFL),

            // JPEG: FF D8 FF (Masks only the first 3 bytes, ignores the remaining 5)
            Magic.MagicNumber.of(MIME_TYPE_JPEG, 0xFFD8FF0000000000L, 0xFFFFFF0000000000L),

            // GIF89a: 47 49 46 38 39 61 (GIF89a -> G I F 8 9 a)
            Magic.MagicNumber.of(MIME_TYPE_GIF, 0x4749463839610000L, 0xFFFFFFFFFFFF0000L),

            // GIF87a: 47 49 46 38 37 61 (GIF87a -> G I F 8 7 a)
            Magic.MagicNumber.of(MIME_TYPE_GIF, 0x4749463837610000L, 0xFFFFFFFFFFFF0000L),

            // BMP: 42 4D (BM - Masks first 2 bytes)
            Magic.MagicNumber.of(MIME_TYPE_BMP, 0x424D000000000000L, 0xFFFF000000000000L),

            // WebP: RIFF, four size bytes, WEBP, then VP8 (lossy), VP8L (lossless), or VP8X (extended)
            Magic.MagicNumber.of(MIME_TYPE_WEBP, 0x5249464600000000L, 0xFFFFFFFF00000000L, 0x5745425056503820L),
            Magic.MagicNumber.of(MIME_TYPE_WEBP, 0x5249464600000000L, 0xFFFFFFFF00000000L, 0x574542505650384CL),
            Magic.MagicNumber.of(MIME_TYPE_WEBP, 0x5249464600000000L, 0xFFFFFFFF00000000L, 0x5745425056503858L),

            // TIFF (Little Endian): 49 49 2A 00
            Magic.MagicNumber.of(MIME_TYPE_TIFF, 0x49492A0000000000L, 0xFFFFFFFF00000000L),

            // TIFF (Big Endian): 4D 4D 00 2A
            Magic.MagicNumber.of(MIME_TYPE_TIFF, 0x4D4D002A00000000L, 0xFFFFFFFF00000000L),

            // ICO (Windows Icon): 00 00 01 00
            Magic.MagicNumber.of(MIME_TYPE_X_ICON, 0x0000010000000000L, 0xFFFFFFFF00000000L)
    ));

    /**
     * Get FontUtil instance.
     *
     * @return the default FontUtil instance
     */
    @SuppressWarnings({"java:S1452", "java:S2694"}) // accepted
    static ImageUtil<? extends Image, ? extends MutableImage> getInstance() {
        final class SingletonHolder {
            static final ImageUtil<?, ?> INSTANCE = SpiLoader.builder(ImageUtilProvider.class)
                    .defaultSupplier(() -> AwtImageUtil::getInstance)
                    .build()
                    .load()
                    .get();

            private SingletonHolder() {}
        }

        return SingletonHolder.INSTANCE;
    }

    /**
     * Load image.
     *
     * @param payload the {@link Payload} to load the image from
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(Payload payload) throws IOException {
        return load(payload, LoadOption.AUTOMATIC);
    }

    /**
     * Load image.
     *
     * @param in the stream to load the image from
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(InputStream in) throws IOException {
        return load(Payload.fromInputStream(in), LoadOption.AUTOMATIC);
    }

    /**
     * Load image.
     *
     * @param uri the image URI
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(URI uri) throws IOException {
        return load(Payload.fromUri(uri), LoadOption.AUTOMATIC);
    }

    /**
     * Load image.
     *
     * @param path the image path
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(Path path) throws IOException {
        return load(Payload.fromPath(path), LoadOption.AUTOMATIC);
    }


    /**
     * Load image.
     *
     * @param url the image URL
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(URL url) throws IOException {
        return load(Payload.fromUrl(url));
    }

    /**
     * Load image.
     *
     * @param payload the {@link Payload} to load the image from
     * @param loadOption the load option to apply
     * @return the image
     * @throws IOException if loading fails
     */
    I load(Payload payload, LoadOption loadOption) throws IOException;

    /**
     * Load image.
     *
     * @param in the stream to load the image from
     * @param loadOption the load option to apply
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(InputStream in, LoadOption loadOption) throws IOException {
        return load(Payload.fromInputStream(in), loadOption);
    }

    /**
     * Load image.
     *
     * @param uri the image URI
     * @param loadOption the load option to apply
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(URI uri, LoadOption loadOption) throws IOException {
        return load(Payload.fromUri(uri), loadOption);
    }

    /**
     * Load image.
     *
     * @param path the image path
     * @param loadOption the load option to apply
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(Path path, LoadOption loadOption) throws IOException {
        return load(path.toUri(), loadOption);
    }

    /**
     * Load image.
     *
     * @param url the image URL
     * @param loadOption the load option to apply
     * @return the image
     * @throws IOException if loading fails
     */
    default I load(URL url, LoadOption loadOption) throws IOException {
        return load(Payload.fromUrl(url), loadOption);
    }

    /**
     * Load image.
     *
     * @param in the stream to load the image from
     * @return the image
     * @throws IOException if loading fails
     */
    default M loadMutable(InputStream in) throws IOException {
        return loadMutable(Payload.fromInputStream(in));
    }

    /**
     * Load image.
     *
     * @param uri the image URI
     * @return the image
     * @throws IOException if loading fails
     */
    default M loadMutable(URI uri) throws IOException {
        return loadMutable(Payload.fromUri(uri));
    }

    /**
     * Load image.
     *
     * @param path the image path
     * @return the image
     * @throws IOException if loading fails
     */
    default M loadMutable(Path path) throws IOException {
        return loadMutable(Payload.fromPath(path));
    }

    /**
     * Load image.
     *
     * @param url the image URL
     * @return the image
     * @throws IOException if loading fails
     */
    default M loadMutable(URL url) throws IOException {
        return loadMutable(Payload.fromUrl(url));
    }

    /**
     * Load image.
     *
     * @param payload the {@link Payload} to load the image from
     * @return the image
     * @throws IOException if loading fails
     */
    M loadMutable(Payload payload) throws IOException;

    /**
     * Creates an image from premultiplied ARGB pixel data.
     *
     * @param w    image width in pixels
     * @param h    image height in pixels
     * @param data pixel data as premultiplied ARGB values
     * @return a new mutable AWT image backed by the provided pixel data
     */
    M createImage(int w, int h, int[] data);

    /**
     * Create an empty {@link MutableImage}.
     *
     * @param w   the image width
     * @param h   the image height
     * @return new {@link MutableImage}
     */
    M createImage(int w, int h);

    /**
     * Create an empty {@link MutableImage}.
     *
     * @param w    the image width
     * @param h    the image height
     * @param fill the {@link Color} value used to initialize every pixel in the buffer
     * @return new {@link MutableImage}
     */
    M createImage(int w, int h, Color fill);

    /**
     * Premultiplies the RGB components of all pixels in-place.
     * Input pixels are interpreted as straight-alpha ARGB values.
     *
     * @param argb the pixel array to modify in-place
     */
    default void premultiplyArgbInPlace(int[] argb) {
        for (int i = 0; i < argb.length; i++) {
            argb[i] = toPremultipliedArgb(argb[i]);
        }
    }

    /**
     * Un-premultiplies the RGB components of all pixels in-place.
     * Input pixels are interpreted as premultiplied-alpha ARGB values.
     *
     * @param argb the pixel array to modify in-place
     */
    default void unpremultiplyArgbInPlace(int[] argb) {
        for (int i = 0; i < argb.length; i++) {
            argb[i] = toStraightArgb(argb[i]);
        }
    }

    /**
     * Premultiplies the RGB components of all pixels and returns a new array.
     * Input pixels are interpreted as straight-alpha ARGB values.
     *
     * @param argb the source pixel array
     * @return a new array containing premultiplied-alpha ARGB values
     */
    default int[] premultiplyArgb(int[] argb) {
        int[] result = argb.clone();
        premultiplyArgbInPlace(result);
        return result;
    }

    /**
     * Un-premultiplies the RGB components of all pixels and returns a new array.
     * Input pixels are interpreted as premultiplied-alpha ARGB values.
     *
     * @param argb the source pixel array
     * @return a new array containing straight-alpha ARGB values
     */
    default int[] unpremultiplyArgb(int[] argb) {
        int[] result = argb.clone();
        unpremultiplyArgbInPlace(result);
        return result;
    }

    /**
     * Convert {@link Image} to {@link ImageBuffer}.
     *
     * @param img the image
     * @return the ARGBImage
     */
    default ImageBuffer toImageBuffer(Image img) {
        return new ImageBuffer(img.getArgb(), img.width(), img.height());
    }

    /**
     * Convert {@link ImageBuffer} to {@link Image}.
     *
     * @param img the ARGBImage
     * @return the image
     */
    default M fromImageBuffer(ImageBuffer img) {
        return createImage(img.width(), img.height(), img.getArgb());
    }

    /**
     * Converts the given {@link Image} to a {@link MutableImage}.
     * If the input image is already an instance of BufferedImage, it is returned as-is.
     * Otherwise, a new BufferedImage is created and populated with the ARGB data from the input image.
     *
     * @param image the image to convert; must not be null
     * @return the converted BufferedImage
     */
    default MutableImage toImage(Image image) {
        if (image instanceof MutableImage mi) {
            return mi;
        }

        return createImage(image.width(), image.height(), image.getArgb().clone());
    }

    /**
     * Suggests the source format for an image with retained data, or an encoding format for its pixels.
     * WebP is preferred when a writer supports the requested compression for the image. The fallback
     * is PNG for lossless compression and JPEG for lossy compression.
     *
     * @param image the image to save
     * @param saveOption the requested compression
     * @return the suggested MIME type and filename extension
     * @see #write(Image, OutputStream, SaveOption)
     */
    default SaveFormat suggestSaveFormat(Image image, SaveOption saveOption) {
        if (image instanceof DataRetainingImage) {
            return new SaveFormat(image.mimeType(), image.defaultExtension());
        }

        try (WebPEncoder encoder = WebPEncoder.find(image, saveOption)) {
            return encoder == null ? saveOption.fallbackFormat() : new SaveFormat(MIME_TYPE_WEBP, "webp");
        }
    }

    /**
     * Saves an image in the format selected by {@link #suggestSaveFormat(Image, SaveOption)}.
     * Sets the requested compression mode explicitly when encoding WebP.
     *
     * @param image the image to save
     * @param out the output stream
     * @param saveOption the requested compression
     * @throws IOException if writing fails
     */
    default void write(Image image, OutputStream out, SaveOption saveOption) throws IOException {
        if (image instanceof DataRetainingImage) {
            write(image, out, image.mimeType());
            return;
        }

        try (WebPEncoder encoder = WebPEncoder.find(image, saveOption)) {
            if (encoder == null) {
                write(image, out, saveOption.fallbackFormat().mimeType());
            } else {
                writeEncoded(toStraightAlpha(toImage(image)), out, encoder.writer(), encoder.param());
            }
        }
    }

    /**
     * Encodes an image as a Base64 data URL in the suggested save format.
     *
     * @param image the image to encode
     * @param saveOption the requested compression
     * @return the data URL
     * @throws IOException if encoding fails
     */
    default String toDataUrl(Image image, SaveOption saveOption) throws IOException {
        StringBuilder sb = new StringBuilder(4096);
        appendAsDataUrl(sb, image, saveOption);
        return sb.toString();
    }

    /**
     * Writes the image as a data URL to the given Appendable in the suggested save format.
     * The Appendable is not closed or flushed.
     *
     * @param app the Appendable to write to
     * @param image the image to encode
     * @param saveOption the requested compression
     * @throws IOException if writing or encoding fails
     */
    default void appendAsDataUrl(Appendable app, Image image, SaveOption saveOption) throws IOException {
        SaveFormat format = suggestSaveFormat(image, saveOption);
        app.append("data:").append(format.mimeType()).append(";base64,");
        try (OutputStream out = IoUtil.base64Encode(IoUtil.appendableOutputStream(app))) {
            write(image, out, saveOption);
        }
    }

    /**
     * Writes the given {@link Image} to the specified {@link OutputStream}
     * in the specified image format. If a {@link DataRetainingImage} has the requested MIME type,
     * its original bytes are written directly.
     * <p>
     * Note that JPEG images do not support alpha and will be written out with a white background. When transparency
     * needs to be retained, either WEBP or PNG should be used.
     *
     * @param image    the image to write; must not be null
     * @param mimeType the MIME type of the image format (e.g., {@link #MIME_TYPE_PNG}, {@link #MIME_TYPE_JPEG}); must not be null
     * @param out      the output stream to write the image data to; must not be null
     * @throws IOException if writing the image fails, including issues with the output stream or unsupported MIME type
     */
    default void write(Image image, OutputStream out, String mimeType) throws IOException {
        if (image instanceof DataRetainingImage retained && mimeType.equalsIgnoreCase(retained.mimeType())) {
            retained.write(out);
            return;
        }

        ImageWriter writer = getImageWriter(mimeType);

        try {
            BufferedImage decoded = toImage(image);
            writeEncoded(prepareForEncoding(decoded, mimeType), out, writer, null);
        } finally {
            writer.dispose(); // Always clear native resources held by ImageIO
        }
    }

    /**
     * Writes a PNG with the specified physical resolution without resampling the image.
     *
     * @param image the image to encode
     * @param out the destination stream
     * @param dpiX horizontal pixels per inch
     * @param dpiY vertical pixels per inch
     * @throws IOException if writing fails
     */
    default void writePng(Image image, OutputStream out, double dpiX, double dpiY) throws IOException {
        var density = new IIOMetadataNode("pHYs");
        density.setAttribute("pixelsPerUnitXAxis", pngPixelsPerMeter(dpiX));
        density.setAttribute("pixelsPerUnitYAxis", pngPixelsPerMeter(dpiY));
        density.setAttribute("unitSpecifier", "meter");

        ImageWriter writer = getImageWriter(MIME_TYPE_PNG);
        try (ImageOutputStream imageOut = ImageIO.createImageOutputStream(out)) {
            BufferedImage decoded = toImage(image);
            var param = writer.getDefaultWriteParam();
            var metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(decoded), param);
            var tree = new IIOMetadataNode("javax_imageio_png_1.0");
            tree.appendChild(density);
            metadata.mergeTree(tree.getNodeName(), tree);
            writer.setOutput(imageOut);
            writer.write(null, new IIOImage(decoded, null, metadata), param);
        } finally {
            writer.dispose();
        }
    }

    private static String pngPixelsPerMeter(double dpi) {
        if (dpi <= 0 || !Double.isFinite(dpi)) {
            throw new IllegalArgumentException("expected finite, positive DPI");
        }
        return Long.toString(Math.clamp(Math.round(dpi / 0.0254), 1, Integer.MAX_VALUE));
    }

    private static BufferedImage prepareForEncoding(BufferedImage image, String mimeType) {
        if (MIME_TYPE_JPEG.equalsIgnoreCase(mimeType)) {
            return onWhiteBackground(image);
        }
        if (MIME_TYPE_WEBP.equalsIgnoreCase(mimeType)) {
            return toStraightAlpha(image);
        }
        return image;
    }

    private static BufferedImage toStraightAlpha(BufferedImage image) {
        if (!image.isAlphaPremultiplied()) {
            return image;
        }
        // WebP writers may read the raster samples directly as straight-alpha RGBA.
        WritableRaster pixels = image.copyData(null);
        return new BufferedImage(image.getColorModel().coerceData(pixels, false), pixels, false, null);
    }

    private static void writeEncoded(RenderedImage image, OutputStream out, ImageWriter writer,
                                     @Nullable ImageWriteParam param) throws IOException {
        try (ImageOutputStream imageOut = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(imageOut);
            if (param == null) {
                writer.write(image);
            } else {
                writer.write(null, new IIOImage(image, null, null), param);
            }
        }
    }

    private static BufferedImage onWhiteBackground(BufferedImage image) {
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, java.awt.Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        return rgb;
    }

    /**
     * Retrieves an {@link ImageWriter} instance for the specified MIME type.
     *
     * @param mimeType the MIME type of the image format (e.g., {@link #MIME_TYPE_PNG}, {@link #MIME_TYPE_JPEG});
     *                 must not be null
     * @return an {@link ImageWriter} instance associated with the specified MIME type
     * @throws IllegalStateException if no {@link ImageWriter} is available for the specified MIME type
     */
    default ImageWriter getImageWriter(String mimeType) {
        return ImageTypeData.getByMimeType(mimeType).writer().get();
    }

    /**
     * Retrieves an {@link ImageReader} for the specified MIME type.
     *
     * @param mimeType the MIME type of the image format, e.g., {@link #MIME_TYPE_PNG} or {@link #MIME_TYPE_JPEG};
     *                 must not be null
     * @return the corresponding {@link ImageReader} for the specified MIME type
     * @throws IllegalStateException if no {@link ImageReader} is found for the given MIME type
     */
    default ImageReader getImageReader(String mimeType) {
        return ImageTypeData.getByMimeType(mimeType).reader().get();
    }

    /**
     * Retrieves an {@link ImageWriter} instance that can write images based on the MIME type
     * derived from the provided {@link Payload}.
     *
     * @param payload the {@link Payload} containing the image data and magic bytes
     * @return an {@link ImageWriter} capable of handling the image format from the payload
     */
    default ImageWriter getImageWriter(Payload payload) {
        return getImageWriter(MAGIC.getMimeType(payload));
    }

    /**
     * Retrieves an {@link ImageReader} appropriate for the given {@link Payload}.
     * The method determines the MIME type of the payload using its initial byte data
     * and returns the corresponding {@link ImageReader}.
     *
     * @param payload the {@link Payload} containing the image data; must not be null
     * @return an {@link ImageReader} for the MIME type associated with the provided payload
     */
    default ImageReader getImageReader(Payload payload) {
        return getImageReader(MAGIC.getMimeType(payload));
    }

    private static int toPremultipliedArgb(int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) {
            return 0;
        }
        if (a == 0xFF) {
            return argb;
        }

        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;

        r = (r * a + 127) / 255;
        g = (g * a + 127) / 255;
        b = (b * a + 127) / 255;

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int toStraightArgb(int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) {
            return 0;
        }
        if (a == 0xFF) {
            return argb;
        }

        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;

        r = Math.min((r * 255 + a / 2) / a, 0xFF);
        g = Math.min((g * 255 + a / 2) / a, 0xFF);
        b = Math.min((b * 255 + a / 2) / a, 0xFF);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Returns a graphics context that can be used to draw on the specified mutable image.
     *
     * @param image the mutable image for which to obtain a graphics context
     * @return the graphics context associated with the specified image
     */

    default Graphics getGraphics(MutableImage image) {
        return new AwtGraphics(image.createGraphics(), new Rectangle(image.getWidth(), image.getHeight()));
    }
}

record ImageTypeData(Supplier<ImageWriter> writer, Supplier<ImageReader> reader) {

    private static final Map<String, ImageTypeData> TYPES = new ConcurrentHashMap<>();

    static ImageTypeData getByMimeType(String mimeType) {
        return TYPES.computeIfAbsent(mimeType, mime -> {
            Supplier<ImageReader> readerSupplier = () -> {
                try {
                    return ImageIO.getImageReadersByMIMEType(mimeType).next();
                } catch (NoSuchElementException e) {
                    throw new IllegalStateException("No ImageReader found for type: " + mimeType, e);
                }
            };

            Supplier<ImageWriter> writerSupplier = () -> {
                try {
                    return ImageIO.getImageWritersByMIMEType(mimeType).next();
                } catch (NoSuchElementException e) {
                    throw new IllegalStateException("No ImageWriter found for type: " + mimeType, e);
                }
            };

            return new ImageTypeData(writerSupplier, readerSupplier);
        });
    }
}
