package com.mike5321.appletrain.network;

import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;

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

    public static void onSyncServerConfig(boolean enforceGameplayRestrictions) {
        handler.onSyncServerConfig(enforceGameplayRestrictions);
    }

    public static void onShootMuzzle(@NotNull String shooterId) {
        handler.onShootMuzzle(shooterId);
    }

    public static void onPoisonOverlay(@NotNull String translationKey) {
        handler.onPoisonOverlay(translationKey);
    }

    public static void trunk(TrunkView view) {
        handler.trunk(view);
    }

    public static void openTelephone(OpenTelephonePayload payload) {
        handler.openTelephone(payload);
    }

    public static void onGunDrop() {
        handler.onGunDrop();
    }

    public static void onAnnounceWelcome(int roleIndex, int killers, int targets) {
        handler.onAnnounceWelcome(roleIndex, killers, targets);
    }

    public static void onLuggage(LuggagePayload payload) {
        handler.onLuggage(payload);
    }

    public static void onAnnounceEnding() {
        handler.onAnnounceEnding();
    }

    public static void onHostReport(CompoundTag data) {
        handler.onHostReport(data);
    }

    public interface Handler {
        default void onHostReport(CompoundTag data) {}
        Handler NO_OP = new Handler() {};

        default void onSyncWorldState(@NotNull WorldStateKind kind, @NotNull CompoundTag data) {
        }

        default void onSyncPlayerState(int entityId, @NotNull PlayerStateKind kind, @NotNull CompoundTag data) {
        }

        default void onSyncServerConfig(boolean enforceGameplayRestrictions) {
        }

        default void onShootMuzzle(@NotNull String shooterId) {
        }

        default void onPoisonOverlay(@NotNull String translationKey) {
        }

        default void trunk(TrunkView view) {}

        default void openTelephone(OpenTelephonePayload payload) {
        }

        default void onGunDrop() {
        }

        default void onAnnounceWelcome(int roleIndex, int killers, int targets) {
        }

        default void onLuggage(LuggagePayload payload) {
        }

        default void onAnnounceEnding() {
        }
    }
}
