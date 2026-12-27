package dev.minescreen.client.audio;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import dev.minescreen.ScreenGroup;
import dev.minescreen.client.video.VideoSource;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;

/** Positional OpenAL owner for the process-based FFmpeg compatibility backend. */
public final class ExternalPositionalVideoAudio implements AutoCloseable {
    private final Path ffmpeg;
    private final VideoSource source;
    private final boolean loop;
    private float volume;
    private volatile ProcessPcmAudioStream stream;
    private VideoAudioSound sound;
    private long startedNanos;
    private boolean unavailable;
    private boolean retriedUnderrun;

    public ExternalPositionalVideoAudio(Path ffmpeg, VideoSource source, boolean loop,
            float volume) {
        this.ffmpeg = ffmpeg;
        this.source = source;
        this.loop = loop;
        this.volume = clamp(volume);
    }

    public void tick(ScreenGroup group, boolean shouldPlay, long positionMs) {
        if (!shouldPlay || volume <= 0.0F || muted()) {
            stopPlayback();
            return;
        }
        if (unavailable) return;
        if (stream != null && stream.interruptedPlayback() && !retriedUnderrun) {
            // Channel can be released on a device change or a long stall. Re-prime once at
            // the current picture; never turn a missing/short audio track into a restart loop.
            retriedUnderrun = true;
            stopPlayback();
        }
        if (stream == null) {
            startedNanos = System.nanoTime();
            stream = new ProcessPcmAudioStream(ffmpeg, source, positionMs, loop);
        }
        // No track or no streaming source available: let video run on its own clock.
        if (stream.unavailable() || (buffering()
                && System.nanoTime() - startedNanos > TimeUnit.SECONDS.toNanos(3))) {
            unavailable = true;
            stopPlayback();
        } else if (sound == null && stream.ready()) {
            sound = new VideoAudioSound(group, volume, stream);
            Minecraft.getInstance().getSoundManager().play(sound);
        } else if (sound != null) {
            sound.update(group, volume);
        }
    }

    private static boolean muted() {
        var options = Minecraft.getInstance().options;
        return options.getSoundSourceVolume(SoundSource.MASTER) <= 0.0F
                || options.getSoundSourceVolume(SoundSource.RECORDS) <= 0.0F;
    }

    public boolean buffering() {
        return stream != null && clockMs() < 0;
    }

    public long clockMs() {
        ProcessPcmAudioStream current = stream;
        return current == null ? -1L : current.playedMs();
    }

    public void seek() {
        stopPlayback();
        unavailable = false;
        retriedUnderrun = false;
    }

    public void setVolume(float volume) {
        this.volume = clamp(volume);
        if (sound != null && !sound.isStopped()) sound.setBaseVolume(this.volume);
        if (this.volume <= 0.0F) stopPlayback();
    }

    private void stopPlayback() {
        if (sound != null) {
            sound.stopNow();
            Minecraft.getInstance().getSoundManager().stop(sound);
            sound = null;
        }
        if (stream != null) {
            stream.close();
            stream = null;
        }
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    @Override
    public void close() {
        stopPlayback();
    }
}
