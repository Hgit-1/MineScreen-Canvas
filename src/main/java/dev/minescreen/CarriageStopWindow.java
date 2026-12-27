package dev.minescreen;

/** Selects a contiguous section of one leg before the carriage packet is truncated. */
public final class CarriageStopWindow {
    public static final int LIMIT = 32;

    private CarriageStopWindow() {}

    public static int first(int length, int active) {
        int history = (LIMIT - 1) / 2;
        return Math.clamp(active - history, 0, Math.max(0, length - LIMIT));
    }

    public static int skipBudget(int scheduledStops) {
        return Math.max(0, LIMIT - scheduledStops);
    }
}
