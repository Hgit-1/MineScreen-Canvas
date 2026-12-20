package dev.minescreen.network;

import java.util.List;
import java.util.UUID;

/** Rules shared by the optional Create bridge and the train profile codec. */
public final class TrainProfilePolicy {
    static final int MAX_ENTRIES = 2048;
    static final int MAX_STOPS = 128;
    static final int MAX_NAME = 128;

    private TrainProfilePolicy() {
    }

    public static boolean mayEdit(UUID player, UUID owner, boolean operator) {
        return operator || player.equals(owner);
    }

    static String name(String value) {
        if (value == null) return "";
        if (value.length() <= MAX_NAME) return value;
        int end = Character.isHighSurrogate(value.charAt(MAX_NAME - 1)) ? MAX_NAME - 1 : MAX_NAME;
        return value.substring(0, end);
    }

    static List<String> stops(List<String> names) {
        return names == null ? List.of()
                : names.stream().limit(MAX_STOPS).map(TrainProfilePolicy::name).toList();
    }

    static int count(int value, int maximum) {
        if (value < 0 || value > maximum) {
            throw new IllegalArgumentException("Invalid train profile count: " + value);
        }
        return value;
    }
}
