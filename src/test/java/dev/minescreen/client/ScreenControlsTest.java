package dev.minescreen.client;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ScreenControlsTest {
    private final UUID group = UUID.randomUUID();
    private final PreviewInput input = new PreviewInput();
    private final Recorder target = new Recorder();

    @Test
    void letterboxDoesNotReceiveInputAndEdgesMapToLastPixel() {
        PreviewArea area = PreviewArea.fit(10, 10, 320, 240, 1920, 1080);
        assertEquals(new PreviewArea(10, 40, 320, 180), area);
        assertFalse(area.contains(120, 39.99));
        assertTrue(area.contains(10, 40));
        assertFalse(area.contains(330, 80));
        assertFalse(area.contains(30, 220));
        assertEquals(960, PreviewArea.pixel(170, area.left(), area.width(), 1920));
        assertEquals(1079, PreviewArea.pixel(219.99, area.top(), area.height(), 1080));
        assertEquals(0, PreviewArea.pixel(-5, 0, 300, 0));
        assertEquals(new PreviewArea(88, 0, 125, 250), PreviewArea.fit(1, 0, 300, 250, 1, 2));
    }

    @Test
    void sliderDragClampsWhenReleasedOutsidePanel() {
        assertEquals(0.0, PreviewArea.fraction(-1, 50, 200));
        assertEquals(0.5, PreviewArea.fraction(150, 50, 200));
        assertEquals(1.0, PreviewArea.fraction(300, 50, 200));
    }

    @Test
    void draggingAcrossRegionsKeepsOriginalOwnerAndLastValidPosition() {
        var start = new PreviewInput.Pointer(group, 0, target, 1, 2);
        var end = new PreviewInput.Pointer(group, 0, target, 42, 17);
        var other = new PreviewInput.Pointer(group, 1, target, 90, 60);
        input.press(start, 0);
        input.move(end);
        input.move(other);
        assertTrue(input.release(other, 0));
        assertFalse(input.release(null, 0));
        assertEquals(List.of("focus true", "move 1 2", "press 0", "move 42 17",
                "release 0 42 17"), target.log);
    }

    @Test
    void releaseAllClearsEveryHeldButtonAndKeyExactlyOnce() {
        var pointer = new PreviewInput.Pointer(group, 1, target, 7, 9);
        input.press(pointer, 0);
        input.press(pointer, 1);
        input.keyPress(65, 30, 0);
        input.keyPress(65, 30, 0);
        input.keyRelease(66, 31, 0);
        input.clear();
        input.clear();
        assertNull(input.focus());
        assertEquals(1, target.log.stream().filter("release 0 7 9"::equals).count());
        assertEquals(1, target.log.stream().filter("release 1 7 9"::equals).count());
        assertEquals(List.of("up 65"), target.log.stream().filter(s -> s.startsWith("up")).toList());
        assertEquals("focus false", target.log.getLast());
    }

    @Test
    void switchingSessionsReleasesOldKeysBeforeNewFocus() {
        var other = new Recorder();
        input.press(new PreviewInput.Pointer(group, 0, target, 1, 1), 0);
        input.release(null, 0);
        input.keyPress(65, 30, 0);
        input.press(new PreviewInput.Pointer(group, 0, other, 1, 1), 0);
        assertEquals(List.of("up 65", "focus false"),
                target.log.subList(target.log.size() - 2, target.log.size()));
        assertEquals("focus true", other.log.getFirst());
    }

    @Test
    void blankPageIsNotPrefixedWithHttpsOrConfusedWithAHost() {
        assertEquals("about:blank", WebAddressDraft.normalize(" about://blank "));
        assertEquals("about:blank", WebAddressDraft.normalize("ABOUT:blank"));
        assertEquals("https://example.org", WebAddressDraft.normalize("example.org"));
        assertNotEquals("about:blank", WebAddressDraft.normalize("about://blank.example.org"));
    }

    @Test
    void draftsSurviveBlurAndWidgetRebuildUntilExplicitNavigation() {
        WebAddressDraft address = new WebAddressDraft();
        address.sync("https://old.test/");
        address.detach();
        assertFalse(address.accept("unfinished", false, false, "https://old.test/", 2, 0));
        assertFalse(address.accept("https://old.test/", true, false, "https://next.test/", 2, 0));
        assertTrue(address.accept("unfinished", false, true, "https://next.test/", 2, 0));
        assertEquals(2, address.tab());
        assertFalse(address.accept("https://next.test/", false, false, "about:blank", 3, 0));
    }

    @Test
    void delayedNavigationHoldsRequestedUrlUntilRedirectSettles() {
        WebAddressDraft address = new WebAddressDraft();
        String requested = "https://next.test/";
        address.navigating(requested, 0);
        assertFalse(address.accept(requested, false, false, "https://old.test/", 0, 1));
        assertTrue(address.accept(requested, false, false, "https://redirect.test/", 0,
                TimeUnit.SECONDS.toNanos(4)));
    }

    @Test
    void tabWindowSupportsNavigatingBothDirectionsFromEveryTab() {
        for (int active = 0; active < 16; active++) {
            int start = WebAddressDraft.firstVisible(active, 16, 5);
            assertTrue(start <= Math.max(0, active - 1));
            assertTrue(start + 5 > Math.min(15, active + 1));
            assertTrue(start >= 0 && start + 5 <= 16);
        }
    }

    private static final class Recorder implements ScreenInputTarget {
        final List<String> log = new ArrayList<>();

        @Override public int inputWidth() { return 100; }
        @Override public int inputHeight() { return 100; }
        @Override public void focus(boolean value) { log.add("focus " + value); }
        @Override public void mouseMove(int x, int y) { log.add("move " + x + " " + y); }
        @Override public void mousePress(int x, int y, int button) { log.add("press " + button); }
        @Override public void mouseRelease(int x, int y, int button) {
            log.add("release " + button + " " + x + " " + y);
        }
        @Override public void mouseWheel(int x, int y, double amount, int modifiers) {}
        @Override public void keyPress(int key, long scan, int modifiers) { log.add("down " + key); }
        @Override public void keyRelease(int key, long scan, int modifiers) { log.add("up " + key); }
        @Override public void keyTyped(char character, int modifiers) {}
    }
}
