package dev.minescreen.client.web;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BrowserJpegTest {
    @Test
    void rgbaMatchesImageIoForColourAndGrayscale() throws IOException {
        for (int type : new int[] {BufferedImage.TYPE_3BYTE_BGR, BufferedImage.TYPE_BYTE_GRAY}) {
            BufferedImage source = new BufferedImage(31, 19, type);
            for (int y = 0; y < source.getHeight(); y++) {
                for (int x = 0; x < source.getWidth(); x++) {
                    source.setRGB(x, y, 0xFF000033 | (x * 8 << 16) | (y * 12 << 8));
                }
            }
            var data = new ByteArrayOutputStream();
            assertTrue(ImageIO.write(source, "jpeg", data));
            BufferedImage image = BrowserJpeg.read(data.toByteArray());
            ByteBuffer rgba = ByteBuffer.allocate(image.getWidth() * image.getHeight() * 4);
            BrowserJpeg.writeRgba(image, rgba);
            rgba.flip();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    assertEquals(image.getRGB(x, y) << 8 | 0xFF, rgba.getInt());
                }
            }
        }
    }

    @Test
    void rejectsInvalidOrOversizedFrameBeforeDecode() throws IOException {
        assertThrows(IOException.class, () -> BrowserJpeg.read(new byte[64]));
        var data = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(1920, 1081, BufferedImage.TYPE_BYTE_GRAY), "jpeg", data));
        assertThrows(IOException.class, () -> BrowserJpeg.read(data.toByteArray()));
    }
}
