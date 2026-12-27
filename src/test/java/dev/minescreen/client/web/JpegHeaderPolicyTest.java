package dev.minescreen.client.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

final class JpegHeaderPolicyTest {
    @Test
    void acceptsJdkBaselineEncoderOutput() throws Exception {
        BufferedImage image = new BufferedImage(16, 9, BufferedImage.TYPE_3BYTE_BGR);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "jpeg", bytes));
        assertNotNull(JpegHeaderPolicy.inspect(bytes.toByteArray(), 64, 4_096L));
    }

    @Test
    void acceptsBoundedSofAndRejectsOversizedOrTruncatedHeaders() {
        byte[] bounded = header(1_280, 720);
        JpegHeaderPolicy.Dimensions dimensions = JpegHeaderPolicy.inspect(bounded,
                8_192, 8_294_400L);
        assertNotNull(dimensions);
        assertEquals(1_280, dimensions.width());
        assertEquals(720, dimensions.height());

        assertNull(JpegHeaderPolicy.inspect(header(20_000, 20_000),
                8_192, 8_294_400L));
        assertNull(JpegHeaderPolicy.inspect(new byte[] {(byte) 0xFF, (byte) 0xD8},
                8_192, 8_294_400L));
    }

    private static byte[] header(int width, int height) {
        return new byte[] {
                (byte) 0xFF, (byte) 0xD8,
                (byte) 0xFF, (byte) 0xC0,
                0, 17, 8,
                (byte) (height >>> 8), (byte) height,
                (byte) (width >>> 8), (byte) width,
                3,
                1, 0x22, 0,
                2, 0x11, 1,
                3, 0x11, 1
        };
    }
}
