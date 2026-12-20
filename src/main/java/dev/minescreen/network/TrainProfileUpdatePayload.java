package dev.minescreen.network;

import java.util.UUID;

import dev.minescreen.MineScreen;
import dev.minescreen.TrainServiceProfile;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server update for a single train's {@link TrainServiceProfile}. */
public record TrainProfileUpdatePayload(
        UUID trainId,
        TrainServiceProfile profile) implements CustomPacketPayload {

    public static final Type<TrainProfileUpdatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID, "train_profile_update"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TrainProfileUpdatePayload> STREAM_CODEC =
            StreamCodec.of(TrainProfileUpdatePayload::encode, TrainProfileUpdatePayload::decode);

    public TrainProfileUpdatePayload {
        trainId = trainId == null ? new UUID(0L, 0L) : trainId;
        profile = profile == null ? TrainServiceProfile.EMPTY : profile;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void encode(RegistryFriendlyByteBuf buf, TrainProfileUpdatePayload payload) {
        buf.writeUUID(payload.trainId);
        payload.profile.writeToBuf(buf);
    }

    private static TrainProfileUpdatePayload decode(RegistryFriendlyByteBuf buf) {
        UUID trainId = buf.readUUID();
        TrainServiceProfile profile = TrainServiceProfile.readFromBuf(buf);
        return new TrainProfileUpdatePayload(trainId, profile);
    }
}
