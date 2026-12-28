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
