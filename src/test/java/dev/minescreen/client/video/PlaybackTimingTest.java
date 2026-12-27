package dev.minescreen.client.video;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PlaybackTimingTest {
    @Test
    void preservesNativeCadenceAndThinsOnlyDistantFrames() {
        assertEquals(24, PlaybackTiming.outputRate(24, 30));
        assertEquals(25, PlaybackTiming.outputRate(50, 30));
        assertEquals(29.97, PlaybackTiming.outputRate(59.94, 30), 0.0001);
        assertEquals(30, PlaybackTiming.outputRate(Double.NaN, 30));
        for (int fps : new int[] {24, 25, 30}) {
            int shown = 0;
            for (int i = 0; i < fps; i++) {
                if (PlaybackTiming.present(i, fps, 10)) shown++;
            }
            assertEquals(10, shown);
        }
    }

    @Test
    void preservesCanvasShapeWithoutUpscalingInThePipe() {
        assertEquals(0.375, PlaybackTiming.nativeScale(1920, 960, 640, 360));
        assertEquals(0.5, PlaybackTiming.nativeScale(3840, 2160, 1920, 1080));
        assertEquals(1, PlaybackTiming.nativeScale(960, 540, 1080, 1920));
        assertEquals(1, PlaybackTiming.nativeScale(960, 540, 0, 0));
        double scale = PlaybackTiming.reducedScale(1920, 960, 1, 15, 30);
        assertEquals(0.425, scale * scale, 0.0001);
        assertEquals(1, PlaybackTiming.reducedScale(640, 360, 1, 10, 30));
    }

    @Test
    void comparesVideoAgainstAudioAcrossMultipleLoops() {
        assertEquals(30, PlaybackTiming.delayMs(15, 17_985, 6_000));
        assertEquals(-30, PlaybackTiming.delayMs(5_990, 18_020, 6_000));
        assertEquals(-6_010, PlaybackTiming.delayMs(10, 6_020, 0));
    }

    @Test
    void transientLagDoesNotChangeRateButSustainedOverloadDoes() {
        PlaybackTiming timing = new PlaybackTiming();
        assertEquals(30, timing.sustainableFps(30, 100, 500));
        assertEquals(30, timing.sustainableFps(30, 500, 350));
        assertEquals(30, timing.sustainableFps(30, 600, 0));
        assertEquals(30, timing.sustainableFps(30, 800, 100));
        assertEquals(30, timing.sustainableFps(30, 900, 200));
        assertEquals(13, timing.sustainableFps(30, 1100, 400));
        assertEquals(5, timing.sustainableFps(5, 1800, 800));
    }
}
