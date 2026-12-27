package dev.minescreen.client.video;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Integration probe for the real FFmpeg pipe, including odd chroma dimensions. */
public final class ExternalFfmpegVideoProbe {
    private ExternalFfmpegVideoProbe() {
    }

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 3) {
            throw new IllegalArgumentException("Usage: <ffmpeg> <ffprobe> <local-mp4>");
        }
        Path ffmpeg = executable(arguments[0]);
        Path ffprobe = executable(arguments[1]);
        Path media = Path.of(arguments[2]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(media)) throw new IllegalArgumentException("Missing MP4: " + media);
        VideoSource source = new VideoSource(media.toString(), VideoSource.Kind.LOCAL_FILE, media);
        AtomicLong audio = new AtomicLong(-1L);
        try (FrameRingBuffer ring = new FrameRingBuffer(321, 181);
                ExternalFfmpegVideoDecoder decoder = new ExternalFfmpegVideoDecoder(source, ring,
                        ffmpeg, ffprobe, 321, 181, 15)) {
            decoder.setPlaybackClock(audio::get);
            decoder.setPaused(true);
            decoder.start();
            long first = awaitFrame(decoder, ring, 20L, 0L);
            if (!decoder.hasCurrentFrame()) throw new AssertionError("Paused open has no current frame");
            for (int i = 0; i < 12; i++) {
                decoder.setTargetFps(i % 2 == 0 ? 10 : 15);
                if (!decoder.hasCurrentFrame()) throw new AssertionError("Distance change discarded current frame");
            }
            decoder.seek(1_000L);
            long sought = awaitFrame(decoder, ring, 20L, 900L);
            Thread.sleep(200L);
            if (decoder.positionMs() != sought || ring.pollLatest() != null) {
                throw new AssertionError("Paused seek must publish only one frame");
            }
            audio.set(sought);
            decoder.setPaused(false);
            if (decoder.durationMs() > 2_000L) {
                Thread.sleep(250L);
                if (decoder.positionMs() != sought) throw new AssertionError("Ran ahead of buffered audio");
                // Leave room for the output cadence: 24 FPS at a 15 FPS limit uses 12 FPS
                // (83.33 ms steps), so the first frame past +400 ms may be at +416 ms.
                audio.set(sought + 450L);
                // Leave the first few frames unconsumed, as during a slow render tick.
                long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
                while (decoder.positionMs() < sought + 400L && System.nanoTime() < until) {
                    Thread.sleep(10L);
                }
                long latest = awaitFrame(decoder, ring, 2L, sought + 400L);
                if (latest < sought + 400L) {
                    throw new AssertionError("Slow renderer got stale frame: " + latest);
                }
            }
            if (decoder.durationMs() <= 0L) {
                throw new AssertionError("ffprobe returned no positive duration");
            }
            audio.set(-1L);
            decoder.seek(decoder.durationMs());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20L);
            while (!decoder.ended() && decoder.errorMessage() == null && System.nanoTime() < deadline) {
                Thread.sleep(10L);
            }
            if (!decoder.ended()) throw new AssertionError("End seek failed: " + decoder.errorMessage());
            decoder.seek(0L);
            long replay = awaitFrame(decoder, ring, 10L, 0L);
            if (replay > 200L) throw new AssertionError("Stale frame after replay: " + replay);
            System.out.printf("externalFfmpegProbe=passed firstMs=%d soughtMs=%d durationMs=%d%n",
                    first, sought, decoder.durationMs());
        }
    }

    private static long awaitFrame(ExternalFfmpegVideoDecoder decoder, FrameRingBuffer ring,
            long timeoutSeconds, long minimumPtsMs) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            VideoFrame frame = ring.pollLatest();
            if (frame != null) {
                try {
                    long pts = frame.ptsMicros() / 1000L;
                    if (pts >= minimumPtsMs) return pts;
                } finally {
                    ring.release(frame);
                }
            }
            if (decoder.errorMessage() != null) {
                throw new IllegalStateException(decoder.errorMessage());
            }
            Thread.sleep(10L);
        }
        throw new IllegalStateException("No external FFmpeg frame within timeout; positionMs="
                + decoder.positionMs() + ", decodedFrames=" + decoder.decodedFrames()
                + ", ended=" + decoder.ended() + ", error=" + decoder.errorMessage());
    }

    private static Path executable(String value) {
        Path path = Path.of(value).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) throw new IllegalArgumentException("Missing program: " + path);
        return path;
    }
}
