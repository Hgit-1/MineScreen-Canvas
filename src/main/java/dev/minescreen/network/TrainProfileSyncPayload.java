package dev.minescreen.network;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.minescreen.MineScreen;
import dev.minescreen.TrainServiceProfile;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> Client full sync of all train service profiles and active Create train summaries. */
public record TrainProfileSyncPayload(
        Map<UUID, TrainServiceProfile> profiles,
        List<TrainSummary> trains) implements CustomPacketPayload {

    public static final Type<TrainProfileSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID, "train_profile_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TrainProfileSyncPayload> STREAM_CODEC =
            StreamCodec.of(TrainProfileSyncPayload::encode, TrainProfileSyncPayload::decode);

    public TrainProfileSyncPayload {
        Map<UUID, TrainServiceProfile> bounded = new LinkedHashMap<>();
        if (profiles != null) {
            for (var entry : profiles.entrySet()) {
                if (bounded.size() == TrainProfilePolicy.MAX_ENTRIES) break;
                bounded.put(entry.getKey(), entry.getValue());
            }
        }
        profiles = Collections.unmodifiableMap(bounded);
        trains = trains == null ? List.of() : trains.stream().limit(TrainProfilePolicy.MAX_ENTRIES).toList();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void encode(RegistryFriendlyByteBuf buf, TrainProfileSyncPayload payload) {
        buf.writeVarInt(payload.profiles.size());
        for (Map.Entry<UUID, TrainServiceProfile> entry : payload.profiles.entrySet()) {
            buf.writeUUID(entry.getKey());
            entry.getValue().writeToBuf(buf);
        }
        buf.writeVarInt(payload.trains.size());
        for (TrainSummary train : payload.trains) {
            buf.writeUUID(train.trainId());
            buf.writeUtf(train.trainName(), TrainProfilePolicy.MAX_NAME);
            buf.writeVarInt(train.scheduleStops().size());
            for (String stop : train.scheduleStops()) {
                buf.writeUtf(stop, TrainProfilePolicy.MAX_NAME);
            }
        }
    }

    private static TrainProfileSyncPayload decode(RegistryFriendlyByteBuf buf) {
        int profileCount = TrainProfilePolicy.count(buf.readVarInt(), TrainProfilePolicy.MAX_ENTRIES);
        Map<UUID, TrainServiceProfile> profiles = new LinkedHashMap<>(profileCount);
        for (int i = 0; i < profileCount; i++) {
            UUID id = buf.readUUID();
            TrainServiceProfile profile = TrainServiceProfile.readFromBuf(buf);
            profiles.put(id, profile);
        }
        int trainCount = TrainProfilePolicy.count(buf.readVarInt(), TrainProfilePolicy.MAX_ENTRIES);
        List<TrainSummary> trains = new ArrayList<>(trainCount);
        for (int i = 0; i < trainCount; i++) {
            UUID id = buf.readUUID();
            String name = buf.readUtf(TrainProfilePolicy.MAX_NAME);
            int stopCount = TrainProfilePolicy.count(buf.readVarInt(), TrainProfilePolicy.MAX_STOPS);
            List<String> stops = new ArrayList<>(stopCount);
            for (int s = 0; s < stopCount; s++) {
                stops.add(buf.readUtf(TrainProfilePolicy.MAX_NAME));
            }
            trains.add(new TrainSummary(id, name, stops));
        }
        return new TrainProfileSyncPayload(profiles, trains);
    }

    public record TrainSummary(UUID trainId, String trainName, List<String> scheduleStops) {
        public TrainSummary {
            trainId = trainId == null ? new UUID(0L, 0L) : trainId;
            trainName = TrainProfilePolicy.name(trainName);
            scheduleStops = TrainProfilePolicy.stops(scheduleStops);
        }
    }
}
