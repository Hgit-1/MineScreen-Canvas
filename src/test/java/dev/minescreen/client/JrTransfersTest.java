package dev.minescreen.client;

import java.util.List;

import dev.minescreen.client.traffic.JrLcdStyle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class JrTransfersTest {
    private static final JrLcdPages.Labels LABELS = new JrLcdPages.Labels("Now", "Next", "Car", "To",
            "Transfers", "Formation", "Arriving", "Hold", "No route", "Dwell");
    private static final JrPlatformBoard.Sign SIGN = new JrPlatformBoard.Sign("JY", "2", false);

    @Test
    void sameIdAndFieldsGiveDistinctPlatformAndCabinPages() {
        var data = new LcdBoard.Data("JY", "West", "East", "Central", "03:00", "", "",
                "East=Red;Central=Blue");
        for (var style : JrLcdStyle.values()) {
            var platform = JrPlatformBoard.manual(style, data, SIGN, 0);
            var cabin = JrLcdPages.resolve(style, data, List.of(), 0, 0, false, 0, LABELS);
            assertNotSame(platform, cabin);
            assertEquals(JrPlatformBoard.LAYOUT, platform.layout());
            assertNotEquals(platform.layout(), cabin.layout());
            assertSame(platform, JrPlatformBoard.manual(style, data, SIGN, 0));
        }
        var platform = JrPlatformBoard.manual(JrLcdStyle.AUTO, data, SIGN, 100);
        assertTrue(platform.scene().stream().anyMatch(e -> e.text().contains("Red")));
        assertFalse(platform.scene().stream().anyMatch(e -> e.text().contains("Blue")));
        assertSame(platform, JrPlatformBoard.manual(JrLcdStyle.PLATFORM, data, SIGN, 100));
    }

    @Test
    void platformServicesControlRowsAndEmptyStateWithoutDemoTrains() {
        var departures = List.of(new JrPlatformBoard.Service("Fast", "East", "02:00", 8),
                new JrPlatformBoard.Service("Local", "West", "05:00", 6));
        var page = JrPlatformBoard.resolve(new JrPlatformBoard.Board(JrLcdStyle.AUTO, SIGN, "West", "Central",
                departures, List.of(), List.of(), "", "", false), 0);
        assertTrue(page.scene().stream().anyMatch(e -> e.text().equals("Local")));
        var empty = JrPlatformBoard.resolve(new JrPlatformBoard.Board(JrLcdStyle.AUTO, SIGN, "West", "Central",
                List.of(), List.of(), List.of(), "", "", false), 100);
        assertTrue(empty.scene().stream().anyMatch(e -> e.text().contains("案内")));
        assertFalse(empty.scene().stream().anyMatch(e -> e.text().equals("Local") || e.text().equals("新宿")));
    }

    @Test
    void onlyExplicitMappingsChangeLegacyNotices() {
        for (String notice : List.of("", "右侧开门", "Line A | Line B", "|jr:old")) {
            assertEquals(new JrTransfers(notice, ""), JrTransfers.decode(notice));
            assertEquals(notice, new JrTransfers(notice, "").encode());
        }
        for (String invalid : List.of("missing station", "=a", "a=", "a=，、", "a=a;b", "a=b=c")) {
            assertFalse(new JrTransfers("", invalid).valid(), invalid);
        }
    }

    @Test
    void preservesNoticeAndMatchesOnlyTheDisplayedStation() {
        var info = new JrTransfers("Doors right", "品川＝京急線，東海道線、京急線； Central = A, B;東京=中央線");
        assertTrue(info.valid());
        assertEquals(info, JrTransfers.decode(info.encode()));
        assertEquals(List.of("京急線", "東海道線"), info.at("品川"));
        assertEquals(List.of("A", "B"), info.at("central"));
        assertTrue(info.at("Central Park").isEmpty());
        assertTrue(info.at("新橋").isEmpty());
    }

    @Test
    void routeChangesRefreshAutoPagesAndArrivalWithoutExposingStorageSyntax() {
        var labels = LABELS;
        for (int tick : List.of(0, 100, 200)) {
            var data = new LcdBoard.Data("L", "West", "East", "Central_1", "01:15", "Doors right", "",
                    "Central=Red,Blue;West=Yellow").withSuffixHidden(true);
            var page = JrLcdPages.resolve(JrLcdStyle.AUTO, data, List.of(), 2, 8, tick == 200, tick, labels);
            assertTrue(page.scene().stream().anyMatch(e -> e.text().contains("Red")));
            assertTrue(page.scene().stream().anyMatch(e -> e.text().equals("Doors right")));
            assertFalse(page.scene().stream().anyMatch(e -> e.text().contains("Yellow") || e.text().contains("=")));
            var other = new LcdBoard.Data("L", "West", "East", "Central", "01:15", "Doors right", "",
                    "West=Yellow");
            var updated = JrLcdPages.resolve(JrLcdStyle.AUTO, other, List.of(), 2, 8, tick == 200, tick, labels);
            assertFalse(updated.scene().stream().anyMatch(e -> e.text().contains("Red") || e.text().contains("Yellow")));
        }
    }
}
