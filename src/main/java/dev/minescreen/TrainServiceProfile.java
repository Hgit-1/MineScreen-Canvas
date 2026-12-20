package dev.minescreen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * Per-train passenger service metadata persisted on the server and synced to clients.
 *
 * <p>Keyed by Create's {@code Train.id} so every platform PID, concourse board, wayfinding
 * display, and onboard cabin screen automatically reflects the train's line name, color,
 * stopping pattern, turnaround apices, manual stop/skip chain, and custom attributes.</p>
 */
public record TrainServiceProfile(
        String lineName,
        int lineColor,
        StoppingPattern stoppingPattern,
        List<String> turnaroundStations,
        String trainModel,
        Map<String, String> customAttributes,
        boolean circuitRoute,
        List<RouteStopEntry> manualRouteChain,
        Map<String, String> terminusLineNames) {

    public static final int MAX_LINE_NAME_LENGTH = 96;
    public static final int MAX_MODEL_LENGTH = 96;
    public static final int MAX_STATION_LENGTH = 128;
    public static final int MAX_TURNAROUNDS = 16;
    public static final int MAX_ATTRIBUTES = 16;
    public static final int MAX_ATTR_KEY_LENGTH = 48;
    public static final int MAX_ATTR_VALUE_LENGTH = 128;
    public static final int MAX_ROUTE_CHAIN = 48;
    public static final int MAX_TERMINUS_NAMES = 16;

    private static final java.util.regex.Pattern PLATFORM_SUFFIX_PATTERN =
            java.util.regex.Pattern.compile(
                    "(?iu)^(.+?)(?:[\\s_-]+(?:platform|plat|p|站台)\\s*([0-9]{1,2}[a-z]?)"
                            + "|[\\s]+([0-9]{1,2})\\s*站台"
                            + "|[_-]([0-9]{1,2}[a-z]?))$");

    public static final TrainServiceProfile EMPTY = new TrainServiceProfile(
            "", 0, StoppingPattern.AUTO, List.of(), "", Map.of(), false, List.of(), Map.of());

    public TrainServiceProfile(
            String lineName,
            int lineColor,
            StoppingPattern stoppingPattern,
            List<String> turnaroundStations,
            String trainModel,
            Map<String, String> customAttributes,
            boolean circuitRoute,
            List<RouteStopEntry> manualRouteChain) {
        this(lineName, lineColor, stoppingPattern, turnaroundStations, trainModel,
                customAttributes, circuitRoute, manualRouteChain, Map.of());
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, TrainServiceProfile> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> value.writeToBuf(buf),
                    TrainServiceProfile::readFromBuf);

    public TrainServiceProfile {
        lineName = sanitize(lineName, MAX_LINE_NAME_LENGTH);
        if (lineColor != 0) {
            lineColor = 0xFF000000 | (lineColor & 0x00FFFFFF);
        }
        stoppingPattern = stoppingPattern == null ? StoppingPattern.AUTO : stoppingPattern;

        List<String> cleanTurnarounds = new ArrayList<>();
        if (turnaroundStations != null) {
            for (String station : turnaroundStations) {
                String clean = sanitize(station, MAX_STATION_LENGTH);
                if (!clean.isBlank() && cleanTurnarounds.size() < MAX_TURNAROUNDS
                        && cleanTurnarounds.stream().noneMatch(s -> s.equalsIgnoreCase(clean))) {
                    cleanTurnarounds.add(clean);
                }
            }
        }
        turnaroundStations = List.copyOf(cleanTurnarounds);

        trainModel = sanitize(trainModel, MAX_MODEL_LENGTH);

        Map<String, String> cleanAttrs = new LinkedHashMap<>();
        if (customAttributes != null) {
            for (Map.Entry<String, String> entry : customAttributes.entrySet()) {
                if (cleanAttrs.size() >= MAX_ATTRIBUTES) break;
                String key = sanitize(entry.getKey(), MAX_ATTR_KEY_LENGTH);
                if (key.isBlank()) continue;
                String val = sanitize(entry.getValue(), MAX_ATTR_VALUE_LENGTH);
                cleanAttrs.put(key, val);
            }
        }
        customAttributes = Collections.unmodifiableMap(cleanAttrs);

        List<RouteStopEntry> cleanChain = new ArrayList<>();
        if (manualRouteChain != null) {
            for (RouteStopEntry entry : manualRouteChain) {
                if (entry == null || entry.stationName().isBlank()) continue;
                if (cleanChain.size() >= MAX_ROUTE_CHAIN) break;
                cleanChain.add(entry);
            }
        }
        manualRouteChain = List.copyOf(cleanChain);

        Map<String, String> cleanTermini = new LinkedHashMap<>();
        if (terminusLineNames != null) {
            for (Map.Entry<String, String> entry : terminusLineNames.entrySet()) {
                if (cleanTermini.size() >= MAX_TERMINUS_NAMES) break;
                String station = sanitize(entry.getKey(), MAX_STATION_LENGTH);
                String name = sanitize(entry.getValue(), MAX_LINE_NAME_LENGTH);
                if (!station.isBlank() && !name.isBlank()) {
                    cleanTermini.put(station, name);
                }
            }
        }
        terminusLineNames = Collections.unmodifiableMap(cleanTermini);
    }

    public boolean isEmpty() {
        return lineName.isBlank()
                && lineColor == 0
                && stoppingPattern == StoppingPattern.AUTO
                && turnaroundStations.isEmpty()
                && trainModel.isBlank()
                && customAttributes.isEmpty()
                && !circuitRoute
                && manualRouteChain.isEmpty()
                && terminusLineNames.isEmpty();
    }

    /**
     * Resolves the line name for a given destination terminus.
     *
     * <p>Circuit routes always use the single main {@link #lineName()}. Out-and-back routes
     * first look up an exact (case-insensitive) match in {@link #terminusLineNames()}, then a
     * base-station match (ignoring platform suffixes such as {@code _1} / {@code _2}), and
     * finally fall back to {@link #lineName()}.</p>
     */
    public String lineNameForDestination(String destination) {
        if (circuitRoute || destination == null || destination.isBlank()
                || terminusLineNames.isEmpty()) {
            return lineName;
        }
        String trimmed = destination.trim();
        for (Map.Entry<String, String> entry : terminusLineNames.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(trimmed) && !entry.getValue().isBlank()) {
                return entry.getValue();
            }
        }
        String destBase = baseStationName(trimmed);
        if (!destBase.isBlank()) {
            for (Map.Entry<String, String> entry : terminusLineNames.entrySet()) {
                if (baseStationName(entry.getKey()).equalsIgnoreCase(destBase)
                        && !entry.getValue().isBlank()) {
                    return entry.getValue();
                }
            }
        }
        return lineName;
    }

    private static String baseStationName(String stationName) {
        if (stationName == null || stationName.isBlank()) return "";
        String stripped = stationName.replaceAll(
                "(?iu)\\s*(上行|下行|上り|下り|upbound|downbound)\\s*", "")
                .replace("[", "").replace("]", "")
                .replace("【", "").replace("】", "").trim();
        java.util.regex.Matcher m = PLATFORM_SUFFIX_PATTERN.matcher(stripped);
        if (m.matches()) {
            String base = m.group(1).trim();
            if (!base.isBlank()) return base;
        }
        return stripped;
    }

    public boolean hasLineColor() {
        return lineColor != 0;
    }

    public String stoppingPatternLabel(boolean compact) {
        return switch (stoppingPattern) {
            case ALL_STATIONS -> compact ? "All stations" : "Stops all stations";
            case LIMITED_EXPRESS -> "Limited express";
            case EXPRESS -> "Express";
            case AUTO, CUSTOM -> "";
        };
    }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        if (!lineName.isBlank()) tag.putString("line_name", lineName);
        if (lineColor != 0) tag.putInt("line_color", lineColor);
        if (stoppingPattern != StoppingPattern.AUTO) {
            tag.putString("stopping_pattern", stoppingPattern.name());
        }
        if (!turnaroundStations.isEmpty()) {
            ListTag list = new ListTag();
            for (String station : turnaroundStations) {
                list.add(StringTag.valueOf(station));
            }
            tag.put("turnaround_stations", list);
        }
        if (!trainModel.isBlank()) tag.putString("train_model", trainModel);
        if (!customAttributes.isEmpty()) {
            CompoundTag attrs = new CompoundTag();
            for (Map.Entry<String, String> entry : customAttributes.entrySet()) {
                attrs.putString(entry.getKey(), entry.getValue());
            }
            tag.put("custom_attributes", attrs);
        }
        if (circuitRoute) tag.putBoolean("circuit_route", true);
        if (!manualRouteChain.isEmpty()) {
            ListTag chain = new ListTag();
            for (RouteStopEntry entry : manualRouteChain) {
                CompoundTag item = new CompoundTag();
                item.putString("station", entry.stationName());
                if (entry.skipped()) item.putBoolean("skipped", true);
                chain.add(item);
            }
            tag.put("manual_route_chain", chain);
        }
        if (!terminusLineNames.isEmpty()) {
            CompoundTag termini = new CompoundTag();
            for (Map.Entry<String, String> entry : terminusLineNames.entrySet()) {
                termini.putString(entry.getKey(), entry.getValue());
            }
            tag.put("terminus_line_names", termini);
        }
        return tag;
    }

    public static TrainServiceProfile fromNbt(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return EMPTY;
        String lineName = tag.getString("line_name");
        int lineColor = tag.getInt("line_color");
        StoppingPattern pattern = StoppingPattern.byName(tag.getString("stopping_pattern"));
        List<String> turnarounds = new ArrayList<>();
        ListTag turnaroundList = tag.getList("turnaround_stations", Tag.TAG_STRING);
        for (int i = 0; i < turnaroundList.size(); i++) {
            turnarounds.add(turnaroundList.getString(i));
        }
        String trainModel = tag.getString("train_model");
        Map<String, String> attrs = new LinkedHashMap<>();
        if (tag.contains("custom_attributes", Tag.TAG_COMPOUND)) {
            CompoundTag attrTag = tag.getCompound("custom_attributes");
            for (String key : attrTag.getAllKeys()) {
                attrs.put(key, attrTag.getString(key));
            }
        }
        boolean circuit = tag.getBoolean("circuit_route");
        List<RouteStopEntry> chain = new ArrayList<>();
        ListTag chainList = tag.getList("manual_route_chain", Tag.TAG_COMPOUND);
        for (int i = 0; i < chainList.size(); i++) {
            CompoundTag item = chainList.getCompound(i);
            String st = item.getString("station");
            if (!st.isBlank()) {
                chain.add(new RouteStopEntry(st, item.getBoolean("skipped")));
            }
        }
        Map<String, String> termini = new LinkedHashMap<>();
        if (tag.contains("terminus_line_names", Tag.TAG_COMPOUND)) {
            CompoundTag tTag = tag.getCompound("terminus_line_names");
            for (String key : tTag.getAllKeys()) {
                termini.put(key, tTag.getString(key));
            }
        }
        return new TrainServiceProfile(lineName, lineColor, pattern, turnarounds, trainModel,
                attrs, circuit, chain, termini);
    }

    public void writeToBuf(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(lineName, MAX_LINE_NAME_LENGTH);
        buf.writeInt(lineColor);
        buf.writeUtf(stoppingPattern.name(), 32);
        buf.writeVarInt(turnaroundStations.size());
        for (String station : turnaroundStations) {
            buf.writeUtf(station, MAX_STATION_LENGTH);
        }
        buf.writeUtf(trainModel, MAX_MODEL_LENGTH);
        buf.writeVarInt(customAttributes.size());
        for (Map.Entry<String, String> entry : customAttributes.entrySet()) {
            buf.writeUtf(entry.getKey(), MAX_ATTR_KEY_LENGTH);
            buf.writeUtf(entry.getValue(), MAX_ATTR_VALUE_LENGTH);
        }
        buf.writeBoolean(circuitRoute);
        buf.writeVarInt(manualRouteChain.size());
        for (RouteStopEntry entry : manualRouteChain) {
            buf.writeUtf(entry.stationName(), MAX_STATION_LENGTH);
            buf.writeBoolean(entry.skipped());
        }
        buf.writeVarInt(terminusLineNames.size());
        for (Map.Entry<String, String> entry : terminusLineNames.entrySet()) {
            buf.writeUtf(entry.getKey(), MAX_STATION_LENGTH);
            buf.writeUtf(entry.getValue(), MAX_LINE_NAME_LENGTH);
        }
    }

    public static TrainServiceProfile readFromBuf(RegistryFriendlyByteBuf buf) {
        String lineName = buf.readUtf(MAX_LINE_NAME_LENGTH);
        int lineColor = buf.readInt();
        StoppingPattern pattern = StoppingPattern.byName(buf.readUtf(32));
        int turnCount = Math.max(0, Math.min(MAX_TURNAROUNDS, buf.readVarInt()));
        List<String> turnarounds = new ArrayList<>(turnCount);
        for (int i = 0; i < turnCount; i++) {
            turnarounds.add(buf.readUtf(MAX_STATION_LENGTH));
        }
        String trainModel = buf.readUtf(MAX_MODEL_LENGTH);
        int attrCount = Math.max(0, Math.min(MAX_ATTRIBUTES, buf.readVarInt()));
        Map<String, String> attrs = new LinkedHashMap<>(attrCount);
        for (int i = 0; i < attrCount; i++) {
            String key = buf.readUtf(MAX_ATTR_KEY_LENGTH);
            String val = buf.readUtf(MAX_ATTR_VALUE_LENGTH);
            attrs.put(key, val);
        }
        boolean circuit = buf.readBoolean();
        int chainCount = Math.max(0, Math.min(MAX_ROUTE_CHAIN, buf.readVarInt()));
        List<RouteStopEntry> chain = new ArrayList<>(chainCount);
        for (int i = 0; i < chainCount; i++) {
            String station = buf.readUtf(MAX_STATION_LENGTH);
            boolean skipped = buf.readBoolean();
            chain.add(new RouteStopEntry(station, skipped));
        }
        int termCount = Math.max(0, Math.min(MAX_TERMINUS_NAMES, buf.readVarInt()));
        Map<String, String> termini = new LinkedHashMap<>(termCount);
        for (int i = 0; i < termCount; i++) {
            String station = buf.readUtf(MAX_STATION_LENGTH);
            String name = buf.readUtf(MAX_LINE_NAME_LENGTH);
            termini.put(station, name);
        }
        return new TrainServiceProfile(lineName, lineColor, pattern, turnarounds, trainModel,
                attrs, circuit, chain, termini);
    }

    private static String sanitize(String value, int maxLength) {
        if (value == null) return "";
        String trimmed = value.replace('\r', ' ').replace('\n', ' ').trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    public enum StoppingPattern {
        AUTO,
        ALL_STATIONS,
        LIMITED_EXPRESS,
        EXPRESS,
        CUSTOM;

        public StoppingPattern next() {
            StoppingPattern[] values = values();
            return values[(ordinal() + 1) % values.length];
        }

        public static StoppingPattern byName(String name) {
            if (name == null || name.isBlank()) return AUTO;
            try {
                return StoppingPattern.valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return AUTO;
            }
        }
    }

    public record RouteStopEntry(String stationName, boolean skipped) {
        public RouteStopEntry {
            stationName = sanitize(stationName, MAX_STATION_LENGTH);
        }
    }
}
