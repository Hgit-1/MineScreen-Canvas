package dev.minescreen.client;

import java.nio.ByteBuffer;
import java.util.function.IntBinaryOperator;

/** Small light field sampled from the CPU image, composited against the black panel. */
public final class ScreenLightColors {
    private static final int COLS = 8;
    private static final int ROWS = 4;
    private static final int SIDE = 5;
    private final int[] rgb = new int[COLS * ROWS];
    private final int[] highlights = new int[COLS * ROWS * SIDE * SIDE];
    private long lastSample;

    public void reset() {
        // A paused seek may supply only a single frame. Never throttle or blend it with the old scene.
        lastSample = 0L;
        java.util.Arrays.fill(rgb, 0);
        java.util.Arrays.fill(highlights, 0);
    }

    public void update(int width, int height, IntBinaryOperator abgr, long now) {
        if (lastSample != 0 && now - lastSample < 75_000_000L) return;
        lastSample = now;
        sample(width, height, abgr);
    }

    /** CEF paints premultiplied BGRA. RGB is already the result over black; never multiply twice. */
    public void sampleBrowser(int width, int height, ByteBuffer bgra) {
        if (width <= 0 || height <= 0 || (long) width * height > bgra.limit() / 4) return;
        sample(width, height, (x, y) -> {
            int i = (y * width + x) * 4;
            if (bgra.get(i + 3) == 0) return 0;
            return 0xff000000 | (bgra.get(i) & 255) << 16 | (bgra.get(i + 1) & 255) << 8
                    | (bgra.get(i + 2) & 255);
        });
    }

    /** Sparse paint streams may never repaint a final black frame, so do not throttle them. */
    public void sample(int width, int height, IntBinaryOperator abgr) {
        for (int cell = 0; cell < rgb.length; cell++) {
            int r = 0, g = 0, b = 0;
            for (int y = 0; y < SIDE; y++) {
                int py = (2 * (cell / COLS * SIDE + y) + 1) * height / (2 * ROWS * SIDE);
                for (int x = 0; x < SIDE; x++) {
                    int px = (2 * (cell % COLS * SIDE + x) + 1) * width / (2 * COLS * SIDE);
                    int color = abgr.applyAsInt(px, py);
                    int red = color & 255, green = color >> 8 & 255, blue = color >> 16 & 255;
                    int alpha = color >>> 24;
                    if (alpha != 255) {
                        red = (red * alpha + 127) / 255;
                        green = (green * alpha + 127) / 255;
                        blue = (blue * alpha + 127) / 255;
                    }
                    r += red;
                    g += green;
                    b += blue;
                    int index = (cell / COLS * SIDE + y) * COLS * SIDE + cell % COLS * SIDE + x;
                    int bright = Math.max(0, Math.max(red, Math.max(green, blue)) - 160);
                    highlights[index] = (red * bright / 95) << 16 | (green * bright / 95) << 8 | blue * bright / 95;
                }
            }
            int count = SIDE * SIDE;
            // Dark cuts and paused black frames must extinguish immediately; do not blend old light.
            rgb[cell] = r / count << 16 | g / count << 8 | b / count;
        }
    }

    /** Perceptual luma mapped to vanilla 0..15 block light. Pure blue is dimmer than red/white. */
    public int level() {
        double linear = 0.0D;
        for (int color : rgb) {
            linear += 0.2126D * linear(color >> 16 & 255)
                    + 0.7152D * linear(color >> 8 & 255) + 0.0722D * linear(color & 255);
        }
        linear /= rgb.length;
        if (linear < 0.004D) return 0;
        return Math.clamp((int) Math.round(15.0D * Math.pow(linear, 1.0D / 2.2D)), 0, 15);
    }

    private static double linear(int channel) {
        double value = channel / 255.0D;
        return value <= 0.04045D ? value / 12.92D : Math.pow((value + 0.055D) / 1.055D, 2.4D);
    }

    public int at(float u, float v) {
        int col = Math.clamp((int) (u * COLS), 0, COLS - 1);
        int row = Math.clamp((int) (v * ROWS), 0, ROWS - 1);
        return rgb[col + row * COLS];
    }

    /** Gather a small soft halo around bright parts of the image, including internal edges. */
    int bloom(float u, float v) {
        int cx = (int) (u * COLS * SIDE), cy = (int) (v * ROWS * SIDE);
        int r = 0, g = 0, b = 0;
        for (int y = Math.max(0, cy - 2); y < Math.min(ROWS * SIDE, cy + 2); y++) {
            for (int x = Math.max(0, cx - 2); x < Math.min(COLS * SIDE, cx + 2); x++) {
                int color = highlights[y * COLS * SIDE + x];
                r += color >> 16;
                g += color >> 8 & 255;
                b += color & 255;
            }
        }
        return r / 16 << 16 | g / 16 << 8 | b / 16;
    }

    static int glow(int color) {
        int peak = Math.max(color >> 16, Math.max(color >> 8 & 255, color & 255));
        return Math.max(0, peak - 75) * 54 / 180;
    }
}
