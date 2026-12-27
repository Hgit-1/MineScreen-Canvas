package dev.minescreen.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.minescreen.ScreenGroup;
import dev.minescreen.client.network.ClientNetworkState;
import net.minecraft.client.multiplayer.ClientLevel;

/** Reports only a quantized luma level, never video pixels or files, through the optional channel. */
final class ScreenLightReporter {
    private static final Map<UUID, Sent> SENT = new HashMap<>();
    private static long nextPollNanos;

    private ScreenLightReporter() {}

    static void reset() {
        SENT.clear();
        nextPollNanos = 0L;
    }

    static void tick(ClientLevel level) {
        if (level == null) {
            reset();
            return;
        }
        if (!ClientNetworkState.canSendScreenLight()) {
            SENT.clear();
            return;
        }
        long now = System.nanoTime();
        if (now < nextPollNanos) return;
        nextPollNanos = now + TimeUnit.MILLISECONDS.toNanos(100L);
        Set<UUID> active = new HashSet<>();
        for (ScreenGroup group : List.copyOf(ScreenGroupManager.groups())) {
            if (!group.dimension().equals(level.dimension())) continue;
            UUID id = group.groupId();
            active.add(id);
            int desired = ScreenPowerManager.isPowered(group)
                    ? ScreenContentManager.currentScreenLight(group) : 0;
            Sent previous = SENT.get(id);
            long since = previous == null ? Long.MAX_VALUE : now - previous.sentNanos;
            if (previous != null && previous.level == desired
                    && since < TimeUnit.SECONDS.toNanos(1L)) continue;
            if (previous != null && previous.level != desired
                    && since < TimeUnit.MILLISECONDS.toNanos(250L)) continue;
            ClientNetworkState.sendScreenLight(group, desired);
            SENT.put(id, new Sent(desired, now));
        }
        SENT.keySet().retainAll(active);
    }

    private record Sent(int level, long sentNanos) {}
}
