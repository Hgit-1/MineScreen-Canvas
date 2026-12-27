package dev.minescreen.client.audio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;

import javax.sound.sampled.AudioFormat;

import dev.minescreen.client.compat.FfmpegProcessEnvironment;
import dev.minescreen.client.video.VideoSource;
import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

/** Neither Minecraft's sound executor nor the render thread should wait for a process pipe. */
public final class ProcessPcmAudioStream implements AudioStream {
    private static final AudioFormat FORMAT = new AudioFormat(48_000, 16, 2, true, false);
    private static final int CHUNK_BYTES = 24_576; // 128 ms; Channel primes four buffers.
    private final ArrayBlockingQueue<ByteBuffer> buffers = new ArrayBlockingQueue<>(8);
    private final Thread reader;
    private final long startMs;
    private boolean produced;
    private volatile boolean drained;
    private volatile Process process;
    private volatile boolean closed;
    private volatile boolean eof;
    private long submittedBuffers;
    private volatile Sample sample;

    ProcessPcmAudioStream(Path ffmpeg, VideoSource source, long positionMs, boolean loop) {
        startMs = positionMs;
        List<String> command = new ArrayList<>();
        command.add(ffmpeg.toString());
        command.addAll(List.of("-hide_banner", "-loglevel", "error", "-nostdin"));
        if (loop) command.addAll(List.of("-stream_loop", "-1"));
        if (positionMs > 0L) {
            command.addAll(List.of("-ss", String.format(Locale.ROOT, "%.3f", positionMs / 1000.0D)));
        }
        command.addAll(List.of("-i", source.ffmpegInput(), "-vn", "-sn", "-dn", "-ac", "2",
                "-af", "aresample=48000:async=1:first_pts=0", "-f", "s16le", "pipe:1"));
        reader = Thread.ofPlatform().daemon(true).name("minescreen-ffmpeg-audio")
                .start(() -> decode(ffmpeg, command));
    }

    private void decode(Path ffmpeg, List<String> command) {
        try {
            if (closed) return;
            process = FfmpegProcessEnvironment.configure(new ProcessBuilder(command), ffmpeg)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try (InputStream input = process.getInputStream()) {
                while (!closed) {
                    byte[] bytes = input.readNBytes(CHUNK_BYTES);
                    if (bytes.length == 0) break;
                    buffers.put(ByteBuffer.allocateDirect(bytes.length).put(bytes).flip());
                    produced = true;
                }
            }
        } catch (IOException ignored) {
            // No audio track, inaccessible input, or the session was closed during a read.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            eof = true;
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    boolean ready() {
        return buffers.size() >= 4 || eof;
    }

    boolean unavailable() {
        return closed || (eof && !produced);
    }

    @Override
    public AudioFormat getFormat() {
        return FORMAT;
    }

    @Override
    public ByteBuffer read(int capacity) {
        if (closed) return null;
        ByteBuffer result = buffers.poll();
        if (result != null) {
            submittedBuffers++;
        } else if (eof) {
            drained = true;
        }
        return result;
    }

    boolean interruptedPlayback() {
        return closed && sample != null && !drained;
    }

    /** Called on the sound executor, after Channel has finished changing its OpenAL queue. */
    public void observePlayback(int source) {
        if (closed) return;
        int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
        if (state != AL10.AL_PLAYING && state != AL10.AL_PAUSED) return;
        int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
        // AL_SAMPLE_OFFSET is relative to the start of the entire queue, not the newest read.
        // Only the final chunk can be short, and it cannot precede another playing buffer.
        long removedFrames = (submittedBuffers - queued) * (CHUNK_BYTES / FORMAT.getFrameSize());
        long frames = removedFrames + AL10.alGetSourcei(source, AL11.AL_SAMPLE_OFFSET);
        long now = System.nanoTime();
        boolean playing = state == AL10.AL_PLAYING;
        long measured = frames / 48L;
        Sample previous = sample;
        if (playing && previous != null && previous.playing) {
            // OpenAL advances in mixer blocks. Slew small errors rather than making consecutive
            // video frames alternate between a short and a long presentation interval.
            long predicted = previous.positionMs + Math.round((now - previous.nanoTime) / 1_000_000.0D);
            long error = measured - predicted;
            if (Math.abs(error) < 50L) measured = predicted + Math.clamp(error, -1L, 1L);
        }
        sample = new Sample(measured, now, playing);
    }

    long playedMs() {
        Sample current = sample;
        if (current == null || closed) return -1L;
        long elapsed = current.playing ? (System.nanoTime() - current.nanoTime) / 1_000_000L : 0L;
        return startMs + current.positionMs + Math.clamp(elapsed, 0L, 100L);
    }

    private record Sample(long positionMs, long nanoTime, boolean playing) {}

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        reader.interrupt();
        Process current = process;
        if (current != null && current.isAlive()) current.destroyForcibly();
        buffers.clear();
    }
}
