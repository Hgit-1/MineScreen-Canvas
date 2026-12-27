package dev.minescreen.client;

import java.util.ArrayList;
import java.util.List;

/** JR-only suffix on the existing synced status (wall) or notice (ceiling) field. */
record JrTransfers(String notice, String routes) {
    private static final String MARKER = "|jr:";

    static JrTransfers decode(String value) {
        int split = value.lastIndexOf(MARKER);
        if (split >= 0) {
            var result = new JrTransfers(value.substring(0, split), value.substring(split + MARKER.length()));
            if (!result.routes.isBlank() && result.valid()) return result;
        }
        return new JrTransfers(value, "");
    }

    String encode() {
        return routes.isBlank() ? notice : notice + MARKER + routes;
    }

    boolean valid() {
        if (routes.isBlank()) return true;
        if (routes.contains(MARKER)) return false;
        for (String entry : routes.split("[;；]", -1)) {
            String[] parts = entry.split("[=＝]", -1);
            if (parts.length != 2 || parts[0].isBlank() || lines(parts[1]).isEmpty()) return false;
        }
        return true;
    }

    List<String> at(String station) {
        if (routes.isBlank() || station.isBlank()) return List.of();
        for (String entry : routes.split("[;；]")) {
            String[] parts = entry.split("[=＝]", 2);
            if (parts.length == 2 && parts[0].trim().equalsIgnoreCase(station.trim())) {
                return lines(parts[1]);
            }
        }
        return List.of();
    }

    private static List<String> lines(String value) {
        var result = new ArrayList<String>();
        for (String name : value.split("[,，、]")) {
            String line = name.trim();
            if (!line.isEmpty() && !result.contains(line)) result.add(line);
        }
        return result;
    }
}
