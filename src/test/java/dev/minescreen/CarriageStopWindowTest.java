package dev.minescreen;

import org.junit.jupiter.api.Test;

import static dev.minescreen.CarriageStopWindow.LIMIT;
import static org.junit.jupiter.api.Assertions.*;

final class CarriageStopWindowTest {
    @Test
    void keepsTheAnchorAndFollowingStopsAcrossLongSchedules() {
        for (int length : new int[]{1, 26, 30, 32, 33, 48, 120}) {
            for (int active = 0; active < length; active++) {
                int first = CarriageStopWindow.first(length, active);
                int end = Math.min(length, first + LIMIT);
                assertTrue(first >= 0 && first <= active);
                assertTrue(end >= Math.min(length, active + 5));
                assertEquals(Math.min(length, LIMIT), end - first);
            }
        }
    }

    @Test
    void inferredSkipsOnlyUseSparePacketEntries() {
        assertEquals(2, CarriageStopWindow.skipBudget(30));
        assertEquals(0, CarriageStopWindow.skipBudget(32));
        assertEquals(0, CarriageStopWindow.skipBudget(48));
    }
}
