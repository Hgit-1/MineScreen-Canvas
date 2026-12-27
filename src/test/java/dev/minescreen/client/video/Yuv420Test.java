package dev.minescreen.client.video;

import java.nio.ByteBuffer;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class Yuv420Test {
    @Test
    void convertsLimitedRangeToOpaqueRgba() {
        assertEquals(3_110_400, Yuv420.size(1920, 1080));
        ByteBuffer input = ByteBuffer.wrap(new byte[] {
                16, (byte) 235, 81, 81, 16, (byte) 235, 81, 81,
                (byte) 128, 90, (byte) 128, (byte) 240});
        ByteBuffer result = ByteBuffer.allocate(32);
        Yuv420.toRgba(input, result, 4, 2);
        for (int row = 0; row < 2; row++) {
            assertEquals(0xFF000000, result.getInt(row * 16));
            assertEquals(0xFFFFFFFF, result.getInt(row * 16 + 4));
            assertEquals(0xFF0000FF, result.getInt(row * 16 + 8));
            assertEquals(0xFF0000FF, result.getInt(row * 16 + 12));
        }
    }

    @Test
    void oddDimensionsIncludeTheLastChromaRowAndColumn() {
        assertEquals(17, Yuv420.size(3, 3));
        byte[] frame = new byte[17];
        Arrays.fill(frame, 0, 9, (byte) 16);
        Arrays.fill(frame, 9, 17, (byte) 128);
        frame[8] = 81;
        frame[12] = 90;
        frame[16] = (byte) 240;
        ByteBuffer output = ByteBuffer.allocateDirect(36);
        Yuv420.toRgba(ByteBuffer.wrap(frame), output, 3, 3);
        assertEquals(0xFF0000FF, output.getInt(32));
        assertThrows(IllegalArgumentException.class, () ->
                Yuv420.toRgba(ByteBuffer.allocate(16), output.clear(), 3, 3));
    }
}
