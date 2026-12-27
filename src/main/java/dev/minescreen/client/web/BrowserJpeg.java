package dev.minescreen.client.web;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Bounded JPEG decode for both Chromium screencasts and peer frames. */
final class BrowserJpeg {
    private static final int MAX_DIMENSION = 8_192;
    private static final long MAX_PIXELS = 2_073_600L;

    private BrowserJpeg() {
    }

    static BufferedImage read(byte[] jpeg) throws IOException {
        var dimensions = JpegHeaderPolicy.inspect(jpeg, MAX_DIMENSION, MAX_PIXELS);
        if (dimensions == null) throw new IOException("Unsafe peer WEB JPEG header");
        // ImageIO.read(InputStream) may create a temporary disk cache for every frame.
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("JPEG").next();
            try {
                reader.setInput(input, true, true);
                if (reader.getWidth(0) != dimensions.width() || reader.getHeight(0) != dimensions.height()) {
                    throw new IOException("Invalid WEB JPEG dimensions");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    static void writeRgba(BufferedImage source, ByteBuffer rgba) {
        int width = source.getWidth();
        int height = source.getHeight();
        // The JDK JPEG reader normally produces tightly packed BGR. Avoid a ColorModel lookup
        // and a temporary array per pixel. Grayscale and other layouts use the generic path.
        if (source.getType() == BufferedImage.TYPE_3BYTE_BGR
                && source.getRaster().getDataBuffer() instanceof DataBufferByte buffer
                && buffer.getOffset() == 0 && buffer.getData().length == width * height * 3) {
            byte[] data = buffer.getData();
            for (int i = 0; i < data.length; i += 3) {
                rgba.put(data[i + 2]).put(data[i + 1]).put(data[i]).put((byte) 0xFF);
            }
            return;
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int rgb = source.getRGB(x, y);
                rgba.put((byte) (rgb >>> 16)).put((byte) (rgb >>> 8)).put((byte) rgb).put((byte) 0xFF);
            }
        }
    }
}
