package com.mike5321.appletrain.early;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import java.io.BufferedInputStream;

final class StartupAudio {
    private static final Logger LOGGER = LoggerFactory.getLogger("AppleTrainEarlyDisplay");

    private StartupAudio() {}

    // Plays on a daemon thread so audio mixer setup never blocks early display or render threads.
    static void play(String name, float volume, long startTimeMillis, java.util.function.LongSupplier clockMillis) {
        if (volume <= 0f) return;
        Thread.ofPlatform().daemon().name("AppleTrain startup audio").start(() -> {
            Clip clip = null;
            try (var stream = new BufferedInputStream(StartupScene.resource(name));
                 AudioInputStream audio = AudioSystem.getAudioInputStream(stream)) {
                clip = AudioSystem.getClip();
                clip.open(audio);
                if (volume < 1f && clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    var gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    gain.setValue(Math.max(gain.getMinimum(), (float) (20.0 * Math.log10(volume))));
                }
                long offsetMicros = Math.max(0L, clockMillis.getAsLong() - startTimeMillis) * 1000L;
                if (offsetMicros >= clip.getMicrosecondLength()) {
                    clip.close();
                    return;
                }
                clip.setMicrosecondPosition(offsetMicros);
                clip.addLineListener(event -> {
                    if (event.getType() == LineEvent.Type.STOP) {
                        event.getLine().close();
                    }
                });
                clip.start();
            } catch (Exception e) {
                if (clip != null) clip.close();
                LOGGER.debug("Cannot play startup sound {}", name, e);
            }
        });
    }
}
