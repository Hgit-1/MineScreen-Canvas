package dev.minescreen.network;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-dimension persistent shared screen metadata. No framebuffer/media bytes are stored. */
public final class ServerScreenStateData extends SavedData {
    private static final String DATA_NAME = "minescreen_screen_states";
    private static final int MAX_GROUP_SIZE = 128;
    private static final int MAX_SOURCE_LENGTH = 2_048;
    private static final int MAX_SAVED_STATES = 16_384;
    private static final Factory<ServerScreenStateData> FACTORY =
            new Factory<>(ServerScreenStateData::new, ServerScreenStateData::load);
    private final Map<UUID, State> states = new HashMap<>();

    public static ServerScreenStateData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public State get(UUID id) {
        return states.get(id);
    }

    public boolean put(State state) {
        if (!states.containsKey(state.screenId) && states.size() >= MAX_SAVED_STATES) {
            return false;
        }
        states.put(state.screenId, state);
        setDirty();
        return true;
    }

    public Collection<State> states() {
        return states.values();
    }

    public State remove(UUID screenId) {
        State removed = states.remove(screenId);
        if (removed != null) setDirty();
        return removed;
    }

    public void releaseController(UUID playerId) {
        boolean dirty = false;
        for (State state : states.values()) {
            if (playerId.equals(state.controller)) {
                state.controller = null;
                dirty = true;
            }
        }
        if (dirty) {
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (State state : states.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("screen_id", state.screenId);
            entry.putString("dimension", state.dimension.toString());
            entry.putLong("master", state.master.asLong());
            entry.putInt("columns", state.columns);
            entry.putInt("rows", state.rows);
            entry.putString("content_type", state.contentType);
            entry.putString("source_reference", state.sourceReference);
            entry.putLong("position_ms", state.positionMs);
            entry.putLong("updated_game_time", state.updatedGameTime);
            entry.putBoolean("paused", state.paused);
            entry.putBoolean("loop", state.loop);
            entry.putFloat("volume", state.volume);
            entry.putString("access", state.access.name());
            entry.putUUID("owner", state.owner);
            list.add(entry);
        }
        tag.put("screens", list);
        return tag;
    }

    private static ServerScreenStateData load(CompoundTag tag, HolderLookup.Provider registries) {
        ServerScreenStateData data = new ServerScreenStateData();
        ListTag list = tag.getList("screens", Tag.TAG_COMPOUND);
        int processed = 0;
        for (Tag raw : list) {
            if (++processed > MAX_SAVED_STATES || data.states.size() >= MAX_SAVED_STATES) break;
            CompoundTag entry = (CompoundTag) raw;
            try {
                int columns = entry.getInt("columns");
                int rows = entry.getInt("rows");
                if (columns < 1 || columns > MAX_GROUP_SIZE
                        || rows < 1 || rows > MAX_GROUP_SIZE) continue;
                String contentType = normalizeContentType(entry.getString("content_type"));
                String sourceReference = entry.getString("source_reference");
                if (sourceReference.length() > MAX_SOURCE_LENGTH) continue;
                if (contentType.equals("IDLE")) sourceReference = "";
                float volume = entry.getFloat("volume");
                if (!Float.isFinite(volume)) volume = 1.0F;
                State state = new State(entry.getUUID("screen_id"),
                        ResourceLocation.parse(entry.getString("dimension")),
                        BlockPos.of(entry.getLong("master")), columns, rows, contentType,
                        sourceReference, Math.max(0L, entry.getLong("position_ms")),
                        Math.max(0L, entry.getLong("updated_game_time")),
                        entry.getBoolean("paused"), entry.getBoolean("loop"),
                        Math.max(0.0F, Math.min(1.0F, volume)),
                        ScreenAccess.safeValueOf(entry.getString("access")), entry.getUUID("owner"));
                data.states.put(state.screenId, state);
            } catch (RuntimeException ignored) {
            }
        }
        return data;
    }

    private static String normalizeContentType(String value) {
        String normalized = value.equalsIgnoreCase("TEST") ? "IDLE" : value.toUpperCase();
        return java.util.Set.of("IDLE", "VIDEO", "WEB", "VNC").contains(normalized)
                ? normalized : "IDLE";
    }

    public static final class State {
        public final UUID screenId;
        public final ResourceLocation dimension;
        public BlockPos master;
        public int columns;
        public int rows;
        public String contentType;
        public String sourceReference;
        public long positionMs;
        public long updatedGameTime;
        public boolean paused;
        public boolean loop;
        public float volume;
        public ScreenAccess access;
        public final UUID owner;
        public UUID controller;

        public State(UUID screenId, ResourceLocation dimension, BlockPos master, int columns, int rows,
                String contentType, String sourceReference, long positionMs, long updatedGameTime,
                boolean paused, boolean loop, float volume, ScreenAccess access, UUID owner) {
            this.screenId = screenId;
            this.dimension = dimension;
            this.master = master.immutable();
            this.columns = columns;
            this.rows = rows;
            this.contentType = contentType;
            this.sourceReference = sourceReference;
            this.positionMs = positionMs;
            this.updatedGameTime = updatedGameTime;
            this.paused = paused;
            this.loop = loop;
            this.volume = volume;
            this.access = access;
            this.owner = owner;
        }

        public long currentPosition(long gameTime) {
            if (paused) return positionMs;
            long elapsedTicks = gameTime <= updatedGameTime ? 0L : gameTime - updatedGameTime;
            if (elapsedTicks > Long.MAX_VALUE / 50L) return Long.MAX_VALUE;
            long elapsedMs = elapsedTicks * 50L;
            return positionMs > Long.MAX_VALUE - elapsedMs
                    ? Long.MAX_VALUE : positionMs + elapsedMs;
        }

        public ScreenStatePayload payload(long gameTime) {
            return new ScreenStatePayload(screenId, dimension, master, columns, rows, contentType,
                    sourceReference, currentPosition(gameTime), gameTime, paused, loop, volume, access,
                    owner, controller);
        }
    }
}
