package dev.minescreen.client;

/** Exact destination rectangle shared by the textured quad and its input transform. */
record PreviewArea(int left, int top, int width, int height) {
    static PreviewArea fit(int x, int y, int width, int height, int sourceWidth, int sourceHeight) {
        int w = Math.max(1, sourceWidth);
        int h = Math.max(1, sourceHeight);
        double scale = Math.min(width / (double) w, height / (double) h);
        int drawWidth = Math.max(1, (int) Math.round(w * scale));
        int drawHeight = Math.max(1, (int) Math.round(h * scale));
        return new PreviewArea(x + (width - drawWidth) / 2, y + (height - drawHeight) / 2,
                drawWidth, drawHeight);
    }

    boolean contains(double x, double y) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    static double fraction(double x, int start, int length) {
        return Math.clamp((x - start) / Math.max(1, length), 0.0, 1.0);
    }

    static int pixel(double coordinate, int start, int length, int extent) {
        return Math.min(Math.max(0, extent - 1), (int) (fraction(coordinate, start, length)
                * Math.max(0, extent)));
    }
}
