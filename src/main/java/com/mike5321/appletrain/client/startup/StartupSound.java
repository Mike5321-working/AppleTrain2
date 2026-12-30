package com.mike5321.appletrain.client.startup;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import java.io.BufferedInputStream;

final class StartupSound {
    private StartupSound() {}

    // The Minecraft sound engine may not be ready yet. Never open a mixer on the render thread.
    static void play(String name, float volume, long startTime) {
        if (volume <= 0) return;
        Thread.ofPlatform().daemon().name("AppleTrain startup audio").start(() -> {
            Clip clip = null;
            try (var stream = new BufferedInputStream(StartupAnimation.resource(name));
                 AudioInputStream audio = AudioSystem.getAudioInputStream(stream)) {
                clip = AudioSystem.getClip();
                clip.open(audio);
                if (volume < 1) {
                    var gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    gain.setValue(Math.max(gain.getMinimum(), (float) (20 * Math.log10(volume))));
                }
                long offset = Math.max(0, Util.getMillis() - startTime) * 1000;
                if (offset >= clip.getMicrosecondLength()) {
                    clip.close();
                    return;
                }
                clip.setMicrosecondPosition(offset);
                clip.addLineListener(event -> {
                    if (event.getType() == LineEvent.Type.STOP) event.getLine().close();
                });
                clip.start();
            } catch (Exception e) {
                if (clip != null) clip.close();
                LogUtils.getLogger().debug("Cannot play startup sound {}", name, e);
            }
        });
    }
}
