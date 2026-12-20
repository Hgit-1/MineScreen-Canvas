package dev.minescreen;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Overworld-attached server {@link SavedData} storing {@link TrainServiceProfile} records
 * keyed by Create {@code Train.id}.
 */
public final class TrainProfileRuntimeData extends SavedData {
    private static final String DATA_NAME = "minescreen_train_profiles";
    private static final Factory<TrainProfileRuntimeData> FACTORY =
            new Factory<>(TrainProfileRuntimeData::new, TrainProfileRuntimeData::load);

    private final Map<UUID, TrainServiceProfile> profiles = new LinkedHashMap<>();

    public static TrainProfileRuntimeData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public TrainServiceProfile getProfile(UUID trainId) {
        if (trainId == null) return TrainServiceProfile.EMPTY;
        return profiles.getOrDefault(trainId, TrainServiceProfile.EMPTY);
    }

    public Map<UUID, TrainServiceProfile> allProfiles() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(profiles));
    }

    public void setProfile(UUID trainId, TrainServiceProfile profile) {
        if (trainId == null) return;
        if (profile == null || profile.isEmpty()) {
            if (profiles.remove(trainId) != null) {
                setDirty();
            }
            return;
        }
        profiles.put(trainId, profile);
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, TrainServiceProfile> entry : profiles.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) continue;
            CompoundTag item = new CompoundTag();
            item.putUUID("train_id", entry.getKey());
            item.put("profile", entry.getValue().toNbt());
            list.add(item);
        }
        tag.put("profiles", list);
        return tag;
    }

    private static TrainProfileRuntimeData load(CompoundTag tag, HolderLookup.Provider registries) {
        TrainProfileRuntimeData data = new TrainProfileRuntimeData();
        ListTag list = tag.getList("profiles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag item = list.getCompound(i);
            try {
                if (!item.hasUUID("train_id")) continue;
                UUID trainId = item.getUUID("train_id");
                TrainServiceProfile profile = TrainServiceProfile.fromNbt(
                        item.getCompound("profile"));
                if (!profile.isEmpty()) {
                    data.profiles.put(trainId, profile);
                }
            } catch (RuntimeException ignored) {
                // Skip malformed entry without discarding remaining profiles.
            }
        }
        return data;
    }
}
