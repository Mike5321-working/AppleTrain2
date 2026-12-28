package com.mike5321.appletrain.util;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Physical-side-safe bridge for client-only callbacks invoked from common Block, BlockEntity, Item, and State classes.
 * Replaces Wathe's self-mixins (BeveragePlateBlockEntityMixin, TrimmedBedBlockEntityMixin, NoteItemMixin)
 * and prevents dedicated server classloading of net.minecraft.client.* classes.
 */
public final class ClientHooks {
    private static volatile Handler handler = Handler.NO_OP;

    private ClientHooks() {
    }

    public static void setHandler(@NotNull Handler newHandler) {
        handler = newHandler;
    }

    public static void onBeveragePlateClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable String poisoner) {
        handler.onBeveragePlateClientTick(level, pos, state, poisoner);
    }

    public static void onTrimmedBedClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, boolean hasScorpion, @Nullable UUID poisoner) {
        handler.onTrimmedBedClientTick(level, pos, state, hasScorpion, poisoner);
    }

    public static void openNoteScreen(@NotNull Player player) {
        handler.openNoteScreen(player);
    }

    public static void onPistolShootClient(@NotNull Player player, @NotNull ItemStack stack, GunKind kind, int targetEntityId) {
        handler.onPistolShootClient(player, stack, kind, targetEntityId);
    }

    public static void onKnifeStabClient(@NotNull Player player, @NotNull Entity target) {
        handler.onKnifeStabClient(player, target);
    }

    public static @Nullable String getClientWeaponSkin(@NotNull UUID ownerUuid, @NotNull String itemPath) {
        return handler.getClientWeaponSkin(ownerUuid, itemPath);
    }

    public static void sendSetWeaponSkin(@NotNull String itemPath, @NotNull String skinName) {
        handler.sendSetWeaponSkin(itemPath, skinName);
    }

    public static boolean isAllowFreeWeaponSkins() {
        return handler.isAllowFreeWeaponSkins();
    }

    public enum GunKind {
        PISTOL,
        REVOLVER,
        DERRINGER
    }

    public interface Handler {
        Handler NO_OP = new Handler() {};

        default void onBeveragePlateClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable String poisoner) {
        }

        default void onTrimmedBedClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, boolean hasScorpion, @Nullable UUID poisoner) {
        }

        default void openNoteScreen(@NotNull Player player) {
        }

        default void onPistolShootClient(@NotNull Player player, @NotNull ItemStack stack, GunKind kind, int targetEntityId) {
        }

        default void onKnifeStabClient(@NotNull Player player, @NotNull Entity target) {
        }

        default @Nullable String getClientWeaponSkin(@NotNull UUID ownerUuid, @NotNull String itemPath) {
            return null;
        }

        default void sendSetWeaponSkin(@NotNull String itemPath, @NotNull String skinName) {
        }

        default boolean isAllowFreeWeaponSkins() {
            return true;
        }
    }
}
