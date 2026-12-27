package dev.minescreen.client;

import java.util.ArrayList;
import java.util.regex.Pattern;

/** The wire format pairs a title and optional inline color for each platform. */
record MelbourneLine(String raw, String names, String colors) {
    private static final Pattern COLOR = Pattern.compile("(?i)#(?:[0-9a-f]{6}|[0-9a-f]{8})\\b");

    static MelbourneLine parse(String raw, boolean melbourne) {
        if (!melbourne || !COLOR.matcher(raw).find()) return new MelbourneLine(raw, raw, "");
        var names = new ArrayList<String>();
        var colors = new ArrayList<String>();
        for (String part : raw.split("[,;/]", -1)) {
            var match = COLOR.matcher(part);
            colors.add(match.find() ? match.group() : "");
            names.add(match.replaceAll("").trim());
        }
        // Trailing platforms can specify just a color, with no title override.
        while (!names.isEmpty() && names.getLast().isEmpty()) names.removeLast();
        return new MelbourneLine(raw, String.join(",", names), String.join(",", colors));
    }

    String encode(String titles, String palette) {
        if (names.equals(titles) && colors.equals(palette)) return raw;
        if (palette.isBlank()) return titles;
        String[] labels = titles.split("[,;/]", -1);
        String[] values = palette.split("[,;/]", -1);
        var combined = new ArrayList<String>();
        for (int i = 0; i < Math.max(labels.length, values.length); i++) {
            String label = i < labels.length ? COLOR.matcher(labels[i]).replaceAll("").trim() : "";
            String color = i < values.length ? values[i].trim() : values.length == 1 ? values[0].trim() : "";
            if (!color.isEmpty() && !color.startsWith("#")) color = "#" + color;
            combined.add((label + " " + color).trim());
        }
        return String.join(", ", combined);
    }
}
