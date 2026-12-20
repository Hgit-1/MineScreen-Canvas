package dev.minescreen.client;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.minescreen.TrainServiceProfile;
import dev.minescreen.network.TrainProfileRequestPayload;
import dev.minescreen.network.TrainProfileSyncPayload;
import dev.minescreen.network.TrainProfileUpdatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Client-side cache of server-authoritative per-train service profiles and train summaries. */
public final class ClientTrainProfileState {
    private static Map<UUID, TrainServiceProfile> profiles = Map.of();
    private static List<TrainProfileSyncPayload.TrainSummary> trains = List.of();
    private static Runnable onSyncListener;

    private ClientTrainProfileState() {
    }

    public static void accept(TrainProfileSyncPayload payload) {
        profiles = payload.profiles();
        trains = payload.trains();
        Runnable listener = onSyncListener;
        if (listener != null) {
            listener.run();
        }
    }

    public static TrainServiceProfile profile(UUID trainId) {
        if (trainId == null) return TrainServiceProfile.EMPTY;
        return profiles.getOrDefault(trainId, TrainServiceProfile.EMPTY);
    }

    public static Map<UUID, TrainServiceProfile> allProfiles() {
        return profiles;
    }

    public static List<TrainProfileSyncPayload.TrainSummary> trains() {
        return trains;
    }

    public static void setOnSyncListener(Runnable listener) {
        onSyncListener = listener;
    }

    public static void requestSync() {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        if (listener != null && NetworkRegistry.hasChannel(listener,
                TrainProfileRequestPayload.TYPE.id())) {
            PacketDistributor.sendToServer(new TrainProfileRequestPayload());
        }
    }

    public static void sendUpdate(UUID trainId, TrainServiceProfile profile) {
        if (trainId == null) return;
        Map<UUID, TrainServiceProfile> updated = new LinkedHashMap<>(profiles);
        if (profile == null || profile.isEmpty()) {
            updated.remove(trainId);
        } else {
            updated.put(trainId, profile);
        }
        profiles = Collections.unmodifiableMap(updated);
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        if (listener != null && NetworkRegistry.hasChannel(listener,
                TrainProfileUpdatePayload.TYPE.id())) {
            PacketDistributor.sendToServer(new TrainProfileUpdatePayload(trainId,
                    profile == null ? TrainServiceProfile.EMPTY : profile));
        }
    }

    public static void clear() {
        profiles = Map.of();
        trains = List.of();
        onSyncListener = null;
    }
}
