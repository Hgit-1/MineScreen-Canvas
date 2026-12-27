package dev.minescreen.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.minescreen.ScreenGeometry;
import dev.minescreen.ScreenGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Cache static visibility and cosine falloff separately from the changing video colours. */
final class ScreenSpill {
    private static final int MARGIN = 4;
    private static final int DEPTH = 7;
    private static final Direction[] FACES = Direction.values();
    private final List<Patch> patches = new ArrayList<>();
    private final BlockState[] blocks;
    private long checked = Long.MIN_VALUE;
    private int disabledHash;

    ScreenSpill(ScreenGroup screen) {
        blocks = new BlockState[(screen.columns() + 2 * MARGIN) * (screen.rows() + 2 * MARGIN) * DEPTH];
    }

    void draw(Level level, ScreenGroup screen, Set<Long> disabled, Vec3 camera, Vec3 offset,
            PoseStack.Pose pose, VertexConsumer consumer, ScreenLightColors colors, int rotation) {
        if (checked != level.getGameTime()) {
            checked = level.getGameTime();
            int hash = disabled.hashCode();
            if (changed(level, screen) || hash != disabledHash) {
                disabledHash = hash;
                rebuild(level, screen, disabled);
            }
        }
        for (Patch patch : patches) {
            if (patch.normal.dot(camera.subtract(patch.a)) <= 0) continue;
            int rgb = ScreenOptics.color(colors, patch.u, patch.v, rotation);
            if (rgb == 0) continue;
            ScreenOptics.vertex(consumer, pose, offset, patch.a, rgb, patch.aa);
            ScreenOptics.vertex(consumer, pose, offset, patch.b, rgb, patch.ab);
            ScreenOptics.vertex(consumer, pose, offset, patch.c, rgb, patch.ac);
            ScreenOptics.vertex(consumer, pose, offset, patch.d, rgb, patch.ad);
        }
    }

    private boolean changed(Level level, ScreenGroup screen) {
        Direction right = ScreenGeometry.rightDirection(screen.facing());
        Direction up = ScreenGeometry.upDirection(screen.facing());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int index = 0;
        boolean dirty = false;
        for (int y = -MARGIN; y < screen.rows() + MARGIN; y++) {
            for (int x = -MARGIN; x < screen.columns() + MARGIN; x++) {
                pos.set(screen.origin()).move(right, x).move(up, y);
                for (int z = 0; z < DEPTH; z++) {
                    BlockState state = level.getBlockState(pos.move(screen.facing()));
                    if (blocks[index] != state) {
                        blocks[index] = state;
                        dirty = true;
                    }
                    index++;
                }
            }
        }
        return dirty;
    }

    private void rebuild(Level level, ScreenGroup screen, Set<Long> disabled) {
        patches.clear();
        Direction facing = screen.facing();
        Vec3 normal = ScreenGeometry.normal(facing);
        Direction right = ScreenGeometry.rightDirection(facing);
        Direction up = ScreenGeometry.upDirection(facing);
        List<Emitter> emitters = new ArrayList<>();
        int cols = Math.min(4, screen.columns()), rows = Math.min(2, screen.rows());
        double area = Math.min(6.0, (double) screen.columns() * screen.rows() / (cols * rows));
        for (int i = 0; i < cols * rows; i++) {
            float u = (i % cols + 0.5F) / cols, v = (i / cols + 0.5F) / rows;
            double x = u * screen.columns(), y = v * screen.rows();
            BlockPos tile = screen.origin().relative(right, (int) x).relative(up, (int) y);
            if (!screen.contains(tile) || disabled.contains(tile.asLong())) continue;
            Vec3 center = ScreenGeometry.origin(screen.origin(), facing)
                    .add(ScreenGeometry.right(facing).scale(x)).add(ScreenGeometry.up(facing).scale(y));
            emitters.add(new Emitter(center, u, 1 - v));
        }
        for (int i = 0; i < blocks.length && patches.size() < 1024; i++) {
            BlockState state = blocks[i];
            if (state.isAir() || !state.canOcclude()) continue;
            int stride = screen.columns() + 2 * MARGIN;
            BlockPos pos = screen.origin().relative(right, (i / DEPTH) % stride - MARGIN)
                    .relative(up, i / DEPTH / stride - MARGIN).relative(facing, 1 + i % DEPTH);
            if (!state.isSolidRender(level, pos)) continue;
            for (Direction face : FACES) {
                if (face == facing) continue;
                BlockPos next = pos.relative(face);
                if (level.getBlockState(next).isSolidRender(level, next)) continue;
                Vec3 n = ScreenGeometry.normal(face);
                Vec3 a = ScreenGeometry.origin(pos, face);
                Vec3 b = a.add(ScreenGeometry.right(face));
                Vec3 d = a.add(ScreenGeometry.up(face));
                Vec3 c = b.add(ScreenGeometry.up(face));
                Vec3 center = a.lerp(c, 0.5);
                for (Emitter emitter : emitters) {
                    Vec3 delta = emitter.point.subtract(center);
                    if (delta.lengthSqr() >= DEPTH * DEPTH || n.dot(delta) <= 0) continue;
                    if (level.clip(new ClipContext(emitter.point, center, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, CollisionContext.empty())).getType() != HitResult.Type.MISS) continue;
                    patches.add(new Patch(a, b, c, d, n, emitter.u, emitter.v,
                            power(emitter.point, a, normal, n, area), power(emitter.point, b, normal, n, area),
                            power(emitter.point, c, normal, n, area), power(emitter.point, d, normal, n, area)));
                }
            }
        }
    }

    private static int power(Vec3 source, Vec3 target, Vec3 normal, Vec3 face, double area) {
        Vec3 ray = target.subtract(source);
        double d2 = Math.max(0.01, ray.lengthSqr());
        double cosines = Math.max(0, ray.dot(normal)) * Math.max(0, -ray.dot(face)) / d2;
        double fade = Math.max(0, 1 - d2 / (DEPTH * DEPTH));
        return (int) Math.min(75, 150 * area * cosines * fade * fade / (3 + d2));
    }

    private record Emitter(Vec3 point, float u, float v) {}
    private record Patch(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 normal, float u, float v,
            int aa, int ab, int ac, int ad) {}
}
