package dev.minescreen.client;

import java.net.URI;
import java.util.regex.Pattern;

/** Public room links only. Never keep tracking parameters, cookies or expiring stream URLs. */
record BilibiliLive(String room, boolean danmaku) {
    static final String GALA = "1231";
    private static final String GALA_ROOM = "21738461";
    private static final String PLAYER_PATH = "/blackboard/live/live-activity-player.html";
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Pattern ROOM_PATH = Pattern.compile("/(?:blanc/|h5/)?([1-9][0-9]{0,17})/?");

    BilibiliLive {
        if (!ID.matcher(room).matches()) throw new IllegalArgumentException("Invalid live room number");
        if (GALA_ROOM.equals(room)) room = GALA;
    }

    static BilibiliLive parse(String input) {
        String value = input.strip();
        if (ID.matcher(value).matches()) return new BilibiliLive(value, true);
        URI uri;
        try {
            uri = URI.create(value.contains("://") ? value : "https://" + value);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getRawUserInfo() != null || uri.getPort() != -1) return null;
        if ("live.bilibili.com".equalsIgnoreCase(uri.getHost())
                || "m.live.bilibili.com".equalsIgnoreCase(uri.getHost())) {
            var path = ROOM_PATH.matcher(uri.getRawPath());
            return path.matches() ? new BilibiliLive(path.group(1), true) : null;
        }
        if (!"www.bilibili.com".equalsIgnoreCase(uri.getHost()) || !PLAYER_PATH.equals(uri.getRawPath())
                || uri.getRawQuery() == null) return null;
        String id = null;
        boolean danmaku = true;
        for (String param : uri.getRawQuery().split("&")) {
            if (param.startsWith("cid=")) {
                if (id != null) return null;
                id = param.substring(4);
            }
            if (param.equals("danmaku=0")) danmaku = false;
        }
        return id != null && ID.matcher(id).matches() ? new BilibiliLive(id, danmaku) : null;
    }

    String roomUrl() {
        return "https://live.bilibili.com/" + room;
    }

    // The activity player rejects cid <= 1000 and expects a real room ID, not a vanity number.
    boolean supportsPlayer() {
        return Long.parseLong(room) > 1000;
    }

    String playerUrl() {
        if (!supportsPlayer()) return roomUrl();
        String cid = GALA.equals(room) ? GALA_ROOM : room;
        return "https://www.bilibili.com" + PLAYER_PATH + "?cid=" + cid + "&danmaku=" + (danmaku ? 1 : 0);
    }
}
