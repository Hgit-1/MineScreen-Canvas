package dev.minescreen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Server-authoritative, content-driven block light for loaded screens. */
@EventBusSubscriber(modid = MineScreen.MOD_ID)
public final class ScreenBlockLight {
    private static final Map<ServerLevel, Set<BlockPos>> LOADED = new WeakHashMap<>();
    private static final Map<ServerLevel, LevelLight> LEVELS = new WeakHashMap<>();
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final int MAX_NODES = 4096;

    private ScreenBlockLight() {}

    static void track(ServerLevel level, BlockPos pos) {
        LOADED.computeIfAbsent(level, ignored -> new HashSet<>()).add(pos.immutable());
    }

    static void untrack(ServerLevel level, BlockPos pos) {
        Set<BlockPos> screens = LOADED.get(level);
        if (screens != null) screens.remove(pos);
    }

    public static void receive(ServerLevel level, UUID screenId, int lightLevel, UUID reporter, long now) {
        LevelLight light = LEVELS.computeIfAbsent(level, ignored -> new LevelLight());
        int clamped = Math.clamp(lightLevel, 0, 15);
        light.reports.put(screenId, new Report(clamped, reporter, now + 40L));
        Component component = light.components.get(screenId);
        if (component != null && MineScreenConfig.POWERED_SCREEN_LIGHT.get()) {
            apply(level, component, component.powered ? clamped : 0);
        }
    }

    public static void removeReporter(UUID player) {
        for (Map.Entry<ServerLevel, LevelLight> entry : LEVELS.entrySet()) {
            LevelLight light = entry.getValue();
            boolean changed = light.reports.values().removeIf(report -> report.reporter.equals(player));
            if (!changed) continue;
            boolean enabled = MineScreenConfig.POWERED_SCREEN_LIGHT.get();
            for (Component component : light.components.values()) {
                apply(entry.getKey(), component, enabled && component.powered
                        ? light.reports.getOrDefault(component.id, EMPTY_REPORT).level : 0);
            }
        }
    }

    public static void clear() {
        LOADED.clear();
        LEVELS.clear();
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 10 != 0) return;
        refresh(level);
    }

    private static void refresh(ServerLevel level) {
        LevelLight light = LEVELS.computeIfAbsent(level, ignored -> new LevelLight());
        Set<BlockPos> screens = LOADED.get(level);
        Map<UUID, Component> next = new HashMap<>();
        if (screens != null && !screens.isEmpty()) {
            Set<BlockPos> visited = new HashSet<>();
            for (BlockPos pos : new ArrayList<>(screens)) {
                if (!level.isLoaded(pos) || !visited.add(pos)) continue;
                discover(level, pos, visited, next);
            }
        }
        // A shape change (split/merge) shares a UUID only when tile IDs still match; discard
        // emitters that no longer belong to the current plane even if that id survives.
        for (Component old : light.components.values()) {
            Component current = next.get(old.id);
            if (current == null || !old.emitters.equals(current.emitters)) {
                for (BlockPos emitter : old.emitters) {
                    if (level.isLoaded(emitter) && (current == null
                            || !current.emitters.contains(emitter))) set(level, emitter, 0);
                }
            }
            if (current != null && old.emitters.equals(current.emitters)) {
                current.applied = old.applied;
            }
        }
        light.components = next;
        long now = level.getGameTime();
        light.reports.values().removeIf(report -> now - report.expiresAt >= 0L);
        boolean enabled = MineScreenConfig.POWERED_SCREEN_LIGHT.get();
        for (Component component : next.values()) {
            Report report = light.reports.get(component.id);
            int desired = enabled && component.powered && report != null ? report.level : 0;
            apply(level, component, desired);
        }
    }

    private static void discover(ServerLevel level, BlockPos seed, Set<BlockPos> visited,
            Map<UUID, Component> next) {
        var queue = new ArrayDeque<BlockPos>();
        var panels = new ArrayList<BlockPos>();
        queue.add(seed);
        boolean powered = false;
        int nodes = 0;
        while (!queue.isEmpty() && nodes++ < MAX_NODES) {
            BlockPos pos = queue.removeFirst();
            BlockState state = level.getBlockState(pos);
            boolean cable = state.getBlock() instanceof ScreenCableBlock;
            if (cable) powered |= hasSignalInput(level, pos);
            else if (state.getBlock() instanceof ScreenBlock) panels.add(pos);
            else continue;
            for (Direction direction : DIRECTIONS) {
                BlockPos neighborPos = pos.relative(direction);
                if (visited.contains(neighborPos) || !level.isLoaded(neighborPos)) continue;
                BlockState neighbor = level.getBlockState(neighborPos);
                boolean neighborCable = neighbor.getBlock() instanceof ScreenCableBlock;
                if (!neighborCable) {
                    if (!(neighbor.getBlock() instanceof ScreenBlock)) continue;
                    Direction facing = neighbor.getValue(ScreenBlock.FACING);
                    if (!cable && (direction.getAxis() == facing.getAxis()
                            || state.getValue(ScreenBlock.FACING) != facing)) continue;
                }
                visited.add(neighborPos);
                queue.addLast(neighborPos);
            }
        }
        // A cable network can link multiple independent planes. Each coplanar panel component is
        // a separate light target (and group UUID), while sharing the cable network's power.
        Set<BlockPos> remaining = new HashSet<>(panels);
        while (!remaining.isEmpty()) {
            BlockPos start = remaining.iterator().next();
            remaining.remove(start);
            Direction facing = level.getBlockState(start).getValue(ScreenBlock.FACING);
            Direction right = ScreenGeometry.rightDirection(facing);
            Direction up = ScreenGeometry.upDirection(facing);
            int plane = ScreenGeometry.planeCoordinate(start, facing);
            List<BlockPos> group = new ArrayList<>();
            var zone = new ArrayDeque<BlockPos>();
            zone.add(start);
            UUID groupId = null;
            while (!zone.isEmpty()) {
                BlockPos tile = zone.removeFirst();
                group.add(tile);
                if (level.getBlockEntity(tile) instanceof ScreenBlockEntity screen) {
                    if (groupId == null || screen.tileId().compareTo(groupId) < 0) groupId = screen.tileId();
                }
                for (Direction step : new Direction[] {right, right.getOpposite(), up, up.getOpposite()}) {
                    BlockPos adjacent = tile.relative(step);
                    if (!remaining.contains(adjacent)) continue;
                    BlockState state = level.getBlockState(adjacent);
                    if (state.getBlock() instanceof ScreenBlock && state.getValue(ScreenBlock.FACING) == facing
                            && ScreenGeometry.planeCoordinate(adjacent, facing) == plane) {
                        remaining.remove(adjacent);
                        zone.addLast(adjacent);
                    }
                }
            }
            if (groupId != null) next.put(groupId, new Component(groupId, emitters(group, facing), powered));
        }
    }

    /** Sparse emitters keep dynamic lighting affordable; vanilla light propagates between them. */
    private static List<BlockPos> emitters(List<BlockPos> panels, Direction facing) {
        List<BlockPos> sorted = new ArrayList<>(panels);
        Direction right = ScreenGeometry.rightDirection(facing);
        Direction up = ScreenGeometry.upDirection(facing);
        sorted.sort(Comparator.comparingInt((BlockPos pos) -> ScreenGeometry.coordinate(pos, right))
                .thenComparingInt(pos -> ScreenGeometry.coordinate(pos, up))
                .thenComparingLong(BlockPos::asLong));
        // A full wall of level 15 is much brighter than four isolated points whose light
        // attenuates before reaching the middle of a large picture. Keep a bounded grid so
        // ordinary 8x4 screens are fully covered while very large walls stay affordable.
        int budget = 36;
        if (sorted.size() <= budget) return sorted;
        int minRight = Integer.MAX_VALUE, maxRight = Integer.MIN_VALUE;
        int minUp = Integer.MAX_VALUE, maxUp = Integer.MIN_VALUE;
        for (BlockPos pos : sorted) {
            int r = ScreenGeometry.coordinate(pos, right), u = ScreenGeometry.coordinate(pos, up);
            minRight = Math.min(minRight, r); maxRight = Math.max(maxRight, r);
            minUp = Math.min(minUp, u); maxUp = Math.max(maxUp, u);
        }
        int columns = maxRight - minRight + 1, rows = maxUp - minUp + 1;
        int across = Math.min(columns, Math.min(budget,
                Math.max(1, (int) Math.round(Math.sqrt(budget * columns / (double) rows)))));
        int down = Math.min(rows, Math.max(1, budget / across));
        List<BlockPos> result = new ArrayList<>();
        Set<BlockPos> used = new HashSet<>();
        for (int y = 0; y < down; y++) {
            for (int x = 0; x < across; x++) {
                double targetRight = minRight + (x + 0.5D) * columns / across;
                double targetUp = minUp + (y + 0.5D) * rows / down;
                BlockPos best = null;
                double bestDistance = Double.MAX_VALUE;
                for (BlockPos pos : sorted) {
                    if (used.contains(pos)) continue;
                    double dr = ScreenGeometry.coordinate(pos, right) - targetRight;
                    double du = ScreenGeometry.coordinate(pos, up) - targetUp;
                    double distance = dr * dr + du * du;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = pos;
                    }
                }
                if (best != null) {
                    used.add(best);
                    result.add(best);
                }
            }
        }
        return result;
    }

    private static void set(ServerLevel level, BlockPos pos, int light) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ScreenBlock && state.getValue(ScreenBlock.LIGHT) != light) {
            level.setBlock(pos, state.setValue(ScreenBlock.LIGHT, light),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private static void apply(ServerLevel level, Component component, int light) {
        if (component.applied == light) return;
        component.applied = light;
        for (BlockPos emitter : component.emitters) {
            if (level.isLoaded(emitter)) set(level, emitter, light);
        }
    }

    public static boolean hasSignalInput(Level level, BlockPos cable) {
        if ((level.isClientSide || (level.isLoaded(cable.offset(-2, 0, -2)) && level.isLoaded(cable.offset(2, 0, 2))
                && level.isLoaded(cable.offset(-2, 0, 2)) && level.isLoaded(cable.offset(2, 0, -2))))
                && level.hasNeighborSignal(cable)) return true;
        for (Direction direction : DIRECTIONS) {
            BlockPos pos = cable.relative(direction);
            if (!level.isLoaded(pos)) continue;
            BlockState neighbor = level.getBlockState(pos);
            if (neighbor.is(Blocks.REDSTONE_BLOCK)
                    || (neighbor.is(Blocks.REDSTONE_WIRE) && neighbor.getValue(RedStoneWireBlock.POWER) > 0)
                    || neighbor.getOptionalValue(BlockStateProperties.POWERED).orElse(false)) return true;
        }
        return false;
    }

    private static final Report EMPTY_REPORT = new Report(0, new UUID(0L, 0L), 0L);
    private record Report(int level, UUID reporter, long expiresAt) {}
    private static final class LevelLight {
        Map<UUID, Component> components = new HashMap<>();
        final Map<UUID, Report> reports = new HashMap<>();
    }
    private static final class Component {
        final UUID id;
        final List<BlockPos> emitters;
        final boolean powered;
        int applied = -1;
        Component(UUID id, List<BlockPos> emitters, boolean powered) {
            this.id = id;
            this.emitters = List.copyOf(emitters);
            this.powered = powered;
        }
    }
}
