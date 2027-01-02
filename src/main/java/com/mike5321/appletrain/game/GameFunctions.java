package com.mike5321.appletrain.game;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.event.AllowPlayerDeathEvent;
import com.mike5321.appletrain.api.event.GameLifecycleEvent;
import com.mike5321.appletrain.api.event.ShouldDropOnDeathEvent;
import com.mike5321.appletrain.compat.VoiceChatCompat;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.story.StoryBook.Rehearsal;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Workshop;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;

/**
 * Core round lifecycle, player elimination, and corpse/loot handling on top of modular trains.
 */
public final class GameFunctions {
    private GameFunctions() {
    }

    public static void limitPlayerToBox(@NotNull ServerPlayer player, @NotNull AABB box) {
        Vec3 pos = player.position();
        if (!box.contains(pos)) {
            double x = Math.min(Math.max(pos.x, box.minX), box.maxX);
            double y = Math.min(Math.max(pos.y, box.minY), box.maxY);
            double z = Math.min(Math.max(pos.z, box.minZ), box.maxZ);
            player.teleportTo(x, y, z);
        }
    }

    public static boolean startRehearsal(ServerLevel level) {
        return startRehearsal(level, new Rehearsal(0, 1));
    }

    public static boolean startRehearsal(ServerLevel level, Rehearsal trial) {
        return startBaiyu(level, ModMapEffects.HARPY_EXPRESS_NIGHT,
                GameConstants.getInTicks(ModGameModes.BAIYU.defaultStartTime, 0), trial, false, 0);
    }

    /** Starts a solo or low-player-count test round (1–40 players) using the selected modular train. */
    public static boolean startPractice(@NotNull ServerLevel level, @NotNull MapEffect effect, int timeTicks, int chapterIndex) {
        return startBaiyu(level, effect, timeTicks, null, true, chapterIndex);
    }

    public static boolean validBaiyuCast(@NotNull ServerLevel level, int count) {
        var trip = level.getData(ModAttachments.JOURNEY);
        return validCast(count, trip.requested(), trip.practiceRequested());
    }

    private static boolean validCast(int count, @Nullable Rehearsal trial, boolean practice) {
        if (practice) return count >= 1 && count <= 40;
        return trial != null ? count == trial.cast().size() : count >= ModGameModes.BAIYU.minPlayerCount && count <= 40;
    }

    /** Dispatches the Baiyu occupation story campaign exclusively onto the selected modular train plan. */
    private static boolean startBaiyu(ServerLevel level, MapEffect effect, int ticks, @Nullable Rehearsal trial,
                                      boolean practice, int practiceChapter) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        if (level != level.getServer().overworld() || game.getGameStatus() != GameState.GameStatus.INACTIVE
                || TrainService.occupied(level)) {
            return false;
        }
        int readyCount = getReadyPlayerCount(level);
        if (!validCast(readyCount, trial, practice)) {
            if (practice) {
                for (ServerPlayer player : level.players()) {
                    player.displayClientMessage(Component.literal("准备区人数为 " + readyCount + "（测试局需要 1–40 名冒险/生存模式玩家）"), true);
                }
            } else if (trial == null && readyCount < ModGameModes.BAIYU.minPlayerCount) {
                notifyNotReady(level, ModGameModes.BAIYU);
            }
            return false;
        }
        if (!TrainGame.selected(level)) {
            for (ServerPlayer player : level.players()) {
                if (player.hasPermissions(2)) {
                    player.sendSystemMessage(Component.literal("请先在【列车总控台】选定或初始化列车方案（或执行 /appletrain:train select <方案>）"));
                }
            }
            level.getData(ModAttachments.AUTO_START).reset();
            return false;
        }
        var trip = level.getData(ModAttachments.JOURNEY);
        if (practice) {
            trip.requestPractice(true, practiceChapter);
        } else {
            trip.requestRehearsal(trial);
        }
        try {
            TrainService.get(level).prepareGame(level);
        } catch (IllegalArgumentException | IllegalStateException error) {
            trip.requestRehearsal(null);
            AppleTrainMod.LOGGER.warn("Cannot prepare selected train: {}", error.getMessage());
            for (ServerPlayer p : level.players()) {
                if (p.hasPermissions(2)) p.sendSystemMessage(Component.literal(error.getMessage()));
            }
            level.getData(ModAttachments.AUTO_START).reset();
            return false;
        }
        game.setGameMode(ModGameModes.BAIYU);
        game.setMapEffect(effect == ModMapEffects.HARPY_EXPRESS_LOBBY ? ModMapEffects.HARPY_EXPRESS_NIGHT : effect);
        level.getData(ModAttachments.GAME_TIME).setResetTime(ticks);
        beginBoarding(level);
        return true;
    }

    public static boolean startGame(@NotNull ServerLevel level, @NotNull GameMode gameMode, @NotNull MapEffect mapEffect, int timeTicks) {
        return startBaiyu(level, mapEffect, timeTicks, null, false, 0);
    }

    /** Open exactly once, after reserving the train but before the first assembly tick. */
    private static void beginBoarding(ServerLevel level) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<ServerPlayer> ready = getReadyPlayerList(level);
        game.setFade(0);
        game.boarding().begin(ready);
        game.setGameStatus(GameState.GameStatus.STARTING);
        ready.forEach(game.boarding()::open);
        AppleTrainMod.LOGGER.info("[AppleTrain] Luggage sent to {} players, preparing train during selection", ready.size());
    }

    private static void notifyNotReady(ServerLevel level, GameMode mode) {
        for (ServerPlayer player : level.players()) {
            player.displayClientMessage(Component.translatable("game.start_error.not_enough_players", mode.minPlayerCount), true);
        }
    }

    private static void cancelStart(ServerLevel level, GameState game) {
        level.getData(ModAttachments.JOURNEY).requestRehearsal(null);
        if (level.dimension() == Level.OVERWORLD && TrainService.get(level).cancelGame(level)) {
            return;
        }
        if (game.getGameStatus() == GameState.GameStatus.STARTING) {
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            level.getData(ModAttachments.AUTO_START).reset();
        }
    }

    public static void stopGame(@NotNull ServerLevel level) {
        com.mike5321.appletrain.game.gift.PlayerGiftService.reset(level);
        com.mike5321.appletrain.game.view.PlayerViewService.reset(level);
        GameState game = level.getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() == GameState.GameStatus.ACTIVE) {
            game.setGameStatus(GameState.GameStatus.STOPPING);
        } else if (!game.isRunning()) {
            cancelStart(level, game);
        }
    }

    public static void initializeGame(@NotNull ServerLevel serverLevel) {
        if (Workshop.is(serverLevel)) return;
        GameState gameState = serverLevel.getData(ModAttachments.GAME_STATE);
        if (gameState.getGameStatus() != GameState.GameStatus.STARTING) {
            return;
        }
        if (TrainService.get(serverLevel).preparingGame()) return;
        TrainRun run = TrainService.active(serverLevel);
        if (run == null) {
            cancelStart(serverLevel, gameState);
            return;
        }
        List<ServerPlayer> readyPlayers = getReadyPlayerList(serverLevel);
        var trip = serverLevel.getData(ModAttachments.JOURNEY);
        if (!validCast(readyPlayers.size(), trip.requested(), trip.practiceRequested())) {
            cancelStart(serverLevel, gameState);
            serverLevel.players().forEach(p -> p.displayClientMessage(Component.literal("准备区人数已变，白榆线未发车。"), true));
            return;
        }
        if (!trip.acceptHostRoster(readyPlayers)) {
            cancelStart(serverLevel, gameState);
            serverLevel.players().forEach(p -> p.displayClientMessage(Component.literal("准备名单已变，请主持人重新确认。"), true));
            return;
        }
        if (!TrainGame.board(serverLevel, run, readyPlayers)) {
            return;
        }
        serverLevel.getData(ModAttachments.TELEPHONES).reset();
        serverLevel.getData(ModAttachments.TRUNKS).reset();
        com.mike5321.appletrain.game.gift.PlayerGiftService.reset(serverLevel);
        com.mike5321.appletrain.game.view.PlayerViewService.reset(serverLevel);
        GameLifecycleEvent.fireStart(gameState.getGameMode());
        baseInitialize(serverLevel, gameState, readyPlayers);
        gameState.getGameMode().initializeGame(serverLevel, gameState, readyPlayers);
        TrainGame.distribute(serverLevel, run, readyPlayers);
        gameState.boarding().deliver(readyPlayers);
        gameState.sync();

        GameLifecycleEvent.fireFinishInitialize(serverLevel, gameState);
    }

    private static void baseInitialize(@NotNull ServerLevel serverLevel, @NotNull GameState gameState, @NotNull List<ServerPlayer> players) {
        serverLevel.getData(ModAttachments.BLACKOUT_STATE).reset();

        // Clear items, reset player state attachments, voice chat group, and clear cooldowns
        for (ServerPlayer player : players) {
            player.getInventory().clearContent();
            player.getData(ModAttachments.PLAYER_POISON).reset();
            player.getData(ModAttachments.PLAYER_VARS).reset();
            player.getData(ModAttachments.PLAYER_NOTE).reset();
            player.getData(ModAttachments.PLAYER_DOWNED).reset();
            player.getData(ModAttachments.PLAYER_SHOVE).reset();
            resetPlayerStamina(player);
            VoiceChatCompat.resetPlayer(player.getUUID());

            HashSet<Item> cooldownItems = new HashSet<>(player.getCooldowns().cooldowns.keySet());
            for (Item item : cooldownItems) {
                player.getCooldowns().removeCooldown(item);
            }
        }

        gameState.clearRoleMap();
        serverLevel.getData(ModAttachments.GAME_TIME).reset();

        // Visual effects never issue a loadout or reset modular mileage.
        gameState.getMapEffect().initializeMapEffects(serverLevel, players);

        gameState.setGameStatus(GameState.GameStatus.ACTIVE);
        gameState.sync();
    }

    public static List<ServerPlayer> getReadyPlayerList(@NotNull ServerLevel serverLevel) {
        AABB readyArea = serverLevel.getData(ModAttachments.MAP_VARIABLES).getReadyArea();
        return serverLevel.getPlayers(player -> !isPlayerEliminated(player) && readyArea.contains(player.position()));
    }

    public static int getReadyPlayerCount(@NotNull Level level) {
        if (Workshop.is(level)) return 0;
        if (level instanceof ServerLevel serverLevel) return getReadyPlayerList(serverLevel).size();
        AABB readyArea = level.getData(ModAttachments.MAP_VARIABLES).getReadyArea();
        int count = 0;
        for (Player player : level.players()) {
            if (!isPlayerEliminated(player) && readyArea.contains(player.position())) {
                count++;
            }
        }
        return count;
    }

    public static void finalizeGame(@NotNull ServerLevel level) {
        GameState gameState = level.getData(ModAttachments.GAME_STATE);
        if (!gameState.isRunning()) {
            cancelStart(level, gameState);
            return;
        }
        TrainRun run = TrainService.active(level);
        if (Workshop.is(level) || run != null && run.game() == null) {
            return;
        }
        level.getData(ModAttachments.TELEPHONES).reset();
        level.getData(ModAttachments.TRUNKS).reset();
        GameLifecycleEvent.fireStop(gameState.getGameMode());
        gameState.getGameMode().finalizeGame(level, gameState);

        level.getData(ModAttachments.BLACKOUT_STATE).reset();
        TrainState trainState = level.getData(ModAttachments.TRAIN_STATE);
        trainState.setTimeOfDay(TrainState.TimeOfDay.DAY);

        if (run != null) {
            TrainGame.finish(level, run);
        } else {
            for (ServerPlayer player : level.players()) {
                if (gameState.getRole(player) != null) {
                    resetPlayer(player);
                }
            }
        }

        // Reset world game state
        level.getData(ModAttachments.GAME_TIME).reset();
        gameState.clearRoleMap();
        gameState.setGameStatus(GameState.GameStatus.INACTIVE);
        level.getData(ModAttachments.AUTO_START).reset();
        gameState.sync();
        gameState.boarding().finish(level);

        GameLifecycleEvent.fireFinishFinalize(level, gameState);
    }

    public static void resetPlayer(@NotNull ServerPlayer player) {
        player.stopRiding();
        com.mike5321.appletrain.item.HostBookItem.clearForLobby(player);
        player.getData(ModAttachments.PLAYER_POISON).reset();
        player.getData(ModAttachments.PLAYER_VARS).reset();
        player.getData(ModAttachments.PLAYER_NOTE).reset();
        player.getData(ModAttachments.PLAYER_DOWNED).reset();
        player.getData(ModAttachments.PLAYER_SHOVE).reset();
        resetPlayerStamina(player);

        HashSet<Item> cooldownItems = new HashSet<>(player.getCooldowns().cooldowns.keySet());
        for (Item item : cooldownItems) {
            player.getCooldowns().removeCooldown(item);
        }

        player.setGameMode(GameType.ADVENTURE);
        VoiceChatCompat.resetPlayer(player.getUUID());
        player.stopSleeping();

        MapVariablesState.PosWithOrientation spawnPos = player.level().getData(ModAttachments.MAP_VARIABLES).getSpawnPos();
        player.teleportTo(player.serverLevel(), spawnPos.pos.x, spawnPos.pos.y, spawnPos.pos.z, spawnPos.yaw, spawnPos.pitch);
        player.connection.resetPosition();
    }

    public static void resetPlayerStamina(@Nullable Player player) {
        if (player instanceof PlayerStaminaAccess access) {
            access.appletrain$resetStamina();
        }
    }

    public static float getPlayerStaminaRatio(@Nullable Player player) {
        return player instanceof PlayerStaminaAccess access ? access.appletrain$getStaminaRatio() : 1.0f;
    }

    public static boolean isPlayerSprintExhausted(@Nullable Player player) {
        return player instanceof PlayerStaminaAccess access && access.appletrain$isSprintExhausted();
    }

    public static boolean isPlayerInExhaustionPenaltyZone(@Nullable Player player) {
        return player instanceof PlayerStaminaAccess access && access.appletrain$isInExhaustionPenaltyZone();
    }

    public static boolean shouldRestrictGameplay(boolean enabled, @Nullable Player player, @Nullable GameType mode) {
        return enabled && mode == GameType.ADVENTURE && player != null && player.isAlive();
    }

    public static boolean isPlayerEliminated(@Nullable Player player) {
        return player == null || !player.isAlive() || player.isCreative() || player.isSpectator();
    }

    public static boolean isPlayerAliveAndSurvival(@Nullable Player player) {
        return player != null && !player.isSpectator() && !player.isCreative();
    }

    public static boolean isPlayerDowned(@Nullable Player player) {
        return player != null
                && player.hasData(ModAttachments.PLAYER_DOWNED)
                && player.getData(ModAttachments.PLAYER_DOWNED).isDowned();
    }

    public static boolean isPlayerStandingAndAlive(@Nullable Player player) {
        return isPlayerAliveAndSurvival(player) && !isPlayerDowned(player);
    }

    public static boolean isPlayerSpectatingOrCreative(@Nullable Player player) {
        return player != null && (player.isSpectator() || player.isCreative());
    }

    public static void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer) {
        killPlayer(victim, spawnBody, killer, GameConstants.DeathReasons.GENERIC);
    }

    /**
     * Entry point for all lethal attacks during a round.
     * Fatal hits (knife, gun, bat, poison, grenade) down a standing victim first;
     * hitting an already-downed victim (finisher), falling off the train, or spawnBody=false executes final death.
     */
    public static void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer, @NotNull ResourceLocation deathReason) {
        if (!AllowPlayerDeathEvent.check(victim, killer, deathReason)) {
            return;
        }
        if (!(victim instanceof ServerPlayer serverVictim) || !isPlayerAliveAndSurvival(serverVictim)) {
            return;
        }

        boolean alreadyDowned = isPlayerDowned(serverVictim);
        boolean instantDeath = !spawnBody
                || GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(deathReason)
                || alreadyDowned;

        if (!instantDeath) {
            downPlayer(serverVictim, killer, deathReason);
            return;
        }

        finishKillPlayer(serverVictim, spawnBody, killer, deathReason);
    }

    /**
     * Transitions a standing player into the near-death downed state (30s bleedout, auto-gasp, crawling, F-revive/drag).
     */
    public static void downPlayer(@NotNull ServerPlayer victim, @Nullable Player attacker, @NotNull ResourceLocation reason) {
        if (!isPlayerAliveAndSurvival(victim) || isPlayerDowned(victim)) {
            return;
        }
        victim.stopSleeping();
        victim.stopRiding();
        victim.stopUsingItem();
        victim.closeContainer();
        victim.getData(ModAttachments.PLAYER_POISON).reset();
        victim.getData(ModAttachments.PLAYER_SHOVE).reset();
        victim.serverLevel().getData(ModAttachments.TELEPHONES).leave(victim);
        victim.serverLevel().getData(ModAttachments.TRUNKS).leave(victim);
        victim.getData(ModAttachments.PLAYER_DOWNED).enterDowned(attacker, reason);
        // Trigger authentic vanilla red damage flash for witnesses
        victim.level().broadcastEntityEvent(victim, (byte) 2);
    }

    /**
     * Completes final elimination: spectator transition, corpse spawn, item drops, and voice isolation.
     */
    public static void finishKillPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer, @NotNull ResourceLocation deathReason) {
        if (!(victim instanceof ServerPlayer serverVictim) || !isPlayerAliveAndSurvival(serverVictim)) {
            return;
        }

        var downedState = serverVictim.getData(ModAttachments.PLAYER_DOWNED);
        boolean wasDowned = downedState.isDowned();
        boolean wasAlreadyProne = wasDowned && downedState.isProne();
        Player creditedKiller = killer;
        if (creditedKiller == null && downedState.getLastAttacker() != null) {
            creditedKiller = serverVictim.level().getPlayerByUUID(downedState.getLastAttacker());
        }

        int corpseStyleId;
        int corpseSide;
        float wallDist;
        float bodyYaw;
        if (wasDowned) {
            corpseStyleId = downedState.getFallStyle().id();
            corpseSide = downedState.getFallSide();
            wallDist = downedState.getWallBackDist();
            bodyYaw = downedState.getFallYaw();
        } else {
            var resolved = com.mike5321.appletrain.state.player.PlayerDownedState.resolveFallStyle(
                    serverVictim, creditedKiller, deathReason);
            corpseStyleId = resolved.style().id();
            corpseSide = resolved.fallSide();
            wallDist = resolved.wallBackDist();
            bodyYaw = resolved.fallYaw();
        }

        downedState.reset();
        serverVictim.stopSleeping();
        serverVictim.stopRiding();
        serverVictim.closeContainer();
        serverVictim.setGameMode(GameType.SPECTATOR);

        serverVictim.getData(ModAttachments.PLAYER_POISON).reset();
        serverVictim.getData(ModAttachments.PLAYER_SHOVE).reset();

        if (spawnBody) {
            PlayerBodyEntity body = ModEntities.PLAYER_BODY.get().create(serverVictim.level());
            if (body != null) {
                body.setPlayerUuid(serverVictim.getUUID());
                body.setAlreadyProne(wasAlreadyProne);
                body.setCorpseStyleId(corpseStyleId);
                body.setCorpseSide(corpseSide);
                body.setWallDist(wallDist);
                body.moveTo(serverVictim.getX(), serverVictim.getY(), serverVictim.getZ(), bodyYaw, 0f);
                body.setYRot(bodyYaw);
                body.yBodyRot = bodyYaw;
                body.yBodyRotO = bodyYaw;
                body.setYHeadRot(bodyYaw);
                serverVictim.level().addFreshEntity(body);
            }
        }

        for (List<ItemStack> compartment : serverVictim.getInventory().compartments) {
            for (int i = 0; i < compartment.size(); i++) {
                ItemStack stack = compartment.get(i);
                if (shouldDropOnDeath(stack, serverVictim)) {
                    serverVictim.drop(stack, true, false);
                    compartment.set(i, ItemStack.EMPTY);
                }
            }
        }

        if (creditedKiller != null) {
            for (List<ItemStack> compartment : creditedKiller.getInventory().compartments) {
                for (ItemStack stack : compartment) {
                    if (stack.is(ModItems.DERRINGER.get()) && Boolean.TRUE.equals(stack.get(ModDataComponents.USED.get()))) {
                        stack.set(ModDataComponents.USED.get(), false);
                    }
                }
            }
        }

        VoiceChatCompat.addPlayer(serverVictim.getUUID());
    }

    public static boolean shouldDropOnDeath(@NotNull ItemStack stack, @NotNull Player victim) {
        return !stack.isEmpty() && (stack.is(ModItems.REVOLVER.get()) || ShouldDropOnDeathEvent.check(stack, victim));
    }
}
