package dev.minescreen.client.web;

/** Minimal allocation-free JPEG dimension validation performed before ImageIO decoding. */
final class JpegHeaderPolicy {
    private JpegHeaderPolicy() {
    }

    static Dimensions inspect(byte[] jpeg, int maximumDimension, long maximumPixels) {
        if (jpeg == null || jpeg.length < 11 || maximumDimension < 1 || maximumPixels < 1L
                || unsigned(jpeg[0]) != 0xFF || unsigned(jpeg[1]) != 0xD8) {
            return null;
        }
        int offset = 2;
        while (offset + 1 < jpeg.length) {
            while (offset < jpeg.length && unsigned(jpeg[offset]) != 0xFF) offset++;
            while (offset < jpeg.length && unsigned(jpeg[offset]) == 0xFF) offset++;
            if (offset >= jpeg.length) return null;
            int marker = unsigned(jpeg[offset++]);
            if (marker == 0xD9 || marker == 0xDA) return null;
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD8)) continue;
            if (offset + 1 >= jpeg.length) return null;
            int length = unsigned(jpeg[offset]) << 8 | unsigned(jpeg[offset + 1]);
            if (length < 2 || offset + length > jpeg.length) return null;
            if (isStartOfFrame(marker)) {
                // MineScreen's encoder emits baseline 8-bit JPEG. Bounding the component count
                // and sampling factors prevents tiny headers from requesting disproportionate
                // decoder allocations before ImageIO sees the stream.
                if (marker != 0xC0 || length < 11 || unsigned(jpeg[offset + 2]) != 8) return null;
                int height = unsigned(jpeg[offset + 3]) << 8 | unsigned(jpeg[offset + 4]);
                int width = unsigned(jpeg[offset + 5]) << 8 | unsigned(jpeg[offset + 6]);
                int components = unsigned(jpeg[offset + 7]);
                if (components < 1 || components > 4 || length != 8 + components * 3) return null;
                for (int index = 0; index < components; index++) {
                    int sampling = unsigned(jpeg[offset + 9 + index * 3]);
                    int horizontal = sampling >>> 4;
                    int vertical = sampling & 0x0F;
                    int table = unsigned(jpeg[offset + 10 + index * 3]);
                    if (horizontal < 1 || horizontal > 4 || vertical < 1 || vertical > 4
                            || table > 3) return null;
                }
                long pixels = (long) width * height;
                return width >= 1 && height >= 1 && width <= maximumDimension
                        && height <= maximumDimension && pixels <= maximumPixels
                        ? new Dimensions(width, height) : null;
            }
            offset += length;
        }
        return null;
    }

    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF
                && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    private static int unsigned(byte value) {
        return value & 0xFF;
    }

    record Dimensions(int width, int height) {
    }
}
