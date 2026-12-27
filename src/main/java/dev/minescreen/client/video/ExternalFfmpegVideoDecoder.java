package dev.minescreen.client.video;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;

import com.mojang.blaze3d.platform.NativeImage;
import dev.minescreen.client.compat.FfmpegProcessEnvironment;
import org.lwjgl.system.MemoryUtil;

/**
 * Emergency decoder backed by an already-installed ffmpeg/ffprobe pair. The worker owns the
 * process and writes only complete RGBA frames to the existing three-slot ring; it never calls
 * Minecraft or OpenGL APIs.
 */
final class ExternalFfmpegVideoDecoder implements AutoCloseable {
    private final VideoSource source;
    private final FrameRingBuffer ring;
    private final Path ffmpeg;
    private final Path ffprobe;
    private final int canvasWidth;
    private final int canvasHeight;
    private double outputScale = 1.0D;
    private final Object processLock = new Object();
    /**
     * A versioned restart command prevents a seek from being consumed by both the process-reader
     * loop and the outer lifecycle loop. Only the lifecycle loop acknowledges a version; newer
     * commands therefore cannot be mistaken for a normal end-of-file when a process is destroyed.
     */
    private final AtomicReference<RestartRequest> restartRequest =
            new AtomicReference<>(new RestartRequest(0L, -1L));
    private LongSupplier playbackClock = () -> -1L;
    private volatile int targetFps;
    private int throughputFps;
    private double sourceFps;
    private volatile boolean loop;
    private volatile boolean paused;
    private volatile boolean running = true;
    private volatile boolean ended;
    private volatile long positionMs;
    private volatile long durationMs;
    private volatile long decodedFrames;
    private volatile long readySequence = -1L;
    private volatile String errorMessage;
    private volatile Process process;
    private Thread thread;

    ExternalFfmpegVideoDecoder(VideoSource source, FrameRingBuffer ring, Path ffmpeg, Path ffprobe,
            int width, int height, int maxFps) {
        this.source = source;
        this.ring = ring;
        this.ffmpeg = ffmpeg;
        this.ffprobe = ffprobe;
        canvasWidth = width;
        canvasHeight = height;
        throughputFps = targetFps = Math.max(1, Math.min(30, maxFps));
    }

    void setPlaybackClock(LongSupplier playbackClock) {
        this.playbackClock = playbackClock;
    }

    void start() {
        if (thread != null) {
            return;
        }
        thread = new Thread(this::run, "minescreen-system-ffmpeg");
        thread.setDaemon(true);
        thread.start();
    }

    void setLoop(boolean loop) {
        this.loop = loop;
    }

    void setPaused(boolean paused) {
        this.paused = paused;
    }

    void setTargetFps(int fps) {
        // Distance is a presentation budget, not a seek. Keep the pipe and audio timeline alive.
        targetFps = Math.clamp(fps, 1, 30);
    }

    void seek(long targetMs) {
        requestRestart(Math.max(0L, targetMs));
    }

    long positionMs() {
        RestartRequest request = restartRequest.get();
        return readySequence == request.sequence() ? positionMs : Math.max(0L, request.positionMs());
    }

    boolean hasCurrentFrame() {
        return readySequence == restartRequest.get().sequence();
    }

    long durationMs() {
        return durationMs;
    }

    long decodedFrames() {
        return decodedFrames;
    }

    boolean ended() {
        return ended;
    }

    String errorMessage() {
        return errorMessage;
    }

    private void run() {
        durationMs = probeDuration();
        RestartRequest acknowledged = restartRequest.get();
        long acknowledgedSequence = acknowledged.sequence();
        long startMs = Math.max(0L, acknowledged.positionMs());
        while (running) {
            RestartRequest pending = restartRequest.get();
            if (pending.sequence() != acknowledgedSequence) {
                acknowledgedSequence = pending.sequence();
                startMs = Math.max(0L, pending.positionMs());
                ended = false;
            }
            // Keep a completed session seekable without relaunching FFmpeg on every tick.
            if (ended) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50L));
                continue;
            }
            try {
                if (durationMs > 0 && source.kind() == VideoSource.Kind.LOCAL_FILE) {
                    if (loop) startMs %= durationMs;
                    // A saved end timestamp may be just beyond the last decodable video frame.
                    long tailMs = Math.max(100L, (1000L + targetFps - 1) / targetFps);
                    startMs = Math.min(startMs, Math.max(0L, durationMs - tailMs));
                }
                DecodeResult result = decodeProcess(startMs, acknowledgedSequence);
                if (!running) {
                    break;
                }
                pending = restartRequest.get();
                if (pending.sequence() != acknowledgedSequence) {
                    acknowledgedSequence = pending.sequence();
                    startMs = Math.max(0L, pending.positionMs());
                    ended = false;
                    continue;
                }
                if (result == DecodeResult.END && loop) {
                    startMs = 0L;
                    ended = false;
                    continue;
                }
                if (result == DecodeResult.END) {
                    ended = true;
                }
                if (result == DecodeResult.RESTART) {
                    startMs = positionMs;
                }
            } catch (Throwable failure) {
                pending = restartRequest.get();
                if (running && pending.sequence() == acknowledgedSequence) {
                    errorMessage = failure.getMessage() == null
                            ? failure.getClass().getSimpleName() : failure.getMessage();
                    break;
                }
                acknowledgedSequence = pending.sequence();
                startMs = Math.max(0L, pending.positionMs());
                ended = false;
            }
        }
        stopProcess();
    }

    private DecodeResult decodeProcess(long startMs, long commandSequence)
            throws IOException, InterruptedException {
        int width = Math.max(1, (int) Math.round(canvasWidth * outputScale));
        int height = Math.max(1, (int) Math.round(canvasHeight * outputScale));
        double fps = PlaybackTiming.outputRate(sourceFps, throughputFps);
        PlaybackTiming timing = new PlaybackTiming();
        List<String> command = new ArrayList<>();
        command.add(ffmpeg.toString());
        command.addAll(List.of("-hide_banner", "-loglevel", "error", "-nostdin"));
        boolean local = source.kind() == VideoSource.Kind.LOCAL_FILE;
        boolean continuous = local && loop && durationMs > 0L;
        if (continuous) command.addAll(List.of("-stream_loop", "-1"));
        // Seek a local MP4 via its index instead of scaling every frame from the beginning.
        String seconds = String.format(Locale.ROOT, "%.3f", startMs / 1000.0D);
        if (local && startMs > 0L) command.addAll(List.of("-ss", seconds));
        command.addAll(List.of("-i", source.ffmpegInput()));
        if (!local && startMs > 0L) command.addAll(List.of("-ss", seconds));
        // pad rounds subsampled dimensions down. Work on an even canvas, then crop exactly
        // so odd-sized screens (e.g. a 33% preset) keep the correct pipe frame boundaries.
        int evenWidth = (width + 1) & ~1;
        int evenHeight = (height + 1) & ~1;
        String crop = width == evenWidth && height == evenHeight ? ""
                : ",crop=" + width + ":" + height + ":0:0:exact=1";
        command.addAll(List.of("-an", "-sn", "-dn", "-vf",
                "fps=" + fps + ":start_time=0,scale=" + evenWidth + ":" + evenHeight
                        + ":force_original_aspect_ratio=decrease:flags=bilinear:out_color_matrix=bt601:out_range=tv,"
                        + "pad=" + evenWidth + ":" + evenHeight + ":(ow-iw)/2:(oh-ih)/2:black" + crop,
                "-threads:v", "1", "-pix_fmt", "yuv420p", "-f", "rawvideo", "pipe:1"));
        Process current;
        synchronized (processLock) {
            if (!running || restartRequest.get().sequence() != commandSequence) {
                return DecodeResult.RESTART;
            }
            current = FfmpegProcessEnvironment.configure(new ProcessBuilder(command), ffmpeg)
                    .start();
            process = current;
        }
        StringBuilder errors = new StringBuilder();
        Thread errorThread = Thread.ofPlatform().daemon(true).name("minescreen-ffmpeg-errors")
                .start(() -> drainErrors(current.getErrorStream(), errors));
        // A Windows anonymous pipe otherwise has to carry 249 MB/s of RGBA at 1080p30.
        int rgbaBytes = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        ByteBuffer bytes = MemoryUtil.memAlloc(Yuv420.size(width, height));
        long frameIndex = 0L;
        long clockStart = System.nanoTime();
        try (ReadableByteChannel output = Channels.newChannel(current.getInputStream())) {
            while (running && restartRequest.get().sequence() == commandSequence) {
                // Drain the pipe one frame ahead. Waiting before reading would add the variable
                // transfer time of a multi-megabyte frame to every presentation deadline.
                bytes.clear();
                while (bytes.hasRemaining()) {
                    int count = output.read(bytes);
                    if (count < 0) {
                        break;
                    }
                }
                if (bytes.hasRemaining() || !running || restartRequest.get().sequence() != commandSequence) break;
                long ptsMs = startMs + (long) (frameIndex * 1000.0D / fps);
                if (continuous) ptsMs %= durationMs;
                // Finish the expensive colour conversion before the deadline, not after it.
                NativeImage target = PlaybackTiming.present(frameIndex, fps, targetFps)
                        ? ring.acquireWritable(width, height) : null;
                if (target != null) {
                    ByteBuffer rgba = MemoryUtil.memByteBuffer(NativeImageAccess.address(target), rgbaBytes);
                    Yuv420.toRgba(bytes.flip(), rgba, width, height);
                }
                if (frameIndex == 0L) {
                    // A paused open or seek still presents exactly one frame.
                    clockStart = System.nanoTime();
                } else {
                    long offset = (long) (frameIndex * 1_000_000_000.0D / fps);
                    while (running && restartRequest.get().sequence() == commandSequence) {
                        if (paused) {
                            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10L));
                            clockStart = System.nanoTime() - offset;
                            continue;
                        }
                        long now = System.nanoTime();
                        long audioMs = playbackClock.getAsLong();
                        long remaining = clockStart + offset - now;
                        if (audioMs >= 0L) {
                            long delay = PlaybackTiming.delayMs(ptsMs, audioMs, loop ? durationMs : 0L);
                            remaining = TimeUnit.MILLISECONDS.toNanos(delay);
                            // Keep the fallback clock aligned if the user mutes the sound mid-frame.
                            clockStart = now + remaining - offset;
                        }
                        if (remaining <= 0L) {
                            // A pipe that cannot carry the requested rate will never catch up
                            // by discarding RGBA textures after reading them. Thin at FFmpeg.
                            long lagMs = TimeUnit.NANOSECONDS.toMillis(-remaining);
                            int sustainable = timing.sustainableFps((int) Math.ceil(fps), offset / 1_000_000L, lagMs);
                            if (local && durationMs > 0L && sustainable < fps
                                    && (continuous || ptsMs + lagMs < durationMs - 500L)) {
                                synchronized (processLock) {
                                    if (running && restartRequest.get().sequence() == commandSequence) {
                                        double next = PlaybackTiming.reducedScale(canvasWidth, canvasHeight,
                                                outputScale, sustainable, fps);
                                        if (next < outputScale) outputScale = next;
                                        else throughputFps = sustainable;
                                        requestRestart((ptsMs + lagMs) % durationMs);
                                    }
                                }
                            }
                            break;
                        }
                        LockSupport.parkNanos(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(10L)));
                    }
                }
                synchronized (processLock) {
                    if (!running || restartRequest.get().sequence() != commandSequence) {
                        if (target != null) ring.releaseWritable(target);
                        break;
                    }
                    if (target != null) {
                        ring.publish(target, ptsMs * 1000L);
                        positionMs = ptsMs;
                        decodedFrames++;
                        readySequence = commandSequence;
                    }
                }
                frameIndex++;
            }
        } finally {
            MemoryUtil.memFree(bytes);
            if (!running || restartRequest.get().sequence() != commandSequence) current.destroy();
            if (!current.waitFor(500L, TimeUnit.MILLISECONDS)) {
                current.destroyForcibly().waitFor();
            }
            errorThread.join(250L);
            synchronized (processLock) {
                if (process == current) {
                    process = null;
                }
            }
        }
        if (restartRequest.get().sequence() != commandSequence || !running) {
            return DecodeResult.RESTART;
        }
        int exit = current.exitValue();
        if (exit != 0 || frameIndex == 0L) {
            String reason = errors.toString().trim();
            if (reason.isBlank()) reason = "no complete video frame (exit " + exit + ")";
            throw new IOException("System FFmpeg: " + reason);
        }
        return DecodeResult.END;
    }

    private long probeDuration() {
        Process probe = null;
        try {
            probe = FfmpegProcessEnvironment.configure(new ProcessBuilder(List.of(
                    ffprobe.toString(), "-v", "error", "-select_streams", "v:0", "-show_entries",
                    "stream=width,height,avg_frame_rate:stream_side_data=rotation:format=duration",
                    "-of", "default=nw=1", source.ffmpegInput()))
                    .redirectErrorStream(true), ffprobe).start();
            if (!probe.waitFor(8L, TimeUnit.SECONDS)) {
                probe.destroyForcibly();
                return 0L;
            }
            String value = new String(probe.getInputStream().readNBytes(256), StandardCharsets.UTF_8)
                    .trim();
            long duration = 0L;
            int width = 0, height = 0, rotation = 0;
            for (String line : value.lines().toList()) {
                if (line.startsWith("width=")) width = Integer.parseInt(line.substring(6));
                else if (line.startsWith("height=")) height = Integer.parseInt(line.substring(7));
                else if (line.startsWith("rotation=")) rotation = Integer.parseInt(line.substring(9));
                else if (line.startsWith("avg_frame_rate=")) {
                    String[] ratio = line.substring(15).split("/");
                    if (ratio.length == 2) sourceFps = Double.parseDouble(ratio[0]) / Double.parseDouble(ratio[1]);
                } else if (line.startsWith("duration=")) {
                    duration = Math.max(0L, Math.round(Double.parseDouble(line.substring(9)) * 1000.0D));
                }
            }
            // FFmpeg autorotates before applying our scale filter.
            boolean swap = Math.abs(rotation % 180) == 90;
            outputScale = PlaybackTiming.nativeScale(canvasWidth, canvasHeight,
                    swap ? height : width, swap ? width : height);
            return duration;
        } catch (IOException | InterruptedException | NumberFormatException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return 0L;
        } finally {
            if (probe != null && probe.isAlive()) {
                probe.destroyForcibly();
            }
        }
    }

    private static void drainErrors(InputStream input, StringBuilder target) {
        try (input) {
            byte[] bytes = input.readNBytes(8192);
            target.append(new String(bytes, StandardCharsets.UTF_8).replace('\r', ' ')
                    .replace('\n', ' '));
        } catch (IOException ignored) {
        }
    }

    private void stopProcess() {
        synchronized (processLock) {
            Process current = process;
            if (current != null) {
                current.destroy();
            }
        }
    }

    private void requestRestart(long targetMs) {
        synchronized (processLock) {
            restartRequest.updateAndGet(previous ->
                    new RestartRequest(previous.sequence() + 1L, Math.max(0L, targetMs)));
            ended = false;
            VideoFrame stale = ring.pollLatest();
            if (stale != null) ring.release(stale);
            Process current = process;
            if (current != null) {
                current.destroy();
            }
        }
    }

    @Override
    public void close() {
        running = false;
        stopProcess();
        Thread current = thread;
        if (current != null && current != Thread.currentThread()) {
            try {
                current.join(1500L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private enum DecodeResult {
        END,
        RESTART
    }

    private record RestartRequest(long sequence, long positionMs) {
    }
}
