package dev.minescreen.client.web;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.mojang.blaze3d.platform.NativeImage;
import dev.minescreen.MineScreen;
import dev.minescreen.client.ScreenLightColors;
import dev.minescreen.client.ScreenRenderType;
import dev.minescreen.client.content.ScreenRenderSource;
import dev.minescreen.client.video.NativeImageAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.system.MemoryUtil;

/** Decodes the newest peer JPEG off-thread and uploads it into one reused DynamicTexture. */
final class PeerFrameTexture implements AutoCloseable {
    private final ResourceLocation location;
    private final Executor codecExecutor;
    private final AtomicReference<EncodedFrame> encoded = new AtomicReference<>();
    private final AtomicReference<DecodedFrame> decoded = new AtomicReference<>();
    private final AtomicBoolean decoding = new AtomicBoolean();
    private final AtomicLong generation = new AtomicLong();
    private final ScreenLightColors light = new ScreenLightColors();
    private DynamicTexture texture;
    private NativeImage image;
    private int width;
    private int height;
    private volatile boolean closed;
    private volatile long lastDecodeNanos;

    PeerFrameTexture(UUID groupId, Executor codecExecutor) {
        this.codecExecutor = codecExecutor;
        location = ResourceLocation.fromNamespaceAndPath(MineScreen.MOD_ID,
                "web_peer/" + groupId.toString().replace('-', '_'));
    }

    void accept(byte[] jpeg) {
        if (closed || jpeg.length == 0) {
            return;
        }
        encoded.set(new EncodedFrame(generation.get(), jpeg, null));
        scheduleDecode();
    }

    void acceptBase64(String jpeg) {
        if (closed || jpeg.isEmpty()) return;
        encoded.set(new EncodedFrame(generation.get(), null, jpeg));
        scheduleDecode();
    }

    boolean ready() {
        return texture != null || decoded.get() != null;
    }

    long lastDecodeNanos() {
        return lastDecodeNanos;
    }

    void invalidate() {
        generation.incrementAndGet();
        lastDecodeNanos = 0L;
        light.reset();
        encoded.set(null);
        DecodedFrame pending = decoded.getAndSet(null);
        if (pending != null) pending.close();
    }

    ScreenRenderSource renderSource() {
        uploadLatest();
        return texture == null ? null
                : new ScreenRenderSource(ScreenRenderType.screen(location), this::prepareTexture);
    }

    int textureId() {
        uploadLatest();
        return texture == null ? 0 : texture.getId();
    }

    int currentLightLevel() {
        return texture == null ? -1 : light.level();
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    private void prepareTexture() {
        uploadLatest();
        com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, location);
    }

    private void scheduleDecode() {
        if (!decoding.compareAndSet(false, true)) {
            return;
        }
        codecExecutor.execute(() -> {
            try {
                EncodedFrame next;
                while (!closed && (next = encoded.getAndSet(null)) != null) {
                    DecodedFrame frame;
                    try {
                        frame = decode(next.jpeg != null ? next.jpeg : Base64.getDecoder().decode(next.base64));
                    } catch (RuntimeException rejectedFrame) {
                        // A participant relay can be modified or compromised. Invalid JPEGs must
                        // neither refresh the stale-frame timer nor churn the codec worker pool.
                        continue;
                    }
                    if (closed || next.generation != generation.get()) {
                        frame.close();
                        continue;
                    }
                    DecodedFrame old = decoded.getAndSet(frame);
                    if (old != null) {
                        old.close();
                    }
                    if (closed || next.generation != generation.get()) {
                        if (decoded.compareAndSet(frame, null)) frame.close();
                        if (closed) break;
                        continue;
                    }
                    lastDecodeNanos = System.nanoTime();
                    if (closed || next.generation != generation.get()) {
                        lastDecodeNanos = 0L;
                        if (decoded.compareAndSet(frame, null)) frame.close();
                        if (closed) break;
                    }
                }
            } finally {
                decoding.set(false);
                if (encoded.get() != null && !closed) {
                    scheduleDecode();
                }
            }
        });
    }

    private static DecodedFrame decode(byte[] jpeg) {
        try {
            BufferedImage source = BrowserJpeg.read(jpeg);
            int width = source.getWidth();
            int height = source.getHeight();
            ByteBuffer rgba = MemoryUtil.memAlloc(Math.multiplyExact(width * height, 4));
            try {
                BrowserJpeg.writeRgba(source, rgba);
                return new DecodedFrame(width, height, rgba.flip());
            } catch (RuntimeException failure) {
                MemoryUtil.memFree(rgba);
                throw failure;
            }
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException("Unable to decode peer WEB frame", exception);
        }
    }

    private void uploadLatest() {
        DecodedFrame frame = decoded.getAndSet(null);
        if (frame == null || closed) {
            if (frame != null) {
                frame.close();
            }
            return;
        }
        try {
            if (texture == null || width != frame.width || height != frame.height) {
                replace(frame.width, frame.height);
            }
            NativeImageAccess.copyRgba(image, MemoryUtil.memAddress(frame.rgba),
                    (long) width * height * 4L);
            light.sample(width, height, image::getPixelRGBA);
            texture.bind();
            image.upload(0, 0, 0, 0, 0, width, height,
                    false, false, false, false);
        } finally {
            frame.close();
        }
    }

    private void replace(int nextWidth, int nextHeight) {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(location);
        }
        image = new NativeImage(NativeImage.Format.RGBA, nextWidth, nextHeight, false);
        light.reset();
        texture = new DynamicTexture(image);
        width = nextWidth;
        height = nextHeight;
        Minecraft.getInstance().getTextureManager().register(location, texture);
    }

    @Override
    public void close() {
        closed = true;
        encoded.set(null);
        DecodedFrame pending = decoded.getAndSet(null);
        if (pending != null) {
            pending.close();
        }
        Runnable release = () -> {
            if (texture != null) {
                Minecraft.getInstance().getTextureManager().release(location);
                ScreenRenderType.release(location);
                texture = null;
                image = null;
            }
        };
        if (Minecraft.getInstance().isSameThread()) {
            release.run();
        } else {
            Minecraft.getInstance().execute(release);
        }
    }

    private record DecodedFrame(int width, int height, ByteBuffer rgba) implements AutoCloseable {
        @Override
        public void close() {
            MemoryUtil.memFree(rgba);
        }
    }

    private record EncodedFrame(long generation, byte[] jpeg, String base64) {
    }
}
