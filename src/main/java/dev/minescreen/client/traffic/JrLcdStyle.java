package dev.minescreen.client.traffic;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import dev.minescreen.client.traffic.TrafficTemplateRepository.Template;

/** Stable preset IDs shared by onboard E235 pages and platform departure signs. */
public enum JrLcdStyle {
    AUTO, TIME, NEXT, ROUTE, RING, PLATFORM;

    public final String id = "jr_east_" + name().toLowerCase(Locale.ROOT);
    public final Template template = new Template(id, id, 0xFFF5F7FC, 0xFF162039, 0xFF91D538,
            "builtin_jr_east", null, null, List.of(), Template.BUILTIN.textSequence(), Template.BUILTIN.metadata());

    private static final Map<String, JrLcdStyle> BY_ID = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(style -> style.id, style -> style));

    public static JrLcdStyle find(String id) {
        return id == null ? null : BY_ID.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public JrLcdStyle page(long ticks, boolean arrived) {
        if (this != AUTO) return this;
        if (arrived) return PLATFORM;
        return switch (Math.floorMod(ticks / 100, 4)) {
            case 0 -> TIME;
            case 1 -> NEXT;
            case 2 -> ROUTE;
            default -> RING;
        };
    }
}
