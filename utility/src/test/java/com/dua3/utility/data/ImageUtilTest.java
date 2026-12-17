package com.dua3.utility.data;

import com.dua3.utility.io.Payload;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

class ImageUtilTest {

    private Path tmpPng;

    @BeforeEach
    void setUp() throws IOException {
        // create a tiny 2x2 PNG with opaque colors to avoid premultiplied alpha surprises
        BufferedImage bi = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        // ARGB values (opaque)
        int R = 0xFFFF0000; // red
        int G = 0xFF00FF00; // green
        int B = 0xFF0000FF; // blue
        int W = 0xFFFFFFFF; // white
        bi.setRGB(0, 0, R);
        bi.setRGB(1, 0, G);
        bi.setRGB(0, 1, B);
        bi.setRGB(1, 1, W);

        tmpPng = Files.createTempFile("imageutil-test-", ".png");
        // write as PNG
        assertTrue(ImageIO.write(bi, "png", tmpPng.toFile()), "PNG writer not available");
    }

    @AfterEach
    void tearDown() throws IOException {
        if (tmpPng != null) {
            Files.deleteIfExists(tmpPng);
        }
    }

    @Test
    void testToImageBuffer_and_FromImageBuffer_roundTrip() {
        ImageUtil<?, ?> util = ImageUtil.getInstance();

        int w = 3, h = 2;
        // premultiplied ARGB values (library-internal format)
        int[] argb = {
                0x11020304, 0x55223344, 0x99112233,
                0xFFFFFFFF, 0x00000000, 0x7F010102
        };

        Image img = util.createImage(w, h, argb.clone());
        // default method toImageBuffer()
        ImageBuffer buf = util.toImageBuffer(img);
        assertEquals(w, buf.width());
        assertEquals(h, buf.height());
        assertArrayEquals(argb, buf.getArgb());

        // default method fromImageBuffer()
        Image img2 = util.fromImageBuffer(buf);
        assertEquals(w, img2.width());
        assertEquals(h, img2.height());
        assertArrayEquals(argb, img2.getArgb());
    }

    @Test
    void testPremultiplyArgb_variants() {
        ImageUtil<?, ?> util = ImageUtil.getInstance();

        int[] straight = {
                0x11223344, 0x80FFFFFF, 0x00ABCDEF, 0xFFFF0000
        };
        int[] expectedPremultiplied = {
                0x11020305, 0x80808080, 0x00000000, 0xFFFF0000
        };

        int[] inPlace = straight.clone();
        util.premultiplyArgbInPlace(inPlace);
        assertArrayEquals(expectedPremultiplied, inPlace);

        int[] allocated = util.premultiplyArgb(straight);
        assertArrayEquals(expectedPremultiplied, allocated);
        assertArrayEquals(new int[]{0x11223344, 0x80FFFFFF, 0x00ABCDEF, 0xFFFF0000}, straight);
        assertNotSame(straight, allocated);
    }

    @Test
    void testUnpremultiplyArgb_variants() {
        ImageUtil<?, ?> util = ImageUtil.getInstance();

        int[] premultiplied = {
                0x11020305, 0x80808080, 0x00000000, 0xFFFF0000
        };
        int[] expectedStraight = {
                0x111E2D4B, 0x80FFFFFF, 0x00000000, 0xFFFF0000
        };

        int[] inPlace = premultiplied.clone();
        util.unpremultiplyArgbInPlace(inPlace);
        assertArrayEquals(expectedStraight, inPlace);

        int[] allocated = util.unpremultiplyArgb(premultiplied);
        assertArrayEquals(expectedStraight, allocated);
        assertArrayEquals(new int[]{0x11020305, 0x80808080, 0x00000000, 0xFFFF0000}, premultiplied);
        assertNotSame(premultiplied, allocated);
    }

    @Test
    void testLoad_from_Path() throws IOException {
        ImageUtil<?, ?> util = ImageUtil.getInstance();
        Image img = util.load(tmpPng);
        assertLoadedTinyImage(img);
    }

    @Test
    void testLoad_from_URI() throws IOException {
        ImageUtil<?, ?> util = ImageUtil.getInstance();
        URI uri = tmpPng.toUri();
        Image img = util.load(uri);
        assertLoadedTinyImage(img);
    }

    @Test
    void testLoad_from_URL() throws IOException {
        ImageUtil<?, ?> util = ImageUtil.getInstance();
        URL url = tmpPng.toUri().toURL();
        Image img = util.load(url);
        assertLoadedTinyImage(img);
    }

    @Test
    void testWebPMimeType() throws IOException {
        HexFormat hex = HexFormat.of();
        for (String chunk : new String[]{"56503820", "5650384c", "56503858"}) {
            byte[] bytes = hex.parseHex("524946461000000057454250" + chunk);
            try (Payload payload = Payload.fromInputStream(new ByteArrayInputStream(bytes))) {
                assertEquals(ImageUtil.MIME_TYPE_WEBP, ImageUtil.MAGIC.getMimeType(payload));
                assertArrayEquals(bytes, payload.stream().readAllBytes());
            }
        }
    }

    @Test
    void testOtherRiffHeadersAreNotWebP() throws IOException {
        HexFormat hex = HexFormat.of();
        for (String header : new String[]{
                "524946461000000057415645666d7420", // RIFF WAVE
                "524946461000000057454250565038",   // incomplete WebP chunk identifier
                "52494646100000005745425056503859"  // unrecognized WebP chunk identifier
        }) {
            try (Payload payload = Payload.fromInputStream(new ByteArrayInputStream(hex.parseHex(header)))) {
                assertEquals(Magic.UNKNOWN_MIME_TYPE, ImageUtil.MAGIC.getMimeType(payload));
            }
        }
    }

    @Test
    void testSaveFallbacksForImageTooWideForWebP() throws IOException {
        ImageUtil<?, ?> util = ImageUtil.getInstance();
        Image image = util.createImage(16_384, 1);

        assertSaveFallback(util, image, ImageUtil.SaveOption.LOSSLESS, ImageUtil.MIME_TYPE_PNG, "png", 0x00000000);
        assertSaveFallback(util, image, ImageUtil.SaveOption.LOSSY, ImageUtil.MIME_TYPE_JPEG, "jpg", 0xFFFFFFFF);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void testAppendAsDataUrlFinishesBase64AndLeavesWriterOpen(int remainder) throws IOException {
        ImageUtil<?, ?> util = ImageUtil.getInstance();
        byte[] png = Files.readAllBytes(tmpPng);
        // Add trailing bytes after the PNG end marker to exercise each Base64 tail length.
        byte[] data = Arrays.copyOf(png, png.length + Math.floorMod(remainder - png.length, 3));
        Image image = util.load(new ByteArrayInputStream(data), ImageUtil.LoadOption.RETAIN_DATA);
        String expected = "data:image/png;base64," + Base64.getEncoder().encodeToString(data);

        assertEquals(expected, util.toDataUrl(image, ImageUtil.SaveOption.LOSSLESS));

        StringWriter html = new StringWriter();
        try (BufferedWriter writer = new BufferedWriter(html)) {
            writer.append("<img src='");
            util.appendAsDataUrl(writer, image, ImageUtil.SaveOption.LOSSLESS);
            writer.append("'>");
        }
        assertEquals("<img src='" + expected + "'>", html.toString());
    }

    private static void assertSaveFallback(ImageUtil<?, ?> util, Image image, ImageUtil.SaveOption option,
                                           String mimeType, String extension, int expectedArgb) throws IOException {
        assertEquals(new ImageUtil.SaveFormat(mimeType, extension), util.suggestSaveFormat(image, option));

        var out = new ByteArrayOutputStream();
        util.write(image, out, option);
        byte[] encoded = out.toByteArray();
        try (Payload payload = Payload.fromInputStream(new ByteArrayInputStream(encoded))) {
            assertEquals(mimeType, ImageUtil.MAGIC.getMimeType(payload));
        }
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
        assertNotNull(decoded);
        assertEquals(image.width(), decoded.getWidth());
        assertEquals(expectedArgb, decoded.getRGB(0, 0));
    }

    private static void assertLoadedTinyImage(Image img) {
        assertNotNull(img);
        assertEquals(2, img.width());
        assertEquals(2, img.height());
        int[] data = img.getArgb();
        assertEquals(4, data.length);
        // expect the same opaque colors (order row-major)
        assertEquals(0xFFFF0000, data[0]); // (0,0) R
        assertEquals(0xFF00FF00, data[1]); // (1,0) G
        assertEquals(0xFF0000FF, data[2]); // (0,1) B
        assertEquals(0xFFFFFFFF, data[3]); // (1,1) W
    }
}
