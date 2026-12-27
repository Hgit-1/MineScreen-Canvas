package dev.minescreen.client.content;

import dev.minescreen.MineScreenConfig;
import dev.minescreen.MineScreenClientConfig;
import dev.minescreen.ScreenGroup;
import dev.minescreen.client.compat.CompatibilityManager;
import dev.minescreen.client.compat.PlatformFingerprint;

/** Resolves a per-profile render viewport without changing the physical joined-screen geometry. */
public final class ScreenResolution {
    private ScreenResolution() {
    }

    public static int percent(ScreenGroup group, ClientScreenProfile profile) {
        return percent(group.canvasWidth(), group.canvasHeight(), profile.contentType,
                profile.resolutionPercent, MineScreenConfig.DEFAULT_RESOLUTION_PERCENT.get());
    }

    static int percent(int width, int height, ScreenContentType type, int selected, int configured) {
        int percent = Math.clamp(selected > 0 ? selected : configured, 25, 100);
        // Chromium paints the whole viewport and FFmpeg pipes an entire RGBA canvas per frame.
        // Limit automatic viewports to roughly Full HD, never an explicit per-screen choice.
        if (selected <= 0 && (type == ScreenContentType.WEB || type == ScreenContentType.VIDEO)) {
            while (percent > 25 && (long) width * height * percent * percent > 1920L * 1080 * 10000) {
                percent = percent > 75 ? 75 : percent > 50 ? 50 : percent > 33 ? 33 : 25;
            }
        }
        return percent;
    }

    public static int[] dimensions(ScreenGroup group, ClientScreenProfile profile) {
        double scale = percent(group, profile) / 100.0D;
        int width = Math.max(64, (int) Math.round(group.canvasWidth() * scale));
        int height = Math.max(64, (int) Math.round(group.canvasHeight() * scale));
        PlatformFingerprint.OsFamily os = CompatibilityManager.platform().os();
        if ((os == PlatformFingerprint.OsFamily.ANDROID
                || os == PlatformFingerprint.OsFamily.HARMONY)
                && width > MineScreenClientConfig.ANDROID_VIDEO_MAX_WIDTH.get()) {
            double mobileScale = MineScreenClientConfig.ANDROID_VIDEO_MAX_WIDTH.get()
                    / (double) width;
            width = MineScreenClientConfig.ANDROID_VIDEO_MAX_WIDTH.get();
            height = Math.max(64, (int) Math.round(height * mobileScale));
        }
        return new int[] {width, height};
    }
}
