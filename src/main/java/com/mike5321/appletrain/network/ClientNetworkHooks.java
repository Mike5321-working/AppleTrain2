package com.mike5321.appletrain.network;

import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * Physical-side-safe bridge for all S2C network payload handlers so dedicated servers never load client classes.
 * The client implementation is bound in {@code AppleTrainClient}.
 */
public final class ClientNetworkHooks {
    private static volatile Handler handler = Handler.NO_OP;

    private ClientNetworkHooks() {
    }

    public static void setHandler(@NotNull Handler newHandler) {
        handler = newHandler;
    }

    public static void onSyncWorldState(@NotNull WorldStateKind kind, @NotNull CompoundTag data) {
        handler.onSyncWorldState(kind, data);
    }

    public static void onSyncPlayerState(int entityId, @NotNull PlayerStateKind kind, @NotNull CompoundTag data) {
        handler.onSyncPlayerState(entityId, kind, data);
    }

    public static void onSyncPlayerSkins(@NotNull UUID playerId, @NotNull Map<String, String> skins) {
        handler.onSyncPlayerSkins(playerId, skins);
    }

    public static void onSyncServerConfig(boolean enforceGameplayRestrictions, boolean allowFreeWeaponSkins) {
        handler.onSyncServerConfig(enforceGameplayRestrictions, allowFreeWeaponSkins);
    }

    public static void onShootMuzzle(@NotNull String shooterId) {
        handler.onShootMuzzle(shooterId);
    }

    public static void onPoisonOverlay(@NotNull String translationKey) {
        handler.onPoisonOverlay(translationKey);
    }

    public static void onGunDrop() {
        handler.onGunDrop();
    }

    public static void onTaskComplete() {
        handler.onTaskComplete();
    }

    public static void onAnnounceWelcome(int roleIndex, int killers, int targets) {
        handler.onAnnounceWelcome(roleIndex, killers, targets);
    }

    public static void onAnnounceEnding() {
        handler.onAnnounceEnding();
    }

    public interface Handler {
        Handler NO_OP = new Handler() {};

        default void onSyncWorldState(@NotNull WorldStateKind kind, @NotNull CompoundTag data) {
        }

        default void onSyncPlayerState(int entityId, @NotNull PlayerStateKind kind, @NotNull CompoundTag data) {
        }

        default void onSyncPlayerSkins(@NotNull UUID playerId, @NotNull Map<String, String> skins) {
        }

        default void onSyncServerConfig(boolean enforceGameplayRestrictions, boolean allowFreeWeaponSkins) {
        }

        default void onShootMuzzle(@NotNull String shooterId) {
        }

        default void onPoisonOverlay(@NotNull String translationKey) {
        }

        default void onGunDrop() {
        }

        default void onTaskComplete() {
        }

        default void onAnnounceWelcome(int roleIndex, int killers, int targets) {
        }

        default void onAnnounceEnding() {
        }
    }
}
