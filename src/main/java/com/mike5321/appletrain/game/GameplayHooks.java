package com.mike5321.appletrain.game;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Modular bridge connecting Phase 1 blocks/items/entities and Phase 2 states/commands/payloads
 * to the Phase 2 state layer and Phase 3 full gameplay engine.
 */
public final class GameplayHooks {
    private static volatile Handler handler = Handler.DEFAULT;

    private GameplayHooks() {
    }

    public static void setHandler(@NotNull Handler newHandler) {
        handler = newHandler;
    }

    public static @NotNull Handler getHandler() {
        return handler;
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

    public static boolean isPlayerEliminated(@Nullable Player player) {
        return handler.isPlayerEliminated(player);
    }

    public static int getReadyPlayerCount(@NotNull Level level) {
        return handler.getReadyPlayerCount(level);
    }

    public static void startGame(@NotNull ServerLevel level, @NotNull GameMode gameMode, @NotNull MapEffect mapEffect, int timeTicks) {
        handler.startGame(level, gameMode, mapEffect, timeTicks);
    }

    public static void stopGame(@NotNull ServerLevel level) {
        handler.stopGame(level);
    }

    public static void initializeGame(@NotNull ServerLevel level) {
        handler.initializeGame(level);
    }

    public static void finalizeGame(@NotNull ServerLevel level) {
        handler.finalizeGame(level);
    }

    public static void resetPlayer(@NotNull ServerPlayer player) {
        handler.resetPlayer(player);
    }

    public static void limitPlayerToBox(@NotNull ServerPlayer player, @NotNull AABB box) {
        handler.limitPlayerToBox(player, box);
    }

    public static boolean tryResetTrain(@NotNull ServerLevel level) {
        return handler.tryResetTrain(level);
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

    public static @NotNull String getWeaponSkinName(@NotNull ItemStack stack) {
        return handler.getWeaponSkinName(stack);
    }

    public static void setWeaponSkinName(@NotNull Player player, @NotNull ItemStack stack, @NotNull String skinName) {
        handler.setWeaponSkinName(player, stack, skinName);
    }

    public static String[] getPlayerNoteLines(@NotNull Player player) {
        return handler.getPlayerNoteLines(player);
    }

    public static boolean isPlayerNoteSet(@NotNull Player player) {
        return handler.isPlayerNoteSet(player);
    }

    public static int getItemCooldownTicks(@NotNull Item item) {
        return handler.getItemCooldownTicks(item);
    }

    public static int getDoorAutoCloseTicks() {
        return GameConstants.DOOR_AUTOCLOSE_TIME;
    }

    public static int getJammedDoorTicks() {
        return GameConstants.JAMMED_DOOR_TIME;
    }

    public static int getFirecrackerFuseTicks() {
        return GameConstants.FIRECRACKER_TIMER;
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

        default boolean isPlayerEliminated(@Nullable Player player) {
            return player == null || !player.isAlive() || player.isCreative() || player.isSpectator();
        }

        default int getReadyPlayerCount(@NotNull Level level) {
            return 0;
        }

        default void startGame(@NotNull ServerLevel level, @NotNull GameMode gameMode, @NotNull MapEffect mapEffect, int timeTicks) {
        }

        default void stopGame(@NotNull ServerLevel level) {
        }

        default void initializeGame(@NotNull ServerLevel level) {
        }

        default void finalizeGame(@NotNull ServerLevel level) {
        }

        default void resetPlayer(@NotNull ServerPlayer player) {
        }

        default void limitPlayerToBox(@NotNull ServerPlayer player, @NotNull AABB box) {
        }

        default boolean tryResetTrain(@NotNull ServerLevel level) {
            return false;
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

        default @NotNull String getWeaponSkinName(@NotNull ItemStack stack) {
            return "default";
        }

        default void setWeaponSkinName(@NotNull Player player, @NotNull ItemStack stack, @NotNull String skinName) {
        }

        default String[] getPlayerNoteLines(@NotNull Player player) {
            return new String[]{"", "", "", ""};
        }

        default boolean isPlayerNoteSet(@NotNull Player player) {
            return false;
        }

        default int getItemCooldownTicks(@NotNull Item item) {
            return GameConstants.ITEM_COOLDOWNS.getOrDefault(item, 0);
        }
    }
}
