package com.dua3.utility.data;

import com.dua3.utility.data.ImageUtil.LoadOption;
import com.dua3.utility.io.Payload;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * The stream to decode, the detected format, and any original bytes to keep with the decoded image.
 *
 * @param stream the stream to decode
 * @param mimeType the detected MIME type
 * @param retainedData the original bytes, or {@code null} when the image should only keep decoded pixels
 */
public record ImageSource(InputStream stream, String mimeType, byte @Nullable [] retainedData) {

    /**
     * Prepares a payload for decoding according to the requested retention policy.
     * The caller is responsible for closing the payload.
     *
     * @param payload the image payload
     * @param loadOption the retention policy
     * @return the prepared image source
     * @throws IOException if reading the image data fails
     */
    public static ImageSource fromPayload(Payload payload, LoadOption loadOption) throws IOException {
        String mime = ImageUtil.MAGIC.getMimeType(payload);
        boolean webp = mime.equals(ImageUtil.MIME_TYPE_WEBP);
        // The last byte of the matched WebP signature distinguishes VP8, VP8L, and VP8X.
        byte webpVariant = (byte) payload.magicNext8Bytes();
        boolean buffer = switch (loadOption) {
            case RETAIN_DATA -> true;
            case DONT_RETAIN_DATA -> false;
            case AUTOMATIC -> mime.equals(ImageUtil.MIME_TYPE_JPEG) || (webp && webpVariant != 'L');
        };

        InputStream in = payload.stream();
        if (!buffer) {
            return new ImageSource(in, mime, null);
        }

        byte[] bytes = in.readAllBytes();
        boolean retain = loadOption != LoadOption.AUTOMATIC || !webp || webpVariant != 'X' || hasLossyWebPData(bytes);
        return new ImageSource(new ByteArrayInputStream(bytes), mime, retain ? bytes : null);
    }

    /**
     * Returns the default file extension for the detected format.
     *
     * @return the file extension without a leading dot
     */
    public String defaultExtension() {
        return switch (mimeType) {
            case ImageUtil.MIME_TYPE_BMP -> "bmp";
            case ImageUtil.MIME_TYPE_GIF -> "gif";
            case ImageUtil.MIME_TYPE_JPEG -> "jpg";
            case ImageUtil.MIME_TYPE_PNG -> "png";
            case ImageUtil.MIME_TYPE_TIFF -> "tiff";
            case ImageUtil.MIME_TYPE_WEBP -> "webp";
            case ImageUtil.MIME_TYPE_X_ICON -> "ico";
            default -> "bin";
        };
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
}
