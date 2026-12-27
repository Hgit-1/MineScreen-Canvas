package dev.minescreen.client.web;

import java.lang.reflect.Proxy;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CdpConnectionTest {
    @Test
    void startupCommandsAndFrameAcksWaitForWritesButNotReplies() {
        var opening = new CompletableFuture<WebSocket>();
        List<String> methods = new ArrayList<>();
        List<CompletableFuture<WebSocket>> writes = new ArrayList<>();
        var socket = (WebSocket) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {WebSocket.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("sendText")) return null;
                    methods.add(JsonParser.parseString(args[0].toString()).getAsJsonObject()
                            .get("method").getAsString());
                    writes.add(new CompletableFuture<>());
                    return writes.getLast();
                });
        try (var connection = new CdpConnection(listener -> opening, null)) {
            connection.send("Fetch.enable");
            connection.send("Page.navigate");
            assertTrue(writes.isEmpty());
            opening.complete(socket);
            assertEquals(List.of("Fetch.enable"), methods);
            writes.getFirst().complete(socket);
            assertEquals(List.of("Fetch.enable", "Page.navigate"), methods);
            connection.send("Input.dispatchMouseEvent");
            var ack = connection.send("Page.screencastFrameAck");
            assertEquals(2, writes.size());
            writes.get(1).complete(socket);
            assertEquals(3, writes.size());
            writes.get(2).complete(socket);
            assertEquals(List.of("Fetch.enable", "Page.navigate", "Input.dispatchMouseEvent",
                    "Page.screencastFrameAck"), methods);
            writes.get(3).complete(socket);
            connection.onText(socket, "{\"id\":4,\"result\":{}}", true);
            assertTrue(ack.isDone());
            assertFalse(ack.isCompletedExceptionally());
        }
    }

    @Test
    void closeDuringStartupCancelsQueuedCommands() {
        var opening = new CompletableFuture<WebSocket>();
        var connection = new CdpConnection(listener -> opening, null);
        var navigation = connection.send("Page.navigate");
        connection.close();
        assertTrue(navigation.isCompletedExceptionally());
        assertTrue(connection.send("Page.enable").isCompletedExceptionally());
        opening.completeExceptionally(new IllegalStateException("closed before launch"));
    }
}
