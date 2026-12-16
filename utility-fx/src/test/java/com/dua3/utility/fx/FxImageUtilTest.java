package com.dua3.utility.fx;

import com.dua3.utility.data.Image;
import com.dua3.utility.data.ImageUtil;
import com.dua3.utility.io.Payload;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class FxImageUtilTest extends FxTestBase {

    @Test
    void testFxImageUtilAndProvider() {
        FxImageUtil instance = FxImageUtil.getInstance();
        assertNotNull(instance);

        FxImageUtilProvider provider = new FxImageUtilProvider();
        assertEquals(instance, provider.get());
    }

    @Test
    void testCreateAndConvertImage() throws Throwable {
        runOnFxThreadAndWait(() -> {
            FxImageUtil util = FxImageUtil.getInstance();

            FxMutableImage emptyImg = util.createImage(10, 20);
            assertEquals(10, emptyImg.width());
            assertEquals(20, emptyImg.height());

            int[] pixels = new int[4];
            pixels[0] = 0xFF112233;
            pixels[1] = 0xFF445566;
            pixels[2] = 0xFF778899;
            pixels[3] = 0xFFAABBCC;
            FxMutableImage pixelImg = util.createImage(2, 2, pixels);
            assertEquals(2, pixelImg.width());
            assertEquals(2, pixelImg.height());
            assertArrayEquals(pixels, pixelImg.getArgb());

            // toImage with FxMutableImage returns same instance
            assertSame(pixelImg, util.toImage(pixelImg));

            // toImage with custom Image
            Image customImage = new Image() {
                @Override
                public int width() {
                    return 2;
                }

                @Override
                public int height() {
                    return 2;
                }

                @Override
                public int[] getArgb() {
                    return pixels;
                }
            };

            FxMutableImage converted = util.toImage(customImage);
            assertEquals(2, converted.width());
            assertEquals(2, converted.height());
            assertArrayEquals(pixels, converted.getArgb());
        });
    }

    @Test
    void testFxDataRetainingImage() throws Throwable {
        runOnFxThreadAndWait(() -> {
            WritableImage fxImg = new WritableImage(2, 2);
            byte[] sourceData = {1, 2, 3, 4};

            FxDataRetainingImage img = new FxDataRetainingImage(fxImg, "image/jpeg", "jpg", sourceData);
            assertEquals(2, img.width());
            assertEquals(2, img.height());
            assertEquals("image/jpeg", img.mimeType());
            assertEquals("jpg", img.defaultExtension());
            assertArrayEquals(sourceData, (byte[]) img.source());
            assertNotNull(img.getArgb());

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            assertDoesNotThrow(() -> {
                img.write(baos);
                assertArrayEquals(sourceData, baos.toByteArray());
            });

            // Compact constructor validation
            //noinspection ResultOfObjectAllocationIgnored
            assertThrows(IllegalArgumentException.class, () -> new FxDataRetainingImage(fxImg, "image/jpeg", "jpg", "not-a-byte-array"));
        });
    }

    @Test
    void testLoadDataRetainingImage() throws Throwable {
        runOnFxThreadAndWait(() -> {
            assertDoesNotThrow(() -> {
                try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                    FxMutableImage src = FxImageUtil.getInstance().createImage(2, 2, new int[]{0xFF112233, 0xFF445566, 0xFF778899, 0xFFAABBCC});
                    src.write(baos);
                    byte[] pngBytes = baos.toByteArray();

                    FxImageUtil util = FxImageUtil.getInstance();
                    FxImage loaded = util.load(Payload.fromInputStream(new ByteArrayInputStream(pngBytes)), ImageUtil.LoadOption.DONT_RETAIN_DATA);
                    assertNotNull(loaded);
                    assertEquals(2, loaded.width());
                    assertEquals(2, loaded.height());

                    FxImage loadedRetain = util.load(Payload.fromInputStream(new ByteArrayInputStream(pngBytes)), ImageUtil.LoadOption.RETAIN_DATA);
                    FxDataRetainingImage retained = assertInstanceOf(FxDataRetainingImage.class, loadedRetain);
                    assertEquals(2, retained.width());
                    assertEquals(2, retained.height());
                    assertEquals(ImageUtil.MIME_TYPE_PNG, retained.mimeType());
                    assertEquals("png", retained.defaultExtension());
                    baos.reset();
                    util.write(retained, baos, ImageUtil.MIME_TYPE_PNG);
                    assertArrayEquals(pngBytes, baos.toByteArray());
                }
            });
        });
    }

    @Test
    void testAutomaticWebPRetention() throws Throwable {
        runOnFxThreadAndWait(() -> assertDoesNotThrow(() -> {
            // 2x2 WebP images, including an extended image with an odd-sized ALPH chunk.
            assertWebPRetention("""
                    524946463a00000057454250565038202e0000009001009d012a0200020001402625a40002e759b60000
                    fef67fff9c0e212dfcabfffb463f3cb5ef757a261e000000
                    """, true);
            assertWebPRetention("""
                    524946462c000000574542505650384c1f0000002f014000001f201048de1f3a8df9171014fc1fddfc47640fe0060c11fd0f0100
                    """, false);
            assertWebPRetention("""
                    524946466400000057454250565038580a00000010000000010000010000414c50480500000000ff4080ff00
                    56503820380000009001009d012a0200020001402625a00002e759b7b800fef67fff9c0e212dfcabfffb463f3cb5
                    ef757a261ed3ffff253ffbcaff5ddb300000
                    """, true);
            assertWebPRetention("""
                    524946464c00000057454250565038580a000000040000000100000100005650384c1f0000002f014000001f201048de1f3a8d
                    f9171014fc1fddfc47640fe0060c11fd0f0100584d502005000000746573742100
                    """, false);
            // An animation with a lossless first frame and a lossy second frame.
            assertWebPRetention("""
                    52494646a200000057454250565038580a00000002000000010000010000414e494d06000000000000000000414e4d4628000000
                    000000000000010000010000640000025650384c0f0000002f014000000710fd8ffe0722a2ff0100414e4d464600000000000000
                    000001000001000064000002565038202e0000009001009d012a0200020001402625a00274ba00039800fefb55e3ffa5c1ffd2e0
                    ffe9707fe9707f1bb2ce1ba40000
                    """, true);
        }));
    }

    private static void assertWebPRetention(String hex, boolean retain) throws IOException {
        byte[] bytes = HexFormat.of().parseHex(hex.replace("\n", ""));
        FxImage image = FxImageUtil.getInstance().load(new ByteArrayInputStream(bytes), ImageUtil.LoadOption.AUTOMATIC);

        // Retention can be checked even when JavaFX has no WebP decoder installed.
        if (retain) {
            FxDataRetainingImage retained = assertInstanceOf(FxDataRetainingImage.class, image);
            assertEquals(ImageUtil.MIME_TYPE_WEBP, retained.mimeType());
            assertEquals("webp", retained.defaultExtension());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            FxImageUtil.getInstance().write(retained, out, ImageUtil.MIME_TYPE_WEBP);
            assertArrayEquals(bytes, out.toByteArray());
        } else {
            assertInstanceOf(FxWrappedImage.class, image);
        }
    }

    @Test
    void testI18NInstance() {
        assertNotNull(I18NInstance.get());
    }
}
