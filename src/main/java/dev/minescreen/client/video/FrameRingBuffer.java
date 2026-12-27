package dev.minescreen.client.video;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import com.mojang.blaze3d.platform.NativeImage;

/** Three-slot non-blocking frame queue. Old frames are dropped to preserve latency. */
public final class FrameRingBuffer implements AutoCloseable {
    private static final int FREE = 0;
    private static final int WRITING = 1;
    private static final int READY = 2;
    private static final int RENDERING = 3;

    private final int width;
    private final int height;
    private final AtomicInteger latest = new AtomicInteger(-1);
    private final NativeImage[] images;
    private final AtomicIntegerArray states;
    private final long[] ptsMicros;

    public FrameRingBuffer(int width, int height) {
        this.width = width;
        this.height = height;
        images = new NativeImage[3];
        states = new AtomicIntegerArray(images.length);
        ptsMicros = new long[images.length];
    }

    public NativeImage acquireWritable() {
        return acquireWritable(width, height);
    }

    // Only resize a slot owned by the writer. The renderer can still be using an older size.
    NativeImage acquireWritable(int frameWidth, int frameHeight) {
        for (int i = 0; i < states.length(); i++) {
            if (states.compareAndSet(i, FREE, WRITING)) {
                NativeImage image = images[i];
                if (image == null || image.getWidth() != frameWidth || image.getHeight() != frameHeight) {
                    if (image != null) image.close();
                    images[i] = new NativeImage(NativeImage.Format.RGBA, frameWidth, frameHeight, false);
                }
                return images[i];
            }
        }
        return null;
    }

    public void publish(NativeImage image, long ptsMicros) {
        int slot = indexOf(image);
        this.ptsMicros[slot] = ptsMicros;
        states.set(slot, READY);
        // Only the thread that removes a published slot owns it. Recycle superseded frames
        // immediately, even when rendering stalls or the timestamp wraps at a loop boundary.
        int previous = latest.getAndSet(slot);
        if (previous >= 0) states.set(previous, FREE);
    }

    /** Returns an acquired slot when conversion fails before it can be published. */
    public void releaseWritable(NativeImage image) {
        int slot = indexOf(image);
        states.compareAndSet(slot, WRITING, FREE);
    }

    public VideoFrame pollLatest() {
        int slot = latest.getAndSet(-1);
        if (slot < 0) return null;
        states.set(slot, RENDERING);
        return new VideoFrame(images[slot], ptsMicros[slot], slot);
    }

    public void release(VideoFrame frame) {
        states.compareAndSet(frame.slot(), RENDERING, FREE);
    }

    private int indexOf(NativeImage image) {
        for (int i = 0; i < images.length; i++) {
            if (images[i] == image) {
                return i;
            }
        }
        throw new IllegalArgumentException("Frame does not belong to this ring");
    }

    @Override
    public void close() {
        for (NativeImage image : images) {
            if (image != null) image.close();
        }
    }
}
