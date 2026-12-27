package dev.minescreen.client;

import dev.minescreen.MineScreenConfig;
import dev.minescreen.ScreenGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Cheap client-tick visibility budget shared by video and Chromium backends. */
public final class ScreenVisibility {
    private ScreenVisibility() {
    }

    /** The actual GUI/BER draw wins over the approximate player view, e.g. third-person cameras. */
    public static boolean activeOrRecentlyRendered(ScreenGroup group, long lastRenderedNanos) {
        return (lastRenderedNanos != 0L && System.nanoTime() - lastRenderedNanos < 750_000_000L)
                || evaluate(group).active();
    }

    public static State evaluate(ScreenGroup group) {
        if (ScreenContentManager.hostKeepsAlive(group.groupId())) {
            return new State(true, true, false);
        }
        Minecraft minecraft = Minecraft.getInstance();
        Entity camera = minecraft.getCameraEntity();
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension =
                MovingScreenSpatialState.dimension(group);
        if (minecraft.level == null || camera == null
                || !minecraft.level.dimension().equals(dimension)) {
            return new State(false, false, true);
        }
        Vec3 eye = camera.getEyePosition(1.0F);
        AABB bounds = MovingScreenSpatialState.bounds(group);
        Vec3 toCenter = bounds.getCenter().subtract(eye);
        double distanceSquared = bounds.distanceToSqr(eye);
        double maxDistance = MineScreenConfig.MAX_RENDER_DISTANCE.get();
        boolean inRange = distanceSquared <= maxDistance * maxDistance;
        if (!inRange) {
            return new State(false, false, true);
        }

        double radius = Math.sqrt(bounds.getXsize() * bounds.getXsize()
                + bounds.getYsize() * bounds.getYsize() + bounds.getZsize() * bounds.getZsize()) * 0.5D;
        double distance = Math.sqrt(distanceSquared);
        // Include large screens touching the edge of view. This deliberately stays a cheap tick-side
        // estimate; the BER still relies on Minecraft's real render frustum.
        boolean onScreen = distance < 1.0D || toCenter.dot(camera.getViewVector(1.0F)) > -radius;
        // A cinema wall can still fill a significant part of the view beyond half range.
        boolean smallAndFar = distance > maxDistance * 0.5D && distance > radius * 14.0D;
        return new State(true, onScreen, smallAndFar);
    }

    public record State(boolean inRange, boolean onScreen, boolean far) {
        public boolean active() {
            return inRange && onScreen;
        }
    }
}
