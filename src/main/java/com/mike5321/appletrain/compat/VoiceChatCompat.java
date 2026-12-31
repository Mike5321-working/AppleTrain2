package com.mike5321.appletrain.compat;

import net.neoforged.fml.loading.FMLLoader;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * Classload-safe facade over {@link TrainVoicePlugin}.
 * Never imports {@code de.maxhenkel.voicechat.*} so calling these methods when Simple Voice Chat
 * is absent is a zero-cost no-op without triggering {@link NoClassDefFoundError}.
 */
public final class VoiceChatCompat {
    private static final boolean VOICECHAT_LOADED;

    static {
        var modList = FMLLoader.getLoadingModList();
        VOICECHAT_LOADED = modList != null && modList.getModFileById("voicechat") != null;
    }

    private VoiceChatCompat() {
    }

    public static boolean isVoiceChatLoaded() {
        return VOICECHAT_LOADED;
    }

    public static boolean isVoiceChatActive() {
        return VOICECHAT_LOADED && !TrainVoicePlugin.isVoiceChatMissing();
    }

    public static boolean canCall(UUID player) {
        return VOICECHAT_LOADED && TrainVoicePlugin.canCall(player);
    }

    public static boolean connectCall(UUID caller, UUID receiver) {
        return VOICECHAT_LOADED && TrainVoicePlugin.connect(caller, receiver);
    }

    public static boolean isCallConnected(UUID caller, UUID receiver) {
        return VOICECHAT_LOADED && TrainVoicePlugin.linked(caller, receiver);
    }

    public static void endCall(UUID caller) {
        if (VOICECHAT_LOADED) {
            TrainVoicePlugin.disconnect(caller);
        }
    }

    public static void addPlayer(@NotNull UUID playerId) {
        if (VOICECHAT_LOADED) {
            TrainVoicePlugin.addPlayer(playerId);
        }
    }

    public static void resetPlayer(@NotNull UUID playerId) {
        if (VOICECHAT_LOADED) {
            TrainVoicePlugin.resetPlayer(playerId);
        }
    }
}
