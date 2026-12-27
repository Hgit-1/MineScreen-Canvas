package dev.minescreen.network;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.minescreen.MineScreen;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server lifecycle cleanup plus the low-frequency authoritative screen heartbeat. */
@EventBusSubscriber(modid = MineScreen.MOD_ID)
public final class ServerNetworkEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String QA_AUTO_STOP_PROPERTY = "minescreen.qa.autoStopServer";

    private ServerNetworkEvents() {
    }

    /**
     * CI-only lifecycle probe. The property is never set by normal clients or servers. Reaching
     * this event proves that common registration, datapacks, recipes, world loading and the first
     * dedicated-server lifecycle all completed without loading a client-only MineScreen class.
     */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.getBoolean(QA_AUTO_STOP_PROPERTY)) return;
        LOGGER.info("MineScreen dedicated-server smoke test reached SERVER_STARTED; stopping cleanly");
        event.getServer().halt(false);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        MineScreenNetwork.releaseServer(event.getServer());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        dev.minescreen.compat.CreateTrainScheduleServerCompat.tickServer(event.getServer());
        if (event.getServer().getTickCount() % 100 == 0) {
            WebPeerRegistry.tick(event.getServer());
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            // Every state still receives one five-second heartbeat, but UUID bucketing spreads
            // topology validation and packet work across 100 ticks instead of producing a large
            // periodic server-tick spike in worlds with many screens.
            int bucket = (int) Math.floorMod(level.getGameTime(), 100L);
            ServerScreenStateData data = ServerScreenStateData.get(level);
            java.util.List<ServerScreenStateData.State> due = data.states().stream()
                    .filter(state -> Math.floorMod(state.screenId.hashCode(), 100) == bucket)
                    .toList();
            for (ServerScreenStateData.State state : due) {
                if (!state.dimension.equals(level.dimension().location())) {
                    MineScreenNetwork.sendStateRemovedNear(level, state);
                    data.remove(state.screenId);
                    WebPeerRegistry.removeScreen(event.getServer(), state.screenId);
                    continue;
                }
                if (!MineScreenNetwork.validSourceReference(state.contentType,
                        state.sourceReference, event.getServer())) {
                    state.contentType = "IDLE";
                    state.sourceReference = "";
                    state.positionMs = 0L;
                    state.updatedGameTime = level.getGameTime();
                    state.paused = true;
                    data.put(state);
                    WebPeerRegistry.removeScreen(event.getServer(), state.screenId);
                }
                if (!level.getChunkSource().hasChunk(state.master.getX() >> 4,
                        state.master.getZ() >> 4)) continue;
                dev.minescreen.ScreenGroup actual = ServerScreenGroupResolver.resolve(
                        level, state.master);
                if (actual == null) {
                    MineScreenNetwork.sendStateRemovedNear(level, state);
                    data.remove(state.screenId);
                    WebPeerRegistry.removeScreen(event.getServer(), state.screenId);
                    continue;
                }
                // A group resolver intentionally does not load chunks. Never treat a partial
                // component at an unloaded boundary as a destroyed or resized screen.
                if (!ServerScreenGroupResolver.fullyLoaded(level, actual)) continue;
                if (!actual.groupId().equals(state.screenId)) {
                    MineScreenNetwork.sendStateRemovedNear(level, state);
                    data.remove(state.screenId);
                    WebPeerRegistry.removeScreen(event.getServer(), state.screenId);
                    continue;
                }
                if (!actual.master().equals(state.master)
                        || actual.columns() != state.columns || actual.rows() != state.rows) {
                    state.master = actual.master();
                    state.columns = actual.columns();
                    state.rows = actual.rows();
                    data.put(state);
                    WebPeerRegistry.removeScreen(event.getServer(), state.screenId);
                }
                MineScreenNetwork.sendStateNear(level, state);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MineScreenNetwork.sendTrainProfiles(player);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MineScreenNetwork.releasePlayer(player.getUUID());
        for (ServerLevel level : player.getServer().getAllLevels()) {
            ServerScreenStateData data = ServerScreenStateData.get(level);
            for (ServerScreenStateData.State state : data.states()) {
                if (player.getUUID().equals(state.controller)) {
                    state.controller = null;
                    data.setDirty();
                    MineScreenNetwork.sendStateNear(level, state);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            WebPeerRegistry.removePlayer(player.getServer(), player.getUUID());
        }
    }
}
