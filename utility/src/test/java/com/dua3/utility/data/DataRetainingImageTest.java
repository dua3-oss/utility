package com.dua3.utility.data;

import com.dua3.utility.io.Payload;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class DataRetainingImageTest {

    static class DummyDataRetainingImage implements DataRetainingImage {
        private final byte[] data;
        private final String mimeType;

        DummyDataRetainingImage(byte[] data, String mimeType) {
            this.data = data;
            this.mimeType = mimeType;
        }

        @Override
        public String mimeType() {
            return mimeType;
        }

        @Override
        public Object source() {
            return data;
        }

        @Override
        public int width() {
            return 1;
        }

        @Override
        public int height() {
            return 1;
        }

        @Override
        public int[] getArgb() {
            return new int[]{0xFF000000};
        }
    }

    @Test
    void testDataRetainingImage() throws IOException {
        byte[] expected = {1, 2, 3, 4, 5};
        DummyDataRetainingImage img = new DummyDataRetainingImage(expected, ImageUtil.MIME_TYPE_PNG);

        assertEquals("png", img.defaultExtension());
        assertEquals("image/png", img.mimeType());

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        img.write(baos);
        assertArrayEquals(expected, baos.toByteArray());
    }

    @Test
    void testImageUtilWritesOriginalBytesForMatchingMimeType() throws IOException {
        byte[] original = {1, 2, 3, 4, 5};
        var image = new DummyDataRetainingImage(original, ImageUtil.MIME_TYPE_WEBP);
        var out = new ByteArrayOutputStream();

        ImageUtil.getInstance().write(image, out, "IMAGE/WEBP");

        assertArrayEquals(original, out.toByteArray());
    }

    @Test
    void testSaveOptionsPreserveRetainedFormat() throws IOException {
        byte[] original = {1, 2, 3, 4, 5};
        var image = new DummyDataRetainingImage(original, ImageUtil.MIME_TYPE_JPEG) {
            @Override
            public String defaultExtension() {
                return "jfif";
            }
        };
        ImageUtil<?, ?> util = ImageUtil.getInstance();
        var expected = new ImageUtil.SaveFormat(ImageUtil.MIME_TYPE_JPEG, "jfif");

        for (var option : ImageUtil.SaveOption.values()) {
            assertEquals(expected, util.suggestSaveFormat(image, option));
            var out = new ByteArrayOutputStream();
            util.write(image, out, option);
            assertArrayEquals(original, out.toByteArray());
        }
    }

    @Test
    void testImageUtilEncodesPixelsForDifferentMimeType() throws IOException {
        var image = new DummyDataRetainingImage(new byte[]{1, 2, 3, 4, 5}, ImageUtil.MIME_TYPE_WEBP);
        var out = new ByteArrayOutputStream();

        ImageUtil.getInstance().write(image, out, ImageUtil.MIME_TYPE_PNG);

        byte[] encoded = out.toByteArray();
        try (var payload = Payload.fromInputStream(new ByteArrayInputStream(encoded))) {
            assertEquals(ImageUtil.MIME_TYPE_PNG, ImageUtil.MAGIC.getMimeType(payload));
        }
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
        assertNotNull(decoded);
        assertEquals(image.width(), decoded.getWidth());
        assertEquals(image.height(), decoded.getHeight());
        assertEquals(image.getArgb()[0], decoded.getRGB(0, 0));
    }
}
