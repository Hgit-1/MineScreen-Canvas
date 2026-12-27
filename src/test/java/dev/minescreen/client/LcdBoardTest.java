package dev.minescreen.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LcdBoardTest {
    @Test
    void fallbackStationDoesNotRepeatTerminalInDirection() {
        var data = new LcdBoard.Data("M1", "Harbour", "Park", "", "", "", "");
        assertEquals("Harbour", data.station());
        assertEquals("Park", data.direction());
        assertEquals("Park", new LcdBoard.Data("", "", "Park", "", "", "", "").station());
        assertEquals("North", new LcdBoard.Data("", "South", "", "North", "", "", "").station());
    }

    @Test
    void optionalNoticesNeverLeaveSeparatorsBehind() {
        assertEquals("A", LcdBoard.join("A", ""));
        assertEquals("B", LcdBoard.join("", "B"));
        assertEquals("A  ·  B", LcdBoard.join("A", "B"));
    }

    @Test
    void stationSuffixOnlyAffectsDisplayedNames() {
        var data = new LcdBoard.Data("A_2", "West_End_1", "Park_2", "North_3", "", "Door_L", "");
        assertSame(data, data.withSuffixHidden(false));
        var visible = data.withSuffixHidden(true);
        assertEquals("North", visible.station());
        assertEquals("Park  →  West_End", visible.direction());
        assertEquals("A_2", visible.line());
        assertEquals("Door_L", visible.notice());
        assertEquals("North_3", data.next());
    }

    @Test
    void platformColorsRoundTripWithoutChangingOtherLineNames() {
        String raw = "A #FFB81C; B; @train #FF008542";
        var line = MelbourneLine.parse(raw, true);
        assertEquals("A,B,@train", line.names());
        assertEquals("#FFB81C,,#FF008542", line.colors());
        assertEquals(raw, line.encode(line.names(), line.colors()));
        assertEquals("@line #279FD5, @dest #279FD5", line.encode("@line,@dest", "279FD5"));
        assertEquals("#D22630, #008542", line.encode("", "D22630, #008542"));
        assertEquals("Line 1/A #123456", MelbourneLine.parse("Line 1/A #123456", false).names());
        assertEquals("Line 1", MelbourneLine.parse("Line 1", true).names());
    }

    @Test
    void everyDepartureFitsAtAllEditorFontSizes() {
        for (int size : new int[] {25, 50, 75, 100, 125, 150, 200}) {
            int width = Math.round(11200F / size);
            int height = Math.round(8400F / size);
            var table = DepartureLayout.fit(width, height, 9, 4200F / size);
            assertTrue(table.capacity() >= 1 && table.capacity() <= 4);
            assertTrue(table.firstRow() + table.capacity() * 21 <= height);
            assertTrue(table.firstRow() + 12 + table.linesAfter(12, 9) * 9 <= height);
            assertTrue(table.timeWidth() <= width / 2);
        }
        assertEquals(2, DepartureLayout.fit(112, 84, 9, 42).capacity());
        assertEquals(4, DepartureLayout.fit(336, 168, 9, 42).capacity());
    }
}
