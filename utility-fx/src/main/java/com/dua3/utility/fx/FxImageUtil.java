package com.dua3.utility.fx;

import com.dua3.utility.data.Color;
import com.dua3.utility.data.ImageBuffer;
import com.dua3.utility.data.ImageUtil;
import com.dua3.utility.io.Payload;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Utility class for manipulating JavaFX images.
 */
public final class FxImageUtil implements ImageUtil<FxImage, FxMutableImage> {

    private static final class SingletonHolder {
        private static final FxImageUtil INSTANCE = new FxImageUtil();
    }

    private FxImageUtil() { /* utility class */ }

    /**
     * Returns the instance of FxImageUtil. Only use this if your program uses different implementations of
     * {@link ImageUtil} and you specifically need the implementation that is based on the JavaFX
     * {@link Image} class. In general, {@link #getInstance()} should be used.
     *
     * @return the instance of FxImageUtil
     */
    public static FxImageUtil getInstance() {
        return SingletonHolder.INSTANCE;
    }

    @Override
    public FxImage load(Payload payload, LoadOption loadOption) throws IOException {
        try (payload) {
            String mime = MAGIC.getMimeType(payload);
            boolean webp = mime.equals(MIME_TYPE_WEBP);
            // The last byte of the matched WebP signature distinguishes VP8, VP8L, and VP8X.
            byte webpVariant = (byte) payload.magicNext8Bytes();
            boolean retainData = switch (loadOption) {
                case RETAIN_DATA -> true;
                case DONT_RETAIN_DATA -> false;
                case AUTOMATIC -> mime.equals(MIME_TYPE_JPEG) || (webp && webpVariant != 'L');
            };

            InputStream in = payload.stream();
            if (!retainData) {
                return new FxWrappedImage(new Image(in));
            }

            byte[] bytes = in.readAllBytes();
            try (ByteArrayInputStream imageIn = new ByteArrayInputStream(bytes)) {
                Image image = new Image(imageIn);
                if (loadOption == LoadOption.AUTOMATIC && webp && webpVariant == 'X' && !hasLossyWebPData(bytes)) {
                    return new FxWrappedImage(image);
                }
                String extension = switch (mime) {
                    case MIME_TYPE_BMP -> "bmp";
                    case MIME_TYPE_GIF -> "gif";
                    case MIME_TYPE_JPEG -> "jpg";
                    case MIME_TYPE_PNG -> "png";
                    case MIME_TYPE_TIFF -> "tiff";
                    case MIME_TYPE_WEBP -> "webp";
                    case MIME_TYPE_X_ICON -> "ico";
                    default -> "bin";
                };
                return new FxDataRetainingImage(image, mime, extension, bytes);
            }
        }
    }

    private static boolean hasLossyWebPData(byte[] bytes) {
        ByteBuffer data = ByteBuffer.wrap(bytes);
        long riffEnd = 8 + Integer.toUnsignedLong(Integer.reverseBytes(data.getInt(4)));
        return riffEnd <= bytes.length && hasLossyWebPChunk(data, 12, (int) riffEnd, true);
    }

    private static boolean hasLossyWebPChunk(ByteBuffer data, int start, int end, boolean scanFrames) {
        for (int offset = start; offset <= end - 8; ) {
            int type = data.getInt(offset);
            long size = Integer.toUnsignedLong(Integer.reverseBytes(data.getInt(offset + 4)));
            int contentStart = offset + 8;
            long nextChunk = contentStart + size + (size & 1); // RIFF chunks are padded to an even size.
            if (nextChunk > end) {
                return false;
            }
            if (type == 0x56503820) { // VP8 (lossy)
                return true;
            }
            // ANMF frame data follows a 16-byte frame header.
            if (scanFrames && type == 0x414E4D46 && size >= 16
                    && hasLossyWebPChunk(data, contentStart + 16, (int) (contentStart + size), false)) {
                return true;
            }
            offset = (int) nextChunk;
        }
        return false;
    }

    @Override
    public FxMutableImage loadMutable(Payload payload) throws IOException {
        return FxMutableImage.loadImage(payload);
    }

    @Override
    public FxMutableImage createImage(int w, int h, int[] data) {
        return new FxMutableImage(w, h, data);
    }

    @Override
    public FxMutableImage createImage(int w, int h) {
        return new FxMutableImage(w, h);
    }

    @Override
    public FxMutableImage createImage(int w, int h, Color fill) {
        return new FxMutableImage(w, h, fill);
    }

    /**
     * Converts a given {@link com.dua3.utility.data.Image} to an {@link FxImage}.
     * If the provided image is already an instance of {@link FxImage}, it is returned as-is.
     * Otherwise, it is converted using an intermediate {@link ImageBuffer}.
     *
     * @param image the input image to convert. Must not be null.
     * @return an {@link FxImage} instance representing the converted image.
     */
    @Override
    public FxMutableImage toImage(com.dua3.utility.data.Image image) {
        if (image instanceof FxMutableImage fxmi) {
            return fxmi;
        }

        return fromImageBuffer(new ImageBuffer(image.getArgb(), image.width(), image.height()));
    }
}
