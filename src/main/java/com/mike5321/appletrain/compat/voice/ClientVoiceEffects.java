package com.mike5321.appletrain.compat.voice;

import com.mike5321.appletrain.compat.voice.VoiceFilter.Path;
import com.mike5321.appletrain.config.ClientConfig;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Only loaded by the SVC plugin on physical clients. No audio thread ever reads the world. */
public final class ClientVoiceEffects {
    private final Map<UUID, Channel> channels = new ConcurrentHashMap<>();
    private volatile Map<UUID, Path> paths = Map.of();
    private volatile boolean connected;
    private ClientLevel lastLevel;

    private static final class Channel {
        final UUID speaker;
        final VoiceFilter filter;
        volatile long lastFrame;

        Channel(UUID speaker, Path initial) {
            this.speaker = speaker;
            this.filter = new VoiceFilter(initial);
            this.lastFrame = System.nanoTime();
        }
    }

    private ClientVoiceEffects() {}

    public static void register(EventRegistration registration) {
        ClientVoiceEffects effects = new ClientVoiceEffects();
        registration.registerEvent(ClientReceiveSoundEvent.EntitySound.class, effects::receive);
        registration.registerEvent(ClientVoicechatConnectionEvent.class, event -> {
            effects.clear();
            effects.connected = event.isConnected();
        });
        NeoForge.EVENT_BUS.addListener(effects::tick);
        NeoForge.EVENT_BUS.addListener(effects::logout);
    }

    private void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        connected = false;
        lastLevel = null;
        clear();
    }

    private void clear() {
        paths = Map.of();
        channels.clear();
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        boolean changed = level != lastLevel;
        if (changed) {
            clear();
            lastLevel = level;
        }
        if (!connected || level == null || mc.player == null || mc.player.isSpectator()
                || !ClientConfig.isVoiceOcclusionEnabled()) {
            if (!paths.isEmpty() || !channels.isEmpty()) {
                clear();
            }
            return;
        }
        if (mc.isPaused() || (!changed && (mc.player.tickCount & 1) != 0)) {
            return;
        }

        VoiceOcclusion geometry = null;
        Map<UUID, Path> next = new HashMap<>();
        for (Player player : level.players()) {
            if (player == mc.player || player.isSpectator() || player.isRemoved()) {
                continue;
            }
            if (geometry == null) {
                geometry = new VoiceOcclusion(level, mc.player.getEyePosition());
            }
            next.put(player.getUUID(), geometry.to(player.getEyePosition()));
        }
        paths = Map.copyOf(next);
        // Packet loss or a despawn can also end a transmission without an empty frame.
        long now = System.nanoTime();
        channels.values().removeIf(ch -> !next.containsKey(ch.speaker) || now - ch.lastFrame > 2_000_000_000L);
    }

    private void receive(ClientReceiveSoundEvent.EntitySound event) {
        short[] samples = event.getRawAudio();
        UUID id = event.getId();
        UUID speaker = event.getEntityId();
        Path path = paths.get(speaker);
        if (samples == null || samples.length == 0 || path == null) {
            channels.remove(id);
            return;
        }
        // SVC serializes frames within a channel, but different speakers run concurrently.
        Channel channel = channels.get(id);
        if (channel == null || !channel.speaker.equals(speaker)) {
            if (path == Path.CLEAR) {
                channels.remove(id);
                return;
            }
            channel = new Channel(speaker, path);
            channels.put(id, channel);
        }
        channel.lastFrame = System.nanoTime();
        event.setRawAudio(channel.filter.apply(samples, path));
    }
}
