package dev.minescreen.client;

import java.util.List;
import java.util.stream.IntStream;

import dev.minescreen.client.compat.MovingStructureCompat.ArrivalPhase;
import dev.minescreen.client.traffic.JrLcdStyle;
import dev.minescreen.client.traffic.TrafficTemplateRepository.SceneElement;
import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class JrCabinTest {
    private static final JrLcdPages.Labels LABELS = new JrLcdPages.Labels("Now", "Next", "Car", "To",
            "Transfers", "Formation", "Arriving", "Hold", "No route", "Dwell");

    private static Template page(JrLcdStyle style, String from, String next, String terminal,
            List<String> stops, long ticks) {
        var fields = new LcdBoard.Data("L", terminal, from, next, "01:02", "", "");
        return JrLcdPages.resolve(style, fields, stops, 2, 8, false, ticks, LABELS);
    }

    private static List<String> body(Template page) {
        return page.scene().stream().filter(e -> e.type().equals("text") && e.y() >= 0.30)
                .map(SceneElement::text).toList();
    }

    @Test
    void fullLegDoesNotPutPassedStopsAfterTheNextStation() {
        var leg = List.of("West", "Park", "Central", "East", "Airport");
        var time = body(page(JrLcdStyle.TIME, "", "Central", "Airport", leg, 0));
        assertFalse(time.contains("West") || time.contains("Park"));
        var diagram = body(page(JrLcdStyle.ROUTE, "", "Central", "Airport", leg, 0));
        assertEquals(leg, diagram.stream().filter(leg::contains).toList());
    }

    @Test
    void movingWindowKeepsLateStopsAndTheSelectedStationVisible() {
        var leg = IntStream.rangeClosed(1, 32).mapToObj(i -> "S" + i).toList();
        for (var style : List.of(JrLcdStyle.NEXT, JrLcdStyle.ROUTE)) {
            var names = body(page(style, "", "S31", "S32", leg, 0));
            assertTrue(names.containsAll(List.of("S30", "S31", "S32")), style.name());
            assertEquals(1, names.stream().filter("S31"::equals).count());
        }
    }

    @Test
    void sameCurrentAndNextMustNotAdvanceTheMarker() {
        var names = body(page(JrLcdStyle.TIME, "East", "East", "Airport", List.of(), 0));
        assertEquals("East", names.getFirst());
    }

    @Test
    void phaseOverridesAndLineColourDoNotLeakAcrossTrains() {
        var fields = new LcdBoard.Data("L", "Airport", "", "East", "00:45", "Notice", "", "East=Metro");
        for (var phase : ArrivalPhase.values()) {
            var ride = new JrLcdPages.Ride(phase, true, 0xFF123456);
            var page = JrLcdPages.resolve(JrLcdStyle.AUTO, fields, List.of("West", "East", "Park", "Airport"),
                    2, 8, ride, 300, LABELS);
            var texts = page.scene().stream().map(SceneElement::text).toList();
            assertEquals(0xFF123456, page.accentColor());
            switch (phase) {
                case EN_ROUTE -> assertEquals(JrLcdStyle.RING.id, page.id());
                case NO_ROUTE -> {
                    assertTrue(texts.contains("No route"));
                    assertFalse(texts.contains("East") || texts.contains("Airport") || texts.contains("Next"));
                }
                case APPROACHING -> assertTrue(texts.containsAll(List.of("Arriving", "East", "Metro")));
                case WAITING_SIGNAL -> {
                    assertTrue(texts.contains("Hold"));
                    assertFalse(texts.contains("00:45"));
                }
                case ARRIVED -> {
                    assertEquals(JrLcdStyle.PLATFORM.id, page.id());
                    assertTrue(texts.containsAll(List.of("Now", "Dwell 00:45")));
                    assertTrue(body(page).contains("East"));
                    assertFalse(body(page).contains("Airport"));
                }
            }
        }
    }

    @Test
    void skippedStopsAndPlatformSuffixesDoNotCreatePhantomStations() {
        var leg = List.of("West", "~Skipped", "East", "Park", "Airport");
        var names = body(page(JrLcdStyle.TIME, "", "East_1", "Airport", leg, 0));
        assertEquals("East_1", names.getFirst());
        assertTrue(names.contains("Park"));
        assertFalse(names.contains("East") || names.contains("West") || names.contains("~Skipped"));
        assertFalse(names.stream().anyMatch(t -> t.startsWith("+")));
    }

    @Test
    void sampleShowsStationNumbersAndHubCodeWithoutNumberingOtherLines() {
        var page = JrLcdPages.resolve(JrLcdStyle.TIME, JrLcdPages.SAMPLE, List.of(), 0, 0, false, 0, LABELS);
        assertTrue(page.scene().stream().map(SceneElement::text).toList().containsAll(
                List.of("SGW", "25", "26", "27", "28", "29", "高輪", "ゲートウェイ")));
        assertFalse(body(page(JrLcdStyle.TIME, "", "品川", "東京", List.of(), 0)).contains("25"));
    }

    @Test
    void stationCodeComesFromLineAndStopNotFromPositionInTheLeg() {
        for (var pair : List.of(List.of("JN", "登戸_2", "14"), List.of("JY", "Takanawa Gateway", "26"),
                List.of("山手線", "Tōkyō", "01"))) {
            var fields = new LcdBoard.Data(pair.get(0), "", "", pair.get(1), "", "", "");
            var page = JrLcdPages.resolve(JrLcdStyle.TIME, fields, List.of(), 0, 0, false, 0, LABELS);
            assertTrue(body(page).contains(pair.get(2)));
        }
    }

    @Test
    void partialCircuitDoesNotConnectTheLastVisibleStopBackToTheFirst() {
        var fields = new LcdBoard.Data("L", "", "", "S1", "", "", "");
        var ride = new JrLcdPages.Ride(ArrivalPhase.EN_ROUTE, true, 0);
        var stops = IntStream.rangeClosed(1, 32).mapToObj(i -> "S" + i).toList();
        var arc = JrLcdPages.resolve(JrLcdStyle.AUTO, fields, stops, 1, 4, ride, 300, LABELS);
        assertEquals(JrLcdStyle.TIME.id, arc.id());
        assertTrue(body(arc).contains("S1・S2"));
        var map = JrLcdPages.resolve(JrLcdStyle.RING, fields, stops, 1, 4, ride, 0, LABELS);
        assertEquals(JrLcdStyle.ROUTE.id, map.id());
        var complete = JrLcdPages.resolve(JrLcdStyle.AUTO, fields, stops.subList(0, 30), 1, 4, ride, 300, LABELS);
        assertEquals(JrLcdStyle.RING.id, complete.id());
    }

    @Test
    void automaticLinearServiceNeverDrawsARing() {
        var leg = List.of("A", "B", "C", "D", "E", "F", "G", "H");
        for (int tick = 0; tick < 800; tick += 100) {
            assertNotEquals(JrLcdStyle.RING.id, page(JrLcdStyle.AUTO, "", "B", "H", leg, tick).id());
        }
    }
}
