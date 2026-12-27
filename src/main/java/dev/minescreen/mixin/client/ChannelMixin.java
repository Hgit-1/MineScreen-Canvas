package dev.minescreen.mixin.client;

import com.mojang.blaze3d.audio.Channel;
import dev.minescreen.client.audio.ProcessPcmAudioStream;
import net.minecraft.client.sounds.AudioStream;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Channel.class)
abstract class ChannelMixin {
    @Shadow @Final private int source;
    @Shadow private AudioStream stream;

    @Inject(method = {"play", "updateStream"}, at = @At("TAIL"))
    private void minescreen$samplePlayback(CallbackInfo callback) {
        if (stream instanceof ProcessPcmAudioStream pcm) pcm.observePlayback(source);
    }
}
