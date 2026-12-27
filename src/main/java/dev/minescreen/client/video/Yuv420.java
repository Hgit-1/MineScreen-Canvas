package dev.minescreen.client.video;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** FFmpeg limited-range BT.601 planar input. NativeImage expects R,G,B,A bytes. */
final class Yuv420 {
    private Yuv420() {}

    static int size(int width, int height) {
        return Math.addExact(Math.multiplyExact(width, height),
                Math.multiplyExact(2, Math.multiplyExact((width + 1) / 2, (height + 1) / 2)));
    }

    static void toRgba(ByteBuffer planes, ByteBuffer rgba, int width, int height) {
        int pixels = Math.multiplyExact(width, height);
        if (planes.remaining() != size(width, height) || rgba.remaining() != Math.multiplyExact(pixels, 4)) {
            throw new IllegalArgumentException("Unexpected YUV or RGBA frame size");
        }
        int stride = (width + 1) / 2;
        int start = planes.position();
        int u = start + pixels;
        int v = u + stride * ((height + 1) / 2);
        rgba.order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < height; row++) {
            int chroma = (row / 2) * stride;
            int end = (row + 1) * width;
            for (int i = row * width; i < end; i += 2, chroma++) {
                int cb = (planes.get(u + chroma) & 255) - 128;
                int cr = (planes.get(v + chroma) & 255) - 128;
                int r = 409 * cr + 128;
                int g = -100 * cb - 208 * cr + 128;
                int b = 516 * cb + 128;
                rgba.putInt(pixel(planes.get(start + i), r, g, b));
                if (i + 1 < end) rgba.putInt(pixel(planes.get(start + i + 1), r, g, b));
            }
        }
    }

    private static int pixel(byte luma, int r, int g, int b) {
        int y = 298 * ((luma & 255) - 16);
        return 0xFF000000 | clamp(y + r) | (clamp(y + g) << 8) | (clamp(y + b) << 16);
    }

    private static int clamp(int value) {
        return Math.min(255, Math.max(0, value >> 8));
    }
}
