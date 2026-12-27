package dev.minescreen.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

final class HardeningTest {
    @Test
    void peerDirectoryAcceptsOnlyLiteralIpEndpoints() {
        UUID player = UUID.randomUUID();
        assertDoesNotThrow(() -> new WebPeerDirectoryPayload.Peer(player,
                "203.0.113.10", 31_337));
        assertDoesNotThrow(() -> new WebPeerDirectoryPayload.Peer(player, "2001:db8::1", 31_337));
        assertThrows(IllegalArgumentException.class,
                () -> new WebPeerDirectoryPayload.Peer(player, "peer.example.com", 31_337));
    }

    @Test
    void validatesOnlyBoundedWebPeerActions() throws Exception {
        byte[] navigate = message(WebPeerActionPolicy.MESSAGE_COMMAND,
                output -> {
                    output.writeByte(WebPeerActionPolicy.COMMAND_NAVIGATE);
                    output.writeUTF("https://example.com/status");
                });
        assertTrue(WebPeerActionPolicy.valid(navigate,
                value -> value.startsWith("https://example.com/")));
        assertTrue(WebPeerActionPolicy.command(navigate));
        assertFalse(WebPeerActionPolicy.valid(navigate, value -> false));

        byte[] mouse = message(WebPeerActionPolicy.MESSAGE_INPUT,
                output -> {
                    output.writeByte(WebPeerActionPolicy.INPUT_MOUSE_PRESS);
                    output.writeInt(320);
                    output.writeInt(180);
                    output.writeInt(0);
                });
        assertTrue(WebPeerActionPolicy.valid(mouse, value -> false));
        assertFalse(WebPeerActionPolicy.command(mouse));

        byte[] trailing = java.util.Arrays.copyOf(mouse, mouse.length + 1);
        assertFalse(WebPeerActionPolicy.valid(trailing, value -> true));
        byte[] oversized = new byte[WebPeerActionPolicy.MAX_ACTION_BYTES + 1];
        assertFalse(WebPeerActionPolicy.valid(oversized, value -> true));

        byte[] invalidBoolean = message(WebPeerActionPolicy.MESSAGE_INPUT,
                output -> {
                    output.writeByte(WebPeerActionPolicy.INPUT_FOCUS);
                    output.writeByte(2);
                });
        assertFalse(WebPeerActionPolicy.valid(invalidBoolean, value -> true));

        byte[] cancelPointerLock = message(WebPeerActionPolicy.MESSAGE_INPUT,
                output -> output.writeByte(WebPeerActionPolicy.INPUT_CANCEL_POINTER_LOCK));
        assertTrue(WebPeerActionPolicy.valid(cancelPointerLock, value -> false));
        assertFalse(WebPeerActionPolicy.valid(
                java.util.Arrays.copyOf(cancelPointerLock, cancelPointerLock.length + 1),
                value -> false));

        byte[] layout = message(WebPeerActionPolicy.MESSAGE_COMMAND,
                output -> {
                    output.writeByte(WebPeerActionPolicy.COMMAND_SET_SPLIT_LAYOUT);
                    output.writeByte(3);
                });
        assertTrue(WebPeerActionPolicy.valid(layout, value -> false));
        layout[layout.length - 1] = 4;
        assertFalse(WebPeerActionPolicy.valid(layout, value -> false));
    }

    @Test
    void limitsAndResetsPerTickWindow() {
        TickRateLimiter<UUID> limiter = new TickRateLimiter<>(2, 20L);
        UUID player = UUID.randomUUID();
        assertTrue(limiter.allow(player, 100L));
        assertTrue(limiter.allow(player, 101L));
        assertFalse(limiter.allow(player, 119L));
        assertTrue(limiter.allow(player, 120L));
        limiter.remove(player);
        assertTrue(limiter.allow(player, 121L));
        limiter.clear();
        assertEquals(0, limiter.trackedKeys());
    }

    @Test
    void enforcesOneSharedLimitAcrossConcurrentHandlers() throws Exception {
        TickRateLimiter<UUID> limiter = new TickRateLimiter<>(25, 20L);
        UUID player = UUID.randomUUID();
        try (var executor = Executors.newFixedThreadPool(8)) {
            List<Callable<Boolean>> requests = new ArrayList<>();
            for (int index = 0; index < 200; index++) {
                requests.add(() -> limiter.allow(player, 100L));
            }
            long accepted = executor.invokeAll(requests).stream().filter(future -> {
                try {
                    return future.get();
                } catch (Exception exception) {
                    throw new AssertionError(exception);
                }
            }).count();
            assertEquals(25L, accepted);
        }
    }

    private static byte[] message(int type, Writer writer) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeByte(type);
            writer.write(output);
        }
        return bytes.toByteArray();
    }

    @FunctionalInterface
    private interface Writer {
        void write(DataOutputStream output) throws Exception;
    }
}
