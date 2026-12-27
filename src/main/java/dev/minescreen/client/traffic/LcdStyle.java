package dev.minescreen.client.traffic;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;

/** Stable IDs travel in the normal template field. No file transfer is needed. */
public enum LcdStyle {
    TRANSIT("builtin_transit", 0xFF101820, 0xFFFFFFFF, 0xFFFFB546),
    EXPRESS("builtin_express", 0xFF09264D, 0xFFF5FBFF, 0xFF60D6FF),
    LINE("builtin_line", 0xFFF6F6F2, 0xFF16212F, 0xFFC52347),
    METRO("builtin_metro", 0xFF082F30, 0xFFF0FFF9, 0xFF54EDAC),
    NIGHT("builtin_night", 0xFF101218, 0xFFFFDB86, 0xFFFF9642),
    AIRPORT("builtin_airport", 0xFF221D46, 0xFFFFFFFF, 0xFFC8B4FF);

    public final String id;
    public final int background;
    public final int foreground;
    public final int accent;
    private final Template template;

    LcdStyle(String id, int background, int foreground, int accent) {
        this.id = id;
        this.background = background;
        this.foreground = foreground;
        this.accent = accent;
        template = id.equals(Template.BUILTIN.id()) ? Template.BUILTIN
                : new Template(id, id, background, foreground, accent, Template.BUILTIN.layout(),
                        null, null, List.of(), Template.BUILTIN.textSequence(), Template.BUILTIN.metadata());
    }

    private static final Map<String, LcdStyle> BY_ID = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(style -> style.id, style -> style));

    public static LcdStyle find(String id) {
        return id == null || id.isBlank() ? TRANSIT
                : BY_ID.get(id.trim().toLowerCase(java.util.Locale.ROOT));
    }

    static Template resolve(String id) {
        LcdStyle style = find(id);
        return style == null ? Template.BUILTIN : style.template;
    }
}
