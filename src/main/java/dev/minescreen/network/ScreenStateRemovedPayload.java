package dev.minescreen.network;

import java.util.UUID;

import dev.minescreen.MineScreen;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Removes one no-longer-valid authoritative screen state from nearby client caches. */
public record ScreenStateRemovedPayload(UUID screenId) implements CustomPacketPayload {
    public static final Type<ScreenStateRemovedPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID, "screen_state_removed"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ScreenStateRemovedPayload> STREAM_CODEC =
            StreamCodec.of((buffer, payload) -> buffer.writeUUID(payload.screenId),
                    buffer -> new ScreenStateRemovedPayload(buffer.readUUID()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
