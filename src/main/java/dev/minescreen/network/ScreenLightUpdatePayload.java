package dev.minescreen.network;

import java.util.UUID;

import dev.minescreen.MineScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One sampled brightness level. Frame pixels, audio, paths and credentials never leave the client. */
public record ScreenLightUpdatePayload(UUID screenId, ResourceLocation dimension, BlockPos master,
        int level) implements CustomPacketPayload {
    public static final Type<ScreenLightUpdatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID, "screen_light_update"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ScreenLightUpdatePayload> STREAM_CODEC =
            StreamCodec.of(ScreenLightUpdatePayload::encode, ScreenLightUpdatePayload::decode);

    private static void encode(RegistryFriendlyByteBuf buffer, ScreenLightUpdatePayload payload) {
        buffer.writeUUID(payload.screenId);
        buffer.writeResourceLocation(payload.dimension);
        buffer.writeBlockPos(payload.master);
        buffer.writeByte(payload.level);
    }

    private static ScreenLightUpdatePayload decode(RegistryFriendlyByteBuf buffer) {
        return new ScreenLightUpdatePayload(buffer.readUUID(), buffer.readResourceLocation(),
                buffer.readBlockPos(), buffer.readByte());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
