package dev.minescreen.network;

import dev.minescreen.MineScreen;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> Server request for a fresh {@link TrainProfileSyncPayload}. */
public record TrainProfileRequestPayload() implements CustomPacketPayload {
    public static final Type<TrainProfileRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID, "train_profile_request"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TrainProfileRequestPayload> STREAM_CODEC =
            StreamCodec.of((buf, payload) -> {}, buf -> new TrainProfileRequestPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
