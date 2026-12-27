package dev.minescreen.client.content;

import java.util.ArrayList;

import com.google.gson.annotations.SerializedName;
import dev.minescreen.network.ScreenAccess;

/** Independent content settings for a non-primary physical-tile region. */
public final class ScreenRegionProfile {
    public ScreenContentType contentType = ScreenContentType.IDLE;
    public String source = "";
    @SerializedName("video_source")
    public String videoSource = "";
    @SerializedName("web_source")
    public String webSource = "";
    @SerializedName("vnc_source")
    public String vncSource = "";
    public int resolutionPercent;
    public boolean loop = true;
    public boolean paused;
    public long positionMs;
    public float volume = 1.0F;
    public boolean vncReadOnly;
    public String mediaId = "";
    public ScreenAccess access = ScreenAccess.OWNER_ONLY;
    public java.util.List<String> webTabs = new ArrayList<>();
    public WebSplitLayout webSplitLayout = WebSplitLayout.SINGLE;

    public ScreenRegionProfile copy() {
        return fromProfile(toProfile());
    }

    public ClientScreenProfile toProfile() {
        ClientScreenProfile profile = new ClientScreenProfile();
        profile.contentType = contentType == null ? ScreenContentType.IDLE : contentType;
        profile.source = limit(source, 32_768);
        profile.videoSource = limit(videoSource, 32_768);
        profile.webSource = limit(webSource, 2_048);
        profile.vncSource = limit(vncSource, 2_048);
        profile.normalizeSources();
        profile.videoSource = limit(profile.videoSource, 32_768);
        profile.webSource = limit(profile.webSource, 2_048);
        profile.vncSource = limit(profile.vncSource, 2_048);
        profile.normalizeSources();
        profile.resolutionPercent = resolutionPercent <= 0 ? 0
                : Math.max(25, Math.min(100, resolutionPercent));
        profile.loop = loop;
        profile.paused = paused;
        profile.positionMs = Math.max(0L, positionMs);
        profile.volume = Float.isFinite(volume)
                ? Math.max(0.0F, Math.min(1.0F, volume)) : 1.0F;
        profile.vncReadOnly = vncReadOnly;
        profile.mediaId = limit(mediaId, 128);
        profile.access = access == null ? ScreenAccess.OWNER_ONLY : access;
        profile.webTabs = webTabs == null ? new ArrayList<>() : webTabs.stream()
                .filter(java.util.Objects::nonNull).map(value -> limit(value, 2_048))
                .filter(value -> !value.isBlank()).limit(16)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        profile.webSplitLayout = webSplitLayout == null ? WebSplitLayout.SINGLE : webSplitLayout;
        return profile;
    }

    public static ScreenRegionProfile fromProfile(ClientScreenProfile profile) {
        ScreenRegionProfile region = new ScreenRegionProfile();
        region.contentType = profile.contentType == null ? ScreenContentType.IDLE : profile.contentType;
        region.source = limit(profile.source, 32_768);
        region.videoSource = limit(profile.videoSource, 32_768);
        region.webSource = limit(profile.webSource, 2_048);
        region.vncSource = limit(profile.vncSource, 2_048);
        region.resolutionPercent = profile.resolutionPercent <= 0 ? 0
                : Math.max(25, Math.min(100, profile.resolutionPercent));
        region.loop = profile.loop;
        region.paused = profile.paused;
        region.positionMs = Math.max(0L, profile.positionMs);
        region.volume = Float.isFinite(profile.volume)
                ? Math.max(0.0F, Math.min(1.0F, profile.volume)) : 1.0F;
        region.vncReadOnly = profile.vncReadOnly;
        region.mediaId = limit(profile.mediaId, 128);
        region.access = profile.access == null ? ScreenAccess.OWNER_ONLY : profile.access;
        region.webTabs = profile.webTabs == null ? new ArrayList<>() : profile.webTabs.stream()
                .filter(java.util.Objects::nonNull).map(value -> limit(value, 2_048))
                .filter(value -> !value.isBlank()).limit(16)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        region.webSplitLayout = profile.webSplitLayout == null
                ? WebSplitLayout.SINGLE : profile.webSplitLayout;
        return region;
    }

    private static String limit(String value, int maximum) {
        if (value == null) return "";
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }
}
