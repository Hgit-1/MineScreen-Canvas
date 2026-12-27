package dev.minescreen.client;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.minescreen.MineScreenClientConfig;
import dev.minescreen.ScreenGeometry;
import dev.minescreen.ScreenGroup;
import dev.minescreen.client.content.ScreenRegionLayout;
import dev.minescreen.client.content.ScreenRotation;
import dev.minescreen.client.video.ExternalVideoPlaybackSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Nearby static glass and area lighting, using the normal depth buffer and vanilla colour shader. */
final class ScreenOptics {
    private static final RenderType LIGHT = RenderType.create("minescreen_light", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS, 65536, false, false, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL).createCompositeState(false));
    private static final LinkedHashMap<UUID, ScreenOptics> CACHE = new LinkedHashMap<>(16, 0.75F, true);
    private static final BooleanSupplier SHADER_PACK = irisApi();
    private static boolean enabled;
    private final ScreenGroup screen;
    private final int[] reflections;
    private ScreenSpill spill;
    private long reflectedAt = Long.MIN_VALUE;
    private Vec3 previousEye;

    private ScreenOptics(ScreenGroup screen) {
        this.screen = screen;
        reflections = new int[(screen.columns() + 1) * (screen.rows() + 1)];
    }

    private static BooleanSupplier irisApi() {
        try {
            Class<?> type = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object api = type.getMethod("getInstance").invoke(null);
            Method inUse = type.getMethod("isShaderPackInUse");
            return () -> {
                try {
                    return (boolean) inUse.invoke(api);
                } catch (ReflectiveOperationException | LinkageError incompatible) {
                    return true;
                }
            };
        } catch (ClassNotFoundException absent) {
            return () -> false;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return () -> true;
        }
    }

    static void beginFrame() {
        enabled = Minecraft.getInstance().level != null && MineScreenClientConfig.SCREEN_OPTICS.get()
                && !SHADER_PACK.getAsBoolean();
        if (!enabled) CACHE.clear();
    }

    static void draw(Level level, ScreenGroup parent, ScreenRegionLayout.Canvas canvas, BlockPos anchor,
            Set<Long> disabled, int rotation, PoseStack.Pose pose, MultiBufferSource buffers) {
        if (!enabled || !ScreenPowerManager.isPowered(parent)) return;
        ScreenGroup screen = canvas.group();
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 origin = ScreenGeometry.origin(screen.origin(), screen.facing());
        Vec3 normal = ScreenGeometry.normal(screen.facing());
        if (normal.dot(eye.subtract(origin)) <= 0 || screen.bounds().distanceToSqr(eye) > 20 * 20
                || screen.columns() > 32 || screen.rows() > 32 || screen.tiles().size() > 256) return;
        ScreenOptics optics = CACHE.get(screen.groupId());
        if (optics == null || optics.screen != screen) {
            if (CACHE.size() >= 16) CACHE.pollFirstEntry();
            optics = new ScreenOptics(screen);
            CACHE.put(screen.groupId(), optics);
        }
        var session = ScreenContentManager.session(parent.groupId(), canvas.regionId());
        if (session instanceof AsyncContentSession async) session = async.loadedDelegate();
        ScreenLightColors colors = session instanceof ExternalVideoPlaybackSession video ? video.lightColors() : null;
        Vec3 offset = Vec3.atLowerCornerOf(anchor);
        VertexConsumer consumer = buffers.getBuffer(LIGHT);
        if (colors != null) {
            if (optics.spill == null) optics.spill = new ScreenSpill(screen);
            optics.spill.draw(level, screen, disabled, eye, offset, pose, consumer, colors, rotation);
        }
        optics.glass(level, disabled, eye, offset, pose, consumer, colors, rotation);
    }

    private void glass(Level level, Set<Long> disabled, Vec3 eye, Vec3 offset, PoseStack.Pose pose,
            VertexConsumer consumer, ScreenLightColors colors, int rotation) {
        Direction facing = screen.facing();
        Direction horizontal = ScreenGeometry.rightDirection(facing), vertical = ScreenGeometry.upDirection(facing);
        Vec3 right = ScreenGeometry.right(facing), up = ScreenGeometry.up(facing), normal = ScreenGeometry.normal(facing);
        Vec3 origin = ScreenGeometry.origin(screen.origin(), facing).add(normal.scale(0.0015));
        int stride = screen.columns() + 1;
        if (previousEye == null || (reflectedAt != level.getGameTime() &&
                (previousEye.distanceToSqr(eye) > 0.0025 || level.getGameTime() - reflectedAt >= 8))) {
            previousEye = eye;
            reflectedAt = level.getGameTime();
            for (int i = 0; i < reflections.length; i++) {
                Vec3 p = origin.add(right.scale(i % stride)).add(up.scale(i / stride));
                reflections[i] = reflection(level, eye, p, normal);
            }
        }
        for (BlockPos tile : screen.tiles()) {
            if (disabled.contains(tile.asLong()) || !ScreenTileIndex.isLive(level, tile, facing)) continue;
            int x = ScreenGeometry.coordinate(tile, horizontal) - ScreenGeometry.coordinate(screen.origin(), horizontal);
            int y = ScreenGeometry.coordinate(tile, vertical) - ScreenGeometry.coordinate(screen.origin(), vertical);
            Vec3 a = origin.add(right.scale(x)).add(up.scale(y));
            Vec3 b = a.add(right), c = b.add(up), d = a.add(up);
            int index = y * stride + x;
            reflectedVertex(consumer, pose, offset, a, index);
            reflectedVertex(consumer, pose, offset, b, index + 1);
            reflectedVertex(consumer, pose, offset, c, index + stride + 1);
            reflectedVertex(consumer, pose, offset, d, index + stride);
            if (colors == null) continue;
            bloom(consumer, pose, offset, a, right, up, x, y, colors, rotation);
            int rgb = color(colors, (x + 0.5F) / screen.columns(), 1 - (y + 0.5F) / screen.rows(), rotation);
            int alpha = ScreenLightColors.glow(rgb);
            if (alpha == 0) continue;
            if (!screen.contains(tile.relative(horizontal.getOpposite()))) edge(consumer, pose, offset, a, d, right.reverse(), rgb, alpha);
            if (!screen.contains(tile.relative(horizontal))) edge(consumer, pose, offset, b, c, right, rgb, alpha);
            if (!screen.contains(tile.relative(vertical.getOpposite()))) edge(consumer, pose, offset, a, b, up.reverse(), rgb, alpha);
            if (!screen.contains(tile.relative(vertical))) edge(consumer, pose, offset, d, c, up, rgb, alpha);
        }
    }

    private void bloom(VertexConsumer consumer, PoseStack.Pose pose, Vec3 offset, Vec3 origin,
            Vec3 right, Vec3 up, int x, int y, ScreenLightColors colors, int rotation) {
        int steps = screen.tiles().size() <= 8 ? 4 : screen.tiles().size() <= 64 ? 2 : 1;
        for (int i = 0; i < steps * steps; i++) {
            for (int corner = 0; corner < 4; corner++) {
                float dx = (i % steps + (corner == 1 || corner == 2 ? 1 : 0)) / (float) steps;
                float dy = (i / steps + (corner > 1 ? 1 : 0)) / (float) steps;
                float u = (x + dx) / screen.columns(), v = 1 - (y + dy) / screen.rows();
                int glow = colors.bloom(ScreenRotation.contentU(u, v, rotation), ScreenRotation.contentV(u, v, rotation));
                vertex(consumer, pose, offset, origin.add(right.scale(dx)).add(up.scale(dy)), glow, 18);
            }
        }
    }

    /** Low-frequency environment reflection, not a second world render. */
    private static int reflection(Level level, Vec3 eye, Vec3 point, Vec3 normal) {
        Vec3 ray = point.subtract(eye).normalize();
        double cosine = Math.clamp(-ray.dot(normal), 0.0, 1.0);
        Vec3 reflected = ray.add(normal.scale(2 * cosine));
        var hit = level.clip(new ClipContext(point, point.add(reflected.scale(12)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, CollisionContext.empty()));
        BlockPos pos = hit.getBlockPos();
        boolean sky = hit.getType() == HitResult.Type.MISS;
        int rgb = sky ? 0xB2D6FC : level.getBlockState(pos).getMapColor(level, pos).col;
        int light = level.getMaxLocalRawBrightness(sky ? pos : pos.relative(hit.getDirection()));
        double fresnel = 0.04 + 0.96 * Math.pow(1.0 - cosine, 5);
        int alpha = (int) Math.min(80, 255 * fresnel * (0.18 + 0.82 * light / 15.0));
        return alpha << 24 | rgb;
    }

    private void reflectedVertex(VertexConsumer consumer, PoseStack.Pose pose, Vec3 offset, Vec3 point, int index) {
        int color = reflections[index];
        vertex(consumer, pose, offset, point, color, color >>> 24);
    }

    private static void edge(VertexConsumer consumer, PoseStack.Pose pose, Vec3 offset,
            Vec3 a, Vec3 b, Vec3 out, int rgb, int alpha) {
        Vec3 near = out.scale(0.095), far = out.scale(0.38);
        Vec3 c = b.add(near), d = a.add(near);
        vertex(consumer, pose, offset, a, rgb, alpha);
        vertex(consumer, pose, offset, b, rgb, alpha);
        vertex(consumer, pose, offset, c, rgb, alpha / 3);
        vertex(consumer, pose, offset, d, rgb, alpha / 3);
        vertex(consumer, pose, offset, d, rgb, alpha / 3);
        vertex(consumer, pose, offset, c, rgb, alpha / 3);
        vertex(consumer, pose, offset, b.add(far), rgb, 0);
        vertex(consumer, pose, offset, a.add(far), rgb, 0);
    }

    static int color(ScreenLightColors colors, float u, float v, int rotation) {
        return colors.at(ScreenRotation.contentU(u, v, rotation), ScreenRotation.contentV(u, v, rotation));
    }

    static void vertex(VertexConsumer consumer, PoseStack.Pose pose, Vec3 offset, Vec3 point, int rgb, int alpha) {
        consumer.addVertex(pose, (float) (point.x - offset.x), (float) (point.y - offset.y),
                (float) (point.z - offset.z)).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha);
    }
}
