package dev.minescreen.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ScreenLightColorsTest {
    @Test
    void samplesDistinctSidesInNativeImageOrderAndClampsEdges() {
        var light = new ScreenLightColors();
        light.update(321, 181, (x, y) -> {
            assertTrue(x >= 0 && x < 321 && y >= 0 && y < 181);
            return x < 160 ? 0xFF0000FF : 0xFFFF0000;
        }, 1L);
        assertEquals(0xFF0000, light.at(0, 0));
        assertEquals(0x0000FF, light.at(1, 1));
        assertTrue((light.bloom(0.5F, 0.5F) >> 16) > 0);
        assertTrue((light.bloom(0.5F, 0.5F) & 255) > 0);
    }

    @Test
    void throttlesSamplingAndDarkCutsExtinguishImmediately() {
        var light = new ScreenLightColors();
        light.update(8, 4, (x, y) -> -1, 1L);
        assertEquals(15, light.level());
        light.update(8, 4, (x, y) -> { throw new AssertionError("sampled too early"); }, 30_000_001L);
        assertEquals(0xFFFFFF, light.at(0, 0));
        assertTrue(ScreenLightColors.glow(light.at(0, 0)) > 0);
        light.update(8, 4, (x, y) -> 0xFF000000, 90_000_001L);
        assertEquals(0, light.at(0, 0));
        assertEquals(0, light.level());
        assertEquals(0, light.bloom(0.5F, 0.5F));
        assertEquals(0, ScreenLightColors.glow(0x121212));
        light.reset();
        light.update(8, 4, (x, y) -> 0xFF00FF00, 710_000_001L);
        assertEquals(0x00FF00, light.at(0, 0));
    }

    @Test
    void invisibleRgbDoesNotEmitAndPremultipliedBrowserColoursAreNotDarkenedTwice() {
        var light = new ScreenLightColors();
        light.sample(1, 1, (x, y) -> 0x00ffffff);
        assertEquals(0, light.level());
        assertEquals(0, light.bloom(0.5F, 0.5F));
        light.sample(1, 1, (x, y) -> 0x80ff0000);
        assertEquals(0x000080, light.at(0, 0));
        var bgra = java.nio.ByteBuffer.wrap(new byte[] {(byte) 128, 0, 0, (byte) 128});
        light.sampleBrowser(1, 1, bgra);
        assertEquals(0x000080, light.at(0, 0));
        assertEquals(0, bgra.position());
        bgra.put(3, (byte) 0);
        light.sampleBrowser(1, 1, bgra);
        assertEquals(0, light.level());
    }

    @Test
    void mapsLuminanceWithPhysicalColorWeightsAndBlackDeadzone() {
        for (int color : new int[] {0xFF0000FF, 0xFF00FF00, 0xFFFF0000, -1, 0xFF080808}) {
            var light = new ScreenLightColors();
            light.update(32, 16, (x, y) -> color, 1L);
            if (color == 0xFF0000FF) assertEquals(7, light.level());
            if (color == 0xFF00FF00) assertEquals(13, light.level());
            if (color == 0xFFFF0000) assertEquals(5, light.level());
            if (color == -1) assertEquals(15, light.level());
            if (color == 0xFF080808) assertEquals(0, light.level());
        }
    }
}
