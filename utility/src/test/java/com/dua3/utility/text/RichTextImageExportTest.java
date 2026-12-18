package com.dua3.utility.text;

import com.dua3.utility.data.ImageUtil;
import com.dua3.utility.ui.InlineNode;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.imageio.metadata.IIOMetadataNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RichTextImageExportTest {
    private static final int WIDTH = 800;
    private static final int HEIGHT = 800;
    private static final int[] PIXELS = new int[WIDTH * HEIGHT];

    static {
        PIXELS[0] = 0xffff0000;
        PIXELS[WIDTH - 1] = 0xff00ff00;
        PIXELS[PIXELS.length - 1] = 0xff0000ff;
    }

    @Test
    void htmlPreservesPixelsAndPhysicalDimensions() throws IOException {
        String html = HtmlConverter.create(HtmlConverter.useCss(false)).convert(selectionWithImage());
        var image = Pattern.compile("<img src='data:image/png;base64,([^']+)'([^>]+)>").matcher(html);
        assertTrue(image.find(), "missing embedded PNG");
        assertTrue(image.group(2).contains("width='53' height='40'"));
        assertTrue(image.group(2).contains("width: 40.0pt; height: 30.0pt;"));
        assertImage(Base64.getDecoder().decode(image.group(1)));
    }

    @Test
    void rtfPreservesPixelsAndPhysicalDimensions() throws IOException {
        String rtf = RtfConverter.get().orElseThrow().convert(selectionWithImage());
        var picture = Pattern.compile("\\{\\\\pict\\\\pngblip([^}]+)}").matcher(rtf);
        assertTrue(picture.find(), "missing embedded PNG");
        var payload = Pattern.compile("\\s([0-9A-Fa-f\\s]+)$").matcher(picture.group(1));
        assertTrue(payload.find(), "missing PNG bytes");
        assertTrue(picture.group(1).contains("\\picw800 \\pich800 \\picwgoal800 \\pichgoal600 "));
        assertImage(HexFormat.of().parseHex(payload.group(1).replaceAll("\\s", "")));
    }

    private static RichText selectionWithImage() {
        var image = ImageUtil.getInstance().createImage(WIDTH, HEIGHT, PIXELS);
        var node = new InlineNode<>(image, ImageUtil.MIME_TYPE_PNG, new byte[0], new InlineNode.ImageSize(40 / 0.75, 40));
        var style = Style.create("image", Map.entry(RichTextBuilderExtBase.STYLE_ATTRIBUTE_INLINE_NODE, node));
        return new RichTextBuilder().append("Before ")
                .push(style).append(RichTextBuilderExtBase.INLINE_NODE_MARKER).pop(style)
                .append(" after").toRichText();
    }

    private static void assertImage(byte[] png) throws IOException {
        var reader = ImageIO.getImageReadersByMIMEType(ImageUtil.MIME_TYPE_PNG).next();
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(png))) {
            reader.setInput(input);
            var image = reader.read(0);
            assertEquals(WIDTH, image.getWidth());
            assertEquals(HEIGHT, image.getHeight());
            assertArrayEquals(PIXELS, image.getRGB(0, 0, WIDTH, HEIGHT, null, 0, WIDTH));

            var metadata = (IIOMetadataNode) reader.getImageMetadata(0).getAsTree("javax_imageio_png_1.0");
            var density = metadata.getElementsByTagName("pHYs");
            assertEquals(1, density.getLength(), "missing physical image density");
            var physical = (IIOMetadataNode) density.item(0);
            assertEquals("meter", physical.getAttribute("unitSpecifier"));
            assertEquals(40, WIDTH * 72 / (0.0254 * Double.parseDouble(physical.getAttribute("pixelsPerUnitXAxis"))), 0.01);
            assertEquals(30, HEIGHT * 72 / (0.0254 * Double.parseDouble(physical.getAttribute("pixelsPerUnitYAxis"))), 0.01);
        } finally {
            reader.dispose();
        }
    }
}