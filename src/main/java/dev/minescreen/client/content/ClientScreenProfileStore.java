package dev.minescreen.client.content;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.mojang.logging.LogUtils;

import dev.minescreen.util.AtomicFileIO;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

/**
 * Client-local profile persistence. Multiplayer payloads may separately publish the active WEB/VNC
 * endpoint or VIDEO media id, but never this file, local media paths, or credentials.
 */
public final class ClientScreenProfileStore {
    private static final int MAX_PROFILES = 4_096;
    private static final long MAX_PROFILE_FILE_BYTES = 32L * 1_024L * 1_024L;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final java.lang.reflect.Type LIST_TYPE = new TypeToken<List<SerializedProfile>>() {
    }.getType();
    private static final java.lang.reflect.Type LEGACY_TYPE =
            new TypeToken<Map<String, ClientScreenProfile>>() {
            }.getType();

    private ClientScreenProfileStore() {
    }

    public static Map<UUID, ClientScreenProfile> load() {
        Path path = path();
        AtomicFileIO.restrictToOwner(path);
        AtomicFileIO.restrictToOwner(AtomicFileIO.backup(path));
        AtomicFileIO.restrictToOwner(legacyPath());
        for (Path source : List.of(path, AtomicFileIO.backup(path), legacyPath())) {
            if (!Files.isRegularFile(source, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
            try {
                Map<UUID, ClientScreenProfile> result = read(source);
                if (!source.equals(path)) {
                    LOGGER.warn("Recovered MineScreen screen profiles from {}", source);
                    save(result, !source.equals(AtomicFileIO.backup(path)));
                }
                return result;
            } catch (IOException | RuntimeException exception) {
                LOGGER.warn("Unable to read MineScreen screen profiles from {}", source,
                        exception);
            }
        }
        return new HashMap<>();
    }

    public static void save(Map<UUID, ClientScreenProfile> profiles) {
        save(profiles, true);
    }

    private static void save(Map<UUID, ClientScreenProfile> profiles, boolean keepBackup) {
        Path path = path();
        try {
            Files.createDirectories(path.getParent());
            List<SerializedProfile> serialized = new ArrayList<>();
            profiles.entrySet().stream().filter(entry -> entry.getKey() != null
                            && entry.getValue() != null)
                    .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
                    .limit(MAX_PROFILES)
                    .forEach(entry -> serialized.add(new SerializedProfile(entry.getKey(),
                            entry.getValue())));
            byte[] document = GSON.toJson(serialized, LIST_TYPE)
                    .getBytes(StandardCharsets.UTF_8);
            if (document.length > MAX_PROFILE_FILE_BYTES) {
                throw new IOException("Screen profile document exceeds 32 MiB");
            }
            AtomicFileIO.writeBytes(path, document, keepBackup, true);
        } catch (IOException exception) {
            LOGGER.error("Unable to save MineScreen screen profiles to {}", path, exception);
        }
    }

    private static Map<UUID, ClientScreenProfile> read(Path source) throws IOException {
        if (Files.size(source) > MAX_PROFILE_FILE_BYTES) {
            throw new IOException("Screen profile document exceeds 32 MiB");
        }
        try (Reader reader = Files.newBufferedReader(source)) {
            JsonElement root = JsonParser.parseReader(reader);
            Map<UUID, ClientScreenProfile> result = new HashMap<>();
            if (root.isJsonArray()) {
                List<SerializedProfile> values = GSON.fromJson(root, LIST_TYPE);
                if (values != null) {
                    for (SerializedProfile value : values) {
                        if (result.size() >= MAX_PROFILES) break;
                        if (value == null || value.groupId == null) continue;
                        try {
                            result.put(UUID.fromString(value.groupId), value.toProfile());
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                }
                if (values != null && !values.isEmpty() && result.isEmpty()) {
                    throw new IOException("Profile array contains no valid screen ids");
                }
                return result;
            }
            if (!root.isJsonObject()) throw new IOException("Unsupported profile JSON root");
            // Stage 2 development snapshots used a UUID-keyed object.
            Map<String, ClientScreenProfile> legacy = GSON.fromJson(root, LEGACY_TYPE);
            if (legacy != null) {
                for (Map.Entry<String, ClientScreenProfile> entry : legacy.entrySet()) {
                    if (result.size() >= MAX_PROFILES) break;
                    try {
                        UUID groupId = UUID.fromString(entry.getKey());
                        ClientScreenProfile value = entry.getValue() == null
                                ? new ClientScreenProfile() : entry.getValue();
                        result.put(groupId, new SerializedProfile(groupId, value).toProfile());
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            if (legacy != null && !legacy.isEmpty() && result.isEmpty()) {
                throw new IOException("Profile object contains no valid screen ids");
            }
            return result;
        }
    }

    private static Path path() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/minescreen-screens.json");
    }

    private static Path legacyPath() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/webdisplays-screens.json");
    }

    private static final class SerializedProfile {
        @SerializedName("group_id")
        String groupId;
        @SerializedName("content_type")
        String contentType = "IDLE";
        String source = "";
        @SerializedName("video_source")
        String videoSource = "";
        @SerializedName("web_source")
        String webSource = "";
        @SerializedName("vnc_source")
        String vncSource = "";
        @SerializedName("resolution_percent")
        int resolutionPercent;
        boolean loop = true;
        boolean paused;
        @SerializedName("position_ms")
        long positionMs;
        float volume = 1.0F;
        @SerializedName("vnc_read_only")
        boolean vncReadOnly;
        @SerializedName("vnc_fps")
        int vncFps;
        @SerializedName("media_id")
        String mediaId = "";
        String access = "OWNER_ONLY";
        @SerializedName("disabled_tiles")
        List<Long> disabledTiles = new ArrayList<>();
        @SerializedName("web_tabs")
        List<String> webTabs = new ArrayList<>();
        @SerializedName("web_split_layout")
        String webSplitLayout = "SINGLE";
        @SerializedName("host_surface_layout")
        String hostSurfaceLayout = "FREE";
        @SerializedName("host_surface_order")
        List<String> hostSurfaceOrder = new ArrayList<>();
        @SerializedName("host_surface_positions")
        Map<String, HostSurfacePlacement> hostSurfacePositions = new HashMap<>();
        @SerializedName("host_surface_rotations")
        Map<String, Integer> hostSurfaceRotations = new HashMap<>();
        @SerializedName("content_regions")
        Map<String, ScreenRegionProfile> regions = new HashMap<>();
        @SerializedName("tile_regions")
        Map<String, Integer> tileRegions = new HashMap<>();

        SerializedProfile() {
        }

        SerializedProfile(UUID groupId, ClientScreenProfile profile) {
            this.groupId = groupId.toString();
            this.contentType = (profile.contentType == null ? ScreenContentType.IDLE : profile.contentType).name();
            this.source = limit(profile.source, 32_768);
            this.videoSource = limit(profile.videoSource, 32_768);
            this.webSource = limit(profile.webSource, 2_048);
            this.vncSource = limit(profile.vncSource, 2_048);
            this.resolutionPercent = profile.resolutionPercent;
            this.loop = profile.loop;
            this.paused = profile.paused;
            this.positionMs = profile.positionMs;
            this.volume = profile.volume;
            this.vncReadOnly = profile.vncReadOnly;
            this.vncFps = profile.vncFps;
            this.mediaId = limit(profile.mediaId, 128);
            this.access = profile.access == null ? "OWNER_ONLY" : profile.access.name();
            this.disabledTiles = profile.disabledTiles == null ? new ArrayList<>()
                    : profile.disabledTiles.stream().filter(java.util.Objects::nonNull)
                            .limit(16_384).toList();
            this.webTabs = profile.webTabs == null ? new ArrayList<>()
                    : profile.webTabs.stream().filter(java.util.Objects::nonNull)
                            .map(value -> limit(value, 2_048)).filter(value -> !value.isBlank())
                            .limit(16).toList();
            this.webSplitLayout = (profile.webSplitLayout == null
                    ? WebSplitLayout.SINGLE : profile.webSplitLayout).name();
            this.hostSurfaceLayout = (profile.hostSurfaceLayout == null
                    ? HostSurfaceLayout.FREE : profile.hostSurfaceLayout).name();
            this.hostSurfaceOrder = profile.hostSurfaceOrder == null ? new ArrayList<>()
                    : profile.hostSurfaceOrder.stream().filter(java.util.Objects::nonNull)
                            .limit(64).toList();
            this.hostSurfacePositions = new HashMap<>();
            if (profile.hostSurfacePositions != null) {
                profile.hostSurfacePositions.entrySet().stream()
                        .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                        .limit(64).forEach(entry -> this.hostSurfacePositions.put(
                                entry.getKey(), entry.getValue()));
            }
            this.hostSurfaceRotations = new HashMap<>();
            if (profile.hostSurfaceRotations != null) {
                profile.hostSurfaceRotations.entrySet().stream()
                        .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                        .limit(64).forEach(entry -> this.hostSurfaceRotations.put(
                                entry.getKey(), ScreenRotation.normalize(entry.getValue())));
            }
            if (profile.regions != null) {
                profile.regions.forEach((id, region) -> {
                    if (id != null && id > 0 && id < ScreenRegionLayout.MAX_REGIONS
                            && region != null) {
                        regions.put(Integer.toString(id), region.copy());
                    }
                });
            }
            if (profile.tileRegions != null) {
                profile.tileRegions.forEach((pos, id) -> {
                    if (pos != null && id != null && id > 0
                            && id < ScreenRegionLayout.MAX_REGIONS) {
                        tileRegions.put(Long.toString(pos), id);
                    }
                });
            }
        }

        ClientScreenProfile toProfile() {
            ClientScreenProfile profile = new ClientScreenProfile();
            profile.contentType = ScreenContentType.fromSerialized(contentType);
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
            profile.vncFps = vncFps <= 0 ? 0 : Math.max(1, Math.min(60, vncFps));
            profile.mediaId = limit(mediaId, 128);
            profile.access = dev.minescreen.network.ScreenAccess.safeValueOf(access);
            profile.disabledTiles = disabledTiles == null ? new java.util.HashSet<>()
                    : disabledTiles.stream().filter(java.util.Objects::nonNull).limit(16_384)
                            .collect(java.util.stream.Collectors.toCollection(
                                    java.util.HashSet::new));
            profile.webTabs = webTabs == null ? new ArrayList<>()
                    : webTabs.stream().filter(java.util.Objects::nonNull)
                            .map(value -> limit(value, 2_048)).filter(value -> !value.isBlank())
                            .limit(16).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            profile.webSplitLayout = WebSplitLayout.safeValueOf(webSplitLayout);
            profile.hostSurfaceLayout = HostSurfaceLayout.safeValueOf(hostSurfaceLayout);
            profile.hostSurfaceOrder = hostSurfaceOrder == null ? new ArrayList<>()
                    : hostSurfaceOrder.stream().filter(java.util.Objects::nonNull)
                            .filter(value -> {
                                try {
                                    UUID.fromString(value);
                                    return true;
                                } catch (IllegalArgumentException exception) {
                                    return false;
                                }
                            }).distinct().limit(64)
                            .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            profile.hostSurfacePositions = new HashMap<>();
            if (hostSurfacePositions != null) {
                hostSurfacePositions.forEach((key, placement) -> {
                    try {
                        UUID.fromString(key);
                        if (placement != null && profile.hostSurfacePositions.size() < 64) {
                            profile.hostSurfacePositions.put(key,
                                    new HostSurfacePlacement(placement.x(), placement.y()));
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                });
            }
            profile.hostSurfaceRotations = new HashMap<>();
            if (hostSurfaceRotations != null) {
                hostSurfaceRotations.forEach((key, turns) -> {
                    try {
                        UUID.fromString(key);
                        if (turns != null && profile.hostSurfaceRotations.size() < 64) {
                            profile.hostSurfaceRotations.put(key, ScreenRotation.normalize(turns));
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                });
            }
            profile.regions = new HashMap<>();
            if (regions != null) {
                regions.forEach((key, value) -> {
                    try {
                        int id = Integer.parseInt(key);
                        if (id > 0 && id < ScreenRegionLayout.MAX_REGIONS && value != null) {
                            profile.regions.put(id,
                                    ScreenRegionProfile.fromProfile(value.toProfile()));
                        }
                    } catch (NumberFormatException ignored) {
                    }
                });
            }
            profile.tileRegions = new HashMap<>();
            if (tileRegions != null) {
                tileRegions.forEach((key, value) -> {
                    try {
                        if (value != null && value > 0
                                && value < ScreenRegionLayout.MAX_REGIONS
                                && profile.tileRegions.size() < 16_384) {
                            profile.tileRegions.put(Long.parseLong(key), value);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                });
            }
            return profile;
        }

        private static String limit(String value, int maximum) {
            if (value == null) return "";
            return value.length() <= maximum ? value : value.substring(0, maximum);
        }
    }
}
