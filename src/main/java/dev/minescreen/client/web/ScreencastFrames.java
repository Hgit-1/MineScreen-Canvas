package dev.minescreen.client.web;

import java.util.concurrent.atomic.AtomicReference;

/** A CDP screencast emits changes, not a fixed 60 Hz stream. Pace consumption, not frame numbers. */
final class ScreencastFrames {
    private final AtomicReference<String> pending = new AtomicReference<>();
    private long nextNanos;

    void offer(String jpeg) {
        pending.set(jpeg);
    }

    String poll(long now, int maxFps) {
        if (nextNanos != 0 && now < nextNanos) return null;
        String jpeg = pending.getAndSet(null);
        if (jpeg != null) {
            long interval = 1_000_000_000L / maxFps;
            // Preserve cadence across render jitter without banking credits on static pages.
            nextNanos = (nextNanos == 0 || now - nextNanos >= interval ? now : nextNanos) + interval;
        }
        return jpeg;
    }

    void reset() {
        pending.set(null);
        nextNanos = 0;
    }
}
