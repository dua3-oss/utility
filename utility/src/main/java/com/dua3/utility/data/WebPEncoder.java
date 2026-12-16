package com.dua3.utility.data;

import com.dua3.utility.data.ImageUtil.SaveOption;
import org.jspecify.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.spi.ImageWriterSpi;
import java.awt.image.BufferedImage;
import java.util.Iterator;

/** A WebP writer configured for the requested compression. */
record WebPEncoder(ImageWriter writer, ImageWriteParam param) implements AutoCloseable {
    private static final int MAX_DIMENSION = 16_383;
    private static final ImageTypeSpecifier PIXEL_TYPE =
            ImageTypeSpecifier.createFromBufferedImageType(BufferedImage.TYPE_INT_ARGB);

    static @Nullable WebPEncoder find(Image image, SaveOption saveOption) {
        if (image.width() > MAX_DIMENSION || image.height() > MAX_DIMENSION) {
            return null;
        }

        Iterator<ImageWriter> writers = ImageIO.getImageWritersByMIMEType(ImageUtil.MIME_TYPE_WEBP);
        while (writers.hasNext()) {
            ImageWriter writer = null;
            try {
                writer = writers.next();
                if (writer == null) {
                    continue;
                }
                ImageWriterSpi provider = writer.getOriginatingProvider();
                if (provider != null && !provider.canEncodeImage(PIXEL_TYPE)) {
                    continue;
                }
                ImageWriteParam param = compressionParam(writer, saveOption);
                if (param != null) {
                    WebPEncoder encoder = new WebPEncoder(writer, param);
                    writer = null; // The encoder now owns the writer.
                    return encoder;
                }
            } catch (LinkageError ignored) {
                // An optional provider may be missing a dependency or native library.
            } finally {
                if (writer != null) {
                    writer.dispose();
                }
            }
        }
        return null;
    }

    private static @Nullable ImageWriteParam compressionParam(ImageWriter writer, SaveOption saveOption) {
        ImageWriteParam param = writer.getDefaultWriteParam();
        if (!param.canWriteCompressed()) {
            return null;
        }
        String[] types = param.getCompressionTypes();
        if (types != null) {
            String chunkType = saveOption == SaveOption.LOSSLESS ? "VP8L" : "VP8";
            for (String type : types) {
                if (type.equalsIgnoreCase(saveOption.name()) || type.strip().equalsIgnoreCase(chunkType)) {
                    if (param.getCompressionMode() != ImageWriteParam.MODE_EXPLICIT) {
                        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    }
                    param.setCompressionType(type);
                    return param;
                }
            }
        }
        return null;
    }

    @Override
    public void close() {
        writer.dispose();
    }
}
