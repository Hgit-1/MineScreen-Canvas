package dev.minescreen.client.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ScreencastFramesTest {
    @Test
    void videoOnlyPagesAreNotHalvedAndAnimatedPagesStayCapped() {
        for (int rate : new int[] {24, 25, 30, 60}) {
            ScreencastFrames frames = new ScreencastFrames();
            int count = 0;
            for (int i = 0; i < rate * 6; i++) {
                frames.offer("jpeg");
                if (frames.poll(i * 1_000_000_000L / rate, 30) != null) count++;
            }
            assertEquals(6 * Math.min(30, rate), count);
        }
    }

    @Test
    void pendingFinalChangeSurvivesUntilDueButDoesNotLeakAcrossTabs() {
        ScreencastFrames frames = new ScreencastFrames();
        frames.offer("first");
        assertEquals("first", frames.poll(0, 15));
        frames.offer("stale");
        assertNull(frames.poll(15_000_000, 15));
        frames.offer("last");
        assertEquals("last", frames.poll(70_000_000, 15));
        frames.offer("hidden");
        frames.reset();
        assertNull(frames.poll(71_000_000, 15));
        frames.offer("restored");
        assertEquals("restored", frames.poll(72_000_000, 15));
    }
}
