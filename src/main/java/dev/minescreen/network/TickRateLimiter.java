package dev.minescreen.network;

import java.util.HashMap;
import java.util.Map;

/** Fixed-window limiter driven by a monotonic game-tick clock. */
public final class TickRateLimiter<K> {
    private final int maximum;
    private final long windowTicks;
    private final Map<K, Window> windows = new HashMap<>();

    public TickRateLimiter(int maximum, long windowTicks) {
        if (maximum < 1 || windowTicks < 1L) {
            throw new IllegalArgumentException("Rate limit must be positive");
        }
        this.maximum = maximum;
        this.windowTicks = windowTicks;
    }

    public synchronized boolean allow(K key, long now) {
        if (key == null) return false;
        Window window = windows.computeIfAbsent(key, ignored -> new Window(now));
        if (now < window.started || now - window.started >= windowTicks) {
            window.started = now;
            window.count = 0;
        }
        if (window.count >= maximum) return false;
        window.count++;
        return true;
    }

    public synchronized void remove(K key) {
        windows.remove(key);
    }

    public synchronized int trackedKeys() {
        return windows.size();
    }

    public synchronized void clear() {
        windows.clear();
    }

    private final class Window {
        private long started;
        private int count;

        private Window(long started) {
            this.started = started;
        }
    }
}
