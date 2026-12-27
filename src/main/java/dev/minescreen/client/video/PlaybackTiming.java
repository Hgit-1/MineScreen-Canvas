package dev.minescreen.client.video;

final class PlaybackTiming {
    private long lateSinceMs = -1L;
    private long initialLagMs;

    /** Keep the screen aspect (including black bars), but let the GPU enlarge low-res sources. */
    static double nativeScale(int width, int height, int sourceWidth, int sourceHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 1.0D;
        return Math.min(1.0D, Math.max((double) sourceWidth / width, (double) sourceHeight / height));
    }

    /** Spend fewer pixels per frame before sacrificing cadence on a slow local pipe. */
    static double reducedScale(int width, int height, double scale, int sustainable, double fps) {
        double floor = Math.max(64.0D / Math.min(width, height), Math.sqrt(640.0 * 360 / width / height));
        double next = Math.max(floor, scale * Math.sqrt(0.85D * sustainable / fps));
        return next < scale * 0.95D ? next : scale;
    }

    /** Preserve film cadence instead of repeating every fourth frame of a 24 Hz source. */
    static double outputRate(double source, int limit) {
        if (!Double.isFinite(source) || source < 10 || source > 240) return limit;
        if (source <= limit) return source;
        double divided = source / Math.ceil(source / limit);
        return divided >= limit * 0.75D ? divided : limit;
    }

    static boolean present(long index, double fps, int budget) {
        return index == 0 || budget >= fps
                || (long) (index * (double) budget / fps) != (long) ((index - 1) * (double) budget / fps);
    }

    /** Only reduce pipe traffic for growing, sustained lag, not a slow seek or one game hitch. */
    int sustainableFps(int fps, long decodedMs, long lagMs) {
        if (lagMs < 100L || fps <= 5) {
            lateSinceMs = -1L;
            return fps;
        }
        if (lateSinceMs < 0L || lagMs < initialLagMs) {
            lateSinceMs = decodedMs;
            initialLagMs = lagMs;
        }
        long progress = decodedMs - lateSinceMs;
        long extra = lagMs - initialLagMs;
        if (progress < 300L || lagMs < 300L || extra < 100L) return fps;
        return Math.max(5, (int) (fps * 0.90D * progress / (progress + extra)));
    }

    /** Positive: wait for audio. A frame immediately after a loop boundary is not stale. */
    static long delayMs(long frameMs, long audioMs, long loopMs) {
        if (loopMs <= 0L) return frameMs - audioMs;
        long delta = frameMs % loopMs - audioMs % loopMs;
        if (delta > loopMs / 2) return delta - loopMs;
        if (delta < -loopMs / 2) return delta + loopMs;
        return delta;
    }
}
