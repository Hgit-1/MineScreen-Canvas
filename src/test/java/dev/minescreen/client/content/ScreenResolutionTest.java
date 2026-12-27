package dev.minescreen.client.content;

import org.junit.jupiter.api.Test;

import static dev.minescreen.client.content.ScreenResolution.percent;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ScreenResolutionTest {
    @Test
    void automaticWebUsesTheLargestFittingPreset() {
        assertEquals(50, percent(3840, 1920, ScreenContentType.WEB, 0, 100));
        assertEquals(50, percent(2160, 3840, ScreenContentType.WEB, 0, 100));
        assertEquals(75, percent(2560, 1440, ScreenContentType.WEB, 0, 100));
        assertEquals(100, percent(1920, 1080, ScreenContentType.WEB, 0, 100));
        assertEquals(33, percent(3840, 1920, ScreenContentType.WEB, 0, 33));
    }

    @Test
    void automaticVideoLimitsRawFramesWithoutUpscalingSmallerCanvases() {
        assertEquals(50, percent(3840, 1920, ScreenContentType.VIDEO, 0, 100));
        assertEquals(50, percent(3840, 2160, ScreenContentType.VIDEO, 0, 100));
        assertEquals(100, percent(1920, 1080, ScreenContentType.VIDEO, 0, 100));
        assertEquals(33, percent(3840, 2160, ScreenContentType.VIDEO, 0, 33));
    }

    @Test
    void manualChoiceAndVncRetainFullResolution() {
        assertEquals(100, percent(3840, 2160, ScreenContentType.WEB, 100, 50));
        assertEquals(100, percent(3840, 2160, ScreenContentType.VIDEO, 100, 50));
        assertEquals(100, percent(3840, 2160, ScreenContentType.VNC, 0, 100));
    }
}
