package dev.minescreen.client;

import java.util.List;
import java.util.Map;

import dev.minescreen.client.traffic.CreateTrainScheduleService;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.TrafficTemplateRepository.SceneElement;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class JrPlatformBoardTest {
    private static final JrPlatformBoard.Sign SIGN = new JrPlatformBoard.Sign("JB", "", false);

    @Test
    void trackOverrideAndSideSurviveSavingWithoutChangingStationBindings() {
        assertEquals("JB", SIGN.encode());
        assertEquals("", SIGN.at("Station 12").number());
        assertEquals("3A", SIGN.at("Central_3a").number());
        for (String number : List.of("", "7", "12A")) {
            var right = new JrPlatformBoard.Sign("JB", number, true);
            assertEquals(right, JrPlatformBoard.Sign.decode(right.encode()));
            assertEquals(number.isEmpty() ? "4" : number, right.at("East_4").number());
        }
        var fields = new LcdBoard.Data("JB", "East", "West", "", "12:00", "", "");
        for (boolean right : List.of(true, false)) {
            var sign = new JrPlatformBoard.Sign("JB", "7", right);
            var page = JrPlatformBoard.manual(JrLcdStyle.AUTO, fields, sign, 0);
            var track = page.scene().stream().filter(e -> e.text().equals("7")).findFirst().orElseThrow();
            assertEquals(right, track.x() > 0.5);
            assertFalse(page.scene().stream().anyMatch(e -> e.text().contains("|P:")));
        }
    }

    @Test
    void manualRowsKeepTheirOwnSuffixCodeAndTime() {
        var fields = new LcdBoard.Data("JB", "JB39 千葉_1；JB33 津田沼_2", "市川_3", "船橋_4",
                "13:50;13:55", "", "");
        var data = JrPlatformBoard.formatStations(fields, name -> LcdBoard.stationName(name, true));
        var page = JrPlatformBoard.manual(JrLcdStyle.TIME, data, SIGN.at(fields.from()), 0);
        var text = page.scene().stream().map(SceneElement::text).toList();
        assertTrue(text.containsAll(List.of("3", "千葉", "津田沼", "39", "33", "13:50", "13:55")));
        assertFalse(text.stream().anyMatch(t -> t.contains("_") || t.contains(";")));
        var image = JrLcdRaster.paint(page.scene(), Map.of(), page.backgroundColor(), true);
        if (image != null) {
            assertEquals(1280, image.getWidth());
            assertEquals(320, image.getHeight());
        }
    }

    @Test
    void inboundRequiresExactPlatformInTheTrainRoute() {
        assertNull(JrPlatformBoard.inbound("A", List.of("A", "B", "~C_1", "C_2"), "C_1"));
        assertNull(JrPlatformBoard.inbound("", List.of("C"), "C"));
        assertEquals(List.of(), JrPlatformBoard.inbound("C_1", List.of("D"), "C_1"));
        assertEquals(List.of("A", "B"), JrPlatformBoard.inbound("A", List.of("A", "~X", "B", "C", "D"), "C"));
    }

    @Test
    void autoCanShowBothServicesPositionsAndNoticesBeforeArrivalTakesPriority() {
        var rows = List.of(new JrPlatformBoard.Service("Local", "East", "12:30", 6),
                new JrPlatformBoard.Service("Local", "West", "12:40", 8));
        for (boolean near : List.of(true, false)) {
            var board = new JrPlatformBoard.Board(JrLcdStyle.AUTO, SIGN, "East", "Central", rows,
                    List.of("West"), List.of(new JrPlatformBoard.Position("West", true)), "Delay", "", near);
            int tick = 0;
            for (var page : List.of(JrLcdStyle.TIME, JrLcdStyle.NEXT, JrLcdStyle.PLATFORM)) {
                var resolved = JrPlatformBoard.resolve(board, tick);
                assertEquals(near ? JrLcdStyle.RING.id : page.id, resolved.id());
                assertSame(resolved, JrPlatformBoard.resolve(board, tick + 99));
                tick += 100;
            }
        }
    }

    @Test
    void etaDoesNotReportAStopWhileStillMoving() {
        assertEquals("—", eta(CreateTrainScheduleService.UNKNOWN_ETA_TICKS, false));
        assertEquals("信号待ち", eta(0, true));
        assertEquals("停車中", eta(0, false));
        assertEquals("約 1 分後", eta(1, false));
        assertEquals("約 1 分後", eta(1200, false));
        assertEquals("約 2 分後", eta(1201, false));
    }

    private static String eta(long ticks, boolean held) {
        return JrPlatformBoard.eta(new CreateTrainScheduleService.Departure(null, "", "", "", "", "",
                false, 0, ticks, -1, held));
    }

    @Test
    void tickerOccupiesASeparateBoundedStripAndDoesNotRepaintEveryTick() {
        for (String notice : List.of("Delay", "Long message ".repeat(7))) {
            var data = new LcdBoard.Data("JB", "West", "Central", "", "12:00", notice, "");
            var page = JrPlatformBoard.manual(JrLcdStyle.PLATFORM, data, SIGN, 0);
            assertSame(page, JrPlatformBoard.manual(JrLcdStyle.PLATFORM, data, SIGN, 40));
            var ticker = page.scene().getLast();
            assertEquals("marquee", ticker.align());
            var image = JrLcdRaster.paint(page.scene(), Map.of(), page.backgroundColor(), true);
            assertNotNull(image);
            assertEquals(JrPlatformBoard.HEIGHT + JrLcdRaster.TICKER_HEIGHT, image.getHeight());
            assertTrue(image.getWidth() <= 4096 && JrLcdRaster.tickerSpan(ticker) <= image.getWidth());
            if (notice.equals("Delay")) assertEquals(900, JrLcdRaster.tickerSpan(ticker));
        }
    }
}
