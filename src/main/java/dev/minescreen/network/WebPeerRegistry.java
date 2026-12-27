package dev.minescreen.network;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.minescreen.MineScreenConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server-side P2P signalling directory. It distributes observed endpoints and an unpredictable
 * token only; compressed WEB frames use a separate client-to-client socket.
 */
final class WebPeerRegistry {
    private static final int MAX_PEERS = 32;
    private static final int EXPIRY_TICKS = 300;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<ScreenKey, Group> GROUPS = new HashMap<>();
    private static final Comparator<Entry> TREE_ORDER = Comparator
            .comparing(Entry::mayControl).reversed()
            .thenComparing(Entry::playerId);

    private WebPeerRegistry() {
    }

    static synchronized void announce(ServerPlayer player, WebPeerAnnouncePayload payload,
            ServerScreenStateData.State state) {
        if (!MineScreenConfig.WEB_PEER_DISTRIBUTION.get()) {
            return;
        }
        ScreenKey key = new ScreenKey(state.dimension, state.screenId, state.master);
        if (!payload.active()) {
            remove(player.getUUID(), key);
            return;
        }
        if (payload.listenPort() < 1 || payload.listenPort() > 65535) {
            return;
        }
        String host = observedHost(player.connection.getRemoteAddress());
        if (host == null) {
            return;
        }
        Group group = GROUPS.computeIfAbsent(key, ignored -> new Group(randomToken()));
        if (group.peers.size() >= MAX_PEERS && !group.peers.containsKey(player.getUUID())) {
            return;
        }
        Entry previous = group.peers.get(player.getUUID());
        Entry updated = new Entry(player.getUUID(), host, payload.listenPort(),
                mayControl(player, state), player.server.getTickCount());
        group.peers.put(player.getUUID(), updated);
        boolean changed = previous == null || !previous.sameEndpointAndRole(updated);
        if (changed) {
            group.token = randomToken();
            sendDirectory(player.server, key.screenId, group);
        } else {
            sendDirectoryTo(player, key.screenId, group);
        }
    }

    static synchronized boolean routeAction(ServerPlayer sender, WebPeerActionPayload payload,
            ServerScreenStateData.State state) {
        Group group = GROUPS.get(new ScreenKey(payload.dimension(), payload.screenId(),
                payload.master()));
        if (group == null || !group.peers.containsKey(sender.getUUID())) return false;
        Entry root = group.peers.values().stream().min(TREE_ORDER).orElse(null);
        if (root == null) return false;
        ServerPlayer target = sender.server.getPlayerList().getPlayer(root.playerId);
        if (target == null || !mayControl(target, state)) return false;
        PacketDistributor.sendToPlayer(target, payload);
        return true;
    }

    static synchronized void removeScreen(MinecraftServer server, UUID screenId) {
        for (Map.Entry<ScreenKey, Group> entry : List.copyOf(GROUPS.entrySet())) {
            if (!entry.getKey().screenId.equals(screenId)) continue;
            GROUPS.remove(entry.getKey());
            sendInvalidation(server, screenId, entry.getValue().peers.values());
        }
    }

    private static void sendInvalidation(MinecraftServer server, UUID screenId,
            java.util.Collection<Entry> entries) {
        WebPeerDirectoryPayload invalidated = new WebPeerDirectoryPayload(screenId,
                randomToken(), List.of());
        for (Entry entry : entries) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.playerId);
            if (player != null) PacketDistributor.sendToPlayer(player, invalidated);
        }
    }

    static synchronized void tick(MinecraftServer server) {
        if (!MineScreenConfig.WEB_PEER_DISTRIBUTION.get()) {
            for (ScreenKey key : List.copyOf(GROUPS.keySet())) {
                Group removed = GROUPS.remove(key);
                if (removed != null) {
                    sendInvalidation(server, key.screenId, removed.peers.values());
                }
            }
            return;
        }
        int now = server.getTickCount();
        for (Map.Entry<ScreenKey, Group> groupEntry : List.copyOf(GROUPS.entrySet())) {
            Group group = groupEntry.getValue();
            List<Entry> expired = group.peers.values().stream().filter(peer ->
                    now - peer.lastSeenTick > EXPIRY_TICKS
                            || server.getPlayerList().getPlayer(peer.playerId) == null).toList();
            boolean removed = !expired.isEmpty();
            expired.forEach(peer -> group.peers.remove(peer.playerId));
            if (group.peers.isEmpty()) {
                GROUPS.remove(groupEntry.getKey());
                sendInvalidation(server, groupEntry.getKey().screenId, expired);
            } else if (removed) {
                group.token = randomToken();
                sendDirectory(server, groupEntry.getKey().screenId, group);
            }
        }
    }

    static synchronized void removePlayer(MinecraftServer server, UUID playerId) {
        for (Map.Entry<ScreenKey, Group> groupEntry : List.copyOf(GROUPS.entrySet())) {
            Group group = groupEntry.getValue();
            if (group.peers.remove(playerId) == null) {
                continue;
            }
            if (group.peers.isEmpty()) {
                GROUPS.remove(groupEntry.getKey());
            } else {
                group.token = randomToken();
                sendDirectory(server, groupEntry.getKey().screenId, group);
            }
        }
    }

    static synchronized void clear() {
        GROUPS.clear();
    }

    private static synchronized void remove(UUID playerId, ScreenKey key) {
        Group group = GROUPS.get(key);
        if (group == null || group.peers.remove(playerId) == null) {
            return;
        }
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (group.peers.isEmpty()) {
            GROUPS.remove(key);
        } else if (server != null) {
            group.token = randomToken();
            sendDirectory(server, key.screenId, group);
        }
    }

    private static void sendDirectory(MinecraftServer server, UUID screenId, Group group) {
        WebPeerDirectoryPayload payload = directory(screenId, group);
        for (Entry entry : new ArrayList<>(group.peers.values())) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.playerId);
            if (player != null) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    private static void sendDirectoryTo(ServerPlayer player, UUID screenId, Group group) {
        PacketDistributor.sendToPlayer(player, directory(screenId, group));
    }

    private static WebPeerDirectoryPayload directory(UUID screenId, Group group) {
        List<WebPeerDirectoryPayload.Peer> peers = group.peers.values().stream()
                .sorted(TREE_ORDER)
                .map(entry -> new WebPeerDirectoryPayload.Peer(entry.playerId, entry.host, entry.port))
                .toList();
        return new WebPeerDirectoryPayload(screenId, group.token, peers);
    }

    private static String observedHost(SocketAddress address) {
        if (!(address instanceof InetSocketAddress inet) || inet.getAddress() == null) {
            return null;
        }
        String host = inet.getAddress().getHostAddress();
        return IpLiteral.parse(host) == null ? null : host;
    }

    private static UUID randomToken() {
        return new UUID(RANDOM.nextLong(), RANDOM.nextLong());
    }

    private static boolean mayControl(ServerPlayer player, ServerScreenStateData.State state) {
        return state.owner.equals(player.getUUID()) || player.hasPermissions(2)
                || state.access == ScreenAccess.ANYONE;
    }

    private static final class Group {
        private UUID token;
        private final Map<UUID, Entry> peers = new HashMap<>();

        private Group(UUID token) {
            this.token = token;
        }
    }

    private record Entry(UUID playerId, String host, int port, boolean mayControl,
            int lastSeenTick) {
        private boolean sameEndpointAndRole(Entry other) {
            return host.equals(other.host) && port == other.port
                    && mayControl == other.mayControl;
        }
    }

    private record ScreenKey(ResourceLocation dimension, UUID screenId, BlockPos master) {
        private ScreenKey {
            master = master.immutable();
        }
    }
}
