package dev.minescreen.client;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BilibiliLiveTest {
    @Test
    void galaHasSeparateRoomAndPlayerAddresses() {
        for (String value : List.of("1231", "21738461", "https://live.bilibili.com/1231?from=share")) {
            var live = BilibiliLive.parse(value);
            assertEquals("https://live.bilibili.com/1231", live.roomUrl());
            assertEquals("https://www.bilibili.com/blackboard/live/live-activity-player.html?cid=21738461&danmaku=1",
                    live.playerUrl());
            assertEquals(live, BilibiliLive.parse(live.playerUrl()));
        }
    }

    @Test
    void acceptsRoomLinksButNeverCopiesTrackingData() {
        for (String value : List.of(" 7654321 ", "live.bilibili.com/7654321/", "https://m.live.bilibili.com/7654321",
                "http://live.bilibili.com/h5/7654321?foo=2#section", "https://LIVE.BILIBILI.COM/blanc/7654321?cid=1231")) {
            var room = BilibiliLive.parse(value);
            assertEquals("https://live.bilibili.com/7654321", room.roomUrl());
            assertEquals(new BilibiliLive("7654321", true), BilibiliLive.parse(room.playerUrl()));
        }
        var mutedComments = new BilibiliLive("7654321", false);
        var restored = BilibiliLive.parse(mutedComments.playerUrl() + "&tag=other&tracking=1");
        assertEquals(mutedComments, restored);
        assertEquals(mutedComments.playerUrl(), restored.playerUrl());
    }

    @Test
    void tinyShortIdsUseTheFullPageInsteadOfAnInvalidPlayer() {
        for (String value : List.of("6", "1000")) {
            var live = BilibiliLive.parse(value);
            assertFalse(live.supportsPlayer());
            assertEquals(live.roomUrl(), live.playerUrl());
        }
        assertTrue(BilibiliLive.parse("1001").supportsPlayer());
    }

    @Test
    void rejectsNonRoomsAndAmbiguousUrls() {
        for (String value : List.of("", "0", "00001231", "-1", "1.5", "9".repeat(19), "b23.tv/example",
                "https://live.bilibili.com.example.org/1231", "https://example.org@live.bilibili.com/1231",
                "https://live.bilibili.com@other.example/1231", "https://live.bilibili.com:8443/1231",
                "https://live.bilibili.com/blackboard/1231.html", "https://live.bilibili.com/1/2",
                "https://live.bilibili.com/%31", "https://live.bilibili.com/12 34", "file://live.bilibili.com/1231",
                "https://www.bilibili.com/video/1231", "https://live.bilibili.com/", "https://www.bilibili.com/",
                "https://www.bilibili.com/blackboard/live/live-activity-player.html?cid=1231&cid=4567")) {
            assertNull(BilibiliLive.parse(value), value);
        }
    }
}
