package dev.minescreen.network;

import java.util.Arrays;
import java.util.UUID;

import dev.minescreen.MineScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Small server-authorized command/input event for an elected WEB render peer. */
public record WebPeerActionPayload(UUID screenId, ResourceLocation dimension, BlockPos master,
        byte[] message) implements CustomPacketPayload {
    public static final Type<WebPeerActionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID, "web_peer_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WebPeerActionPayload> STREAM_CODEC =
            StreamCodec.of(WebPeerActionPayload::encode, WebPeerActionPayload::decode);

    public WebPeerActionPayload {
        message = message == null ? new byte[0] : Arrays.copyOf(message, message.length);
        if (message.length > WebPeerActionPolicy.MAX_ACTION_BYTES) {
            throw new IllegalArgumentException("WEB peer action is too large");
        }
    }

    @Override
    public byte[] message() {
        return Arrays.copyOf(message, message.length);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, WebPeerActionPayload payload) {
        buffer.writeUUID(payload.screenId);
        buffer.writeResourceLocation(payload.dimension);
        buffer.writeBlockPos(payload.master);
        buffer.writeByteArray(payload.message);
    }

    private static WebPeerActionPayload decode(RegistryFriendlyByteBuf buffer) {
        return new WebPeerActionPayload(buffer.readUUID(), buffer.readResourceLocation(),
                buffer.readBlockPos(),
                buffer.readByteArray(WebPeerActionPolicy.MAX_ACTION_BYTES));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
