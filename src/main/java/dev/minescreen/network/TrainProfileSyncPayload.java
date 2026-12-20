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
        profiles = profiles == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(profiles));
        trains = trains == null ? List.of() : List.copyOf(trains);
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
            buf.writeUtf(train.trainName(), 128);
            buf.writeVarInt(train.scheduleStops().size());
            for (String stop : train.scheduleStops()) {
                buf.writeUtf(stop, 128);
            }
        }
    }

    private static TrainProfileSyncPayload decode(RegistryFriendlyByteBuf buf) {
        int profileCount = Math.max(0, Math.min(2048, buf.readVarInt()));
        Map<UUID, TrainServiceProfile> profiles = new LinkedHashMap<>(profileCount);
        for (int i = 0; i < profileCount; i++) {
            UUID id = buf.readUUID();
            TrainServiceProfile profile = TrainServiceProfile.readFromBuf(buf);
            profiles.put(id, profile);
        }
        int trainCount = Math.max(0, Math.min(2048, buf.readVarInt()));
        List<TrainSummary> trains = new ArrayList<>(trainCount);
        for (int i = 0; i < trainCount; i++) {
            UUID id = buf.readUUID();
            String name = buf.readUtf(128);
            int stopCount = Math.max(0, Math.min(128, buf.readVarInt()));
            List<String> stops = new ArrayList<>(stopCount);
            for (int s = 0; s < stopCount; s++) {
                stops.add(buf.readUtf(128));
            }
            trains.add(new TrainSummary(id, name, stops));
        }
        return new TrainProfileSyncPayload(profiles, trains);
    }

    public record TrainSummary(UUID trainId, String trainName, List<String> scheduleStops) {
        public TrainSummary {
            trainId = trainId == null ? new UUID(0L, 0L) : trainId;
            trainName = trainName == null ? "" : trainName;
            scheduleStops = scheduleStops == null ? List.of() : List.copyOf(scheduleStops);
        }
    }
}
