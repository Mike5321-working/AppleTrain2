package com.mike5321.appletrain.game;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Modular bridge connecting Phase 1 blocks/items/entities to the Phase 2/3 state & gameplay engine.
 * Provides safe defaults during Phase 1 creative/world testing before Phase 2/3 binds the full game loop.
 */
public final class GameplayHooks {
    private static volatile Handler handler = Handler.DEFAULT;

    private GameplayHooks() {
    }

    public static void setHandler(@NotNull Handler newHandler) {
        handler = newHandler;
    }

    public static boolean isTrainMoving(@NotNull Level level) {
        return handler.isTrainMoving(level);
    }

    public static boolean isGameRunning(@NotNull Level level) {
        return handler.isGameRunning(level);
    }

    public static boolean canOpenLockedDoor(@NotNull Player player) {
        return handler.canOpenLockedDoor(player);
    }

    public static boolean isPlayerAliveAndSurvival(@Nullable Player player) {
        return handler.isPlayerAliveAndSurvival(player);
    }

    public static boolean isPlayerSpectatingOrCreative(@Nullable Player player) {
        return handler.isPlayerSpectatingOrCreative(player);
    }

    public static boolean tryStartGameFromHorn(@NotNull ServerLevel level, @NotNull Player player) {
        return handler.tryStartGameFromHorn(level, player);
    }

    public static void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer, @NotNull ResourceLocation reason) {
        handler.killPlayer(victim, spawnBody, killer, reason);
    }

    public static void onPlayerDrankCocktail(@NotNull Player player) {
        handler.onPlayerDrankCocktail(player);
    }

    public static int getPsychoTicks(@NotNull Player player) {
        return handler.getPsychoTicks(player);
    }

    public static void toggleCreativePsycho(@NotNull Player player) {
        handler.toggleCreativePsycho(player);
    }

    public static @NotNull String getWeaponSkinName(@NotNull net.minecraft.world.item.ItemStack stack) {
        return handler.getWeaponSkinName(stack);
    }

    public static void setWeaponSkinName(@NotNull Player player, @NotNull net.minecraft.world.item.ItemStack stack, @NotNull String skinName) {
        handler.setWeaponSkinName(player, stack, skinName);
    }

    public static String[] getPlayerNoteLines(@NotNull Player player) {
        return handler.getPlayerNoteLines(player);
    }

    public static boolean isPlayerNoteSet(@NotNull Player player) {
        return handler.isPlayerNoteSet(player);
    }

    public static int getItemCooldownTicks(@NotNull net.minecraft.world.item.Item item) {
        return handler.getItemCooldownTicks(item);
    }

    public static int getDoorAutoCloseTicks() {
        return 5 * 20;
    }

    public static int getJammedDoorTicks() {
        return 60 * 20;
    }

    public static int getFirecrackerFuseTicks() {
        return 15 * 20;
    }

    public interface Handler {
        Handler DEFAULT = new Handler() {};

        default boolean isTrainMoving(@NotNull Level level) {
            return false;
        }

        default boolean isGameRunning(@NotNull Level level) {
            return false;
        }

        default boolean canOpenLockedDoor(@NotNull Player player) {
            return false;
        }

        default boolean isPlayerAliveAndSurvival(@Nullable Player player) {
            return player != null && !player.isCreative() && !player.isSpectator();
        }

        default boolean isPlayerSpectatingOrCreative(@Nullable Player player) {
            return player != null && (player.isCreative() || player.isSpectator());
        }

        default boolean tryStartGameFromHorn(@NotNull ServerLevel level, @NotNull Player player) {
            return false;
        }

        default void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer, @NotNull ResourceLocation reason) {
            victim.kill();
        }

        default void onPlayerDrankCocktail(@NotNull Player player) {
        }

        default int getPsychoTicks(@NotNull Player player) {
            return 0;
        }

        default void toggleCreativePsycho(@NotNull Player player) {
        }

        default @NotNull String getWeaponSkinName(@NotNull net.minecraft.world.item.ItemStack stack) {
            return "default";
        }

        default void setWeaponSkinName(@NotNull Player player, @NotNull net.minecraft.world.item.ItemStack stack, @NotNull String skinName) {
        }

        default String[] getPlayerNoteLines(@NotNull Player player) {
            return new String[]{"", "", "", ""};
        }

        default boolean isPlayerNoteSet(@NotNull Player player) {
            return false;
        }

        default int getItemCooldownTicks(@NotNull net.minecraft.world.item.Item item) {
            return 0;
        }
    }
}
