package com.mike5321.appletrain.game;

import com.google.common.collect.Lists;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.event.AllowPlayerDeathEvent;
import com.mike5321.appletrain.api.event.GameLifecycleEvent;
import com.mike5321.appletrain.api.event.ShouldDropOnDeathEvent;
import com.mike5321.appletrain.compat.VoiceChatCompat;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.entity.SeatEntity;
import com.mike5321.appletrain.network.AnnounceEndingPayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Workshop;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;

/**
 * Core round lifecycle, player elimination, corpse/loot handling, and hot train-clone reset engine.
 */
public final class GameFunctions {
    private static final int MAX_RESET_RETRIES = 30;
    private static final TicketType<ChunkPos> RESET_TICKET =
            TicketType.create("appletrain_reset", java.util.Comparator.comparingLong(ChunkPos::toLong), 20);
    private static final String ROUND_ENTITY = "appletrain:round_entity";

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

    public static boolean startGame(@NotNull ServerLevel level, @NotNull GameMode gameMode, @NotNull MapEffect mapEffect, int timeTicks) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() != GameState.GameStatus.INACTIVE || TrainService.occupied(level)) {
            return false;
        }
        if (getReadyPlayerCount(level) < gameMode.minPlayerCount) {
            notifyNotReady(level, gameMode);
            return false;
        }
        boolean modular = TrainGame.selected(level);
        if (modular) {
            try {
                TrainService.get(level).prepareGame(level);
            } catch (IllegalArgumentException | IllegalStateException error) {
                AppleTrainMod.LOGGER.warn("Cannot prepare selected train: {}", error.getMessage());
                for (ServerPlayer p : level.players()) {
                    if (p.hasPermissions(2)) p.sendSystemMessage(Component.literal(error.getMessage()));
                }
                level.getData(ModAttachments.AUTO_START).reset();
                return false;
            }
        }
        game.cancelPendingMapReset();
        level.getData(ModAttachments.ROUND_END).clear();
        game.setLooseEndWinner(null);
        game.setGameMode(gameMode);
        if (gameMode == ModGameModes.MURDER && level.random.nextFloat() < game.getSecretMurderRoundChance()) {
            game.selectRoundMode(ModGameModes.SECRET_MURDER);
        }
        game.setMapEffect(mapEffect);
        level.getData(ModAttachments.GAME_TIME).setResetTime(timeTicks);
        if (!modular) {
            game.setGameStatus(GameState.GameStatus.STARTING);
        }
        return true;
    }

    private static void notifyNotReady(ServerLevel level, GameMode mode) {
        for (ServerPlayer player : level.players()) {
            player.displayClientMessage(Component.translatable("game.start_error.not_enough_players", mode.minPlayerCount), true);
        }
    }

    private static void cancelStart(ServerLevel level, GameState game) {
        if (level.dimension() == Level.OVERWORLD && TrainService.get(level).cancelGame(level)) {
            return;
        }
        if (game.getGameStatus() == GameState.GameStatus.STARTING) {
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            level.getData(ModAttachments.AUTO_START).reset();
        }
    }

    public static void stopGame(@NotNull ServerLevel level) {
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
        if (gameState.getGameStatus() != GameState.GameStatus.STARTING || gameState.isMapResetPending()) {
            return;
        }
        List<ServerPlayer> readyPlayers = getReadyPlayerList(serverLevel);
        if (readyPlayers.size() < gameState.getGameMode().minPlayerCount) {
            notifyNotReady(serverLevel, gameState.getGameMode());
            cancelStart(serverLevel, gameState);
            return;
        }

        TrainRun run = TrainService.active(serverLevel);
        if (run != null) {
            if (!TrainGame.board(serverLevel, run, readyPlayers)) return;
        } else if (TrainGame.selected(serverLevel) || TrainService.occupied(serverLevel)) {
            // A failed or interrupted modular dispatch must never fall through to the old clone path.
            cancelStart(serverLevel, gameState);
            return;
        } else {
            // Keep the fade closed until the clone succeeds. No roles, teleports or inventory changes on failure.
            ResetResult reset = resetTrain(serverLevel);
            if (reset != ResetResult.COMPLETE) {
                if (reset == ResetResult.WAITING && gameState.getConsecutiveResetRetries() < MAX_RESET_RETRIES) {
                    gameState.queueMapReset();
                    return;
                }
                AppleTrainMod.LOGGER.warn("Cancelling round start after {} train reset retries ({})",
                        gameState.getConsecutiveResetRetries(), reset);
                cancelStart(serverLevel, gameState);
                for (ServerPlayer player : serverLevel.players()) {
                    player.displayClientMessage(Component.translatable("game.start_error.reset_failed"), true);
                }
                return;
            }
        }
        GameLifecycleEvent.fireStart(gameState.getGameMode());
        baseInitialize(serverLevel, gameState, readyPlayers);
        gameState.getGameMode().initializeGame(serverLevel, gameState, readyPlayers);
        if (run != null) {
            TrainGame.distribute(serverLevel, run, readyPlayers);
        } else if (gameState.getMapEffect() instanceof HarpyExpressTrainMapEffect) {
            HarpyExpressTrainMapEffect.distributeLegacyRooms(readyPlayers);
        }

        gameState.sync();

        GameLifecycleEvent.fireFinishInitialize(serverLevel, gameState);
    }

    private static void baseInitialize(@NotNull ServerLevel serverLevel, @NotNull GameState gameState, @NotNull List<ServerPlayer> players) {
        MapVariablesState areas = serverLevel.getData(ModAttachments.MAP_VARIABLES);
        MinecraftServer server = serverLevel.getServer();

        serverLevel.getData(ModAttachments.BLACKOUT_STATE).reset();

        if (TrainService.active(serverLevel) == null) {
            GameRules rules = serverLevel.getGameRules();
            rules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            rules.getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            rules.getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, server);
            rules.getRule(GameRules.RULE_DO_TRADER_SPAWNING).set(false, server);
            rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE).set(9999, server);
            server.setDifficulty(Difficulty.PEACEFUL, true);

            // Dismount all players first to avoid stuck-vehicle issues
            for (ServerPlayer player : serverLevel.players()) {
                player.stopRiding();
            }

            // Teleport ready players into the play area
            Vec3 playOffset = Vec3.atLowerCornerOf(areas.getPlayAreaOffset());
            for (ServerPlayer player : players) {
                player.setGameMode(GameType.ADVENTURE);
                Vec3 pos = player.position().add(playOffset);
                player.teleportTo(pos.x, pos.y + 1.0, pos.z);
            }

            // Teleport non-playing players to spectator spawn
            MapVariablesState.PosWithOrientation spectatorSpawn = areas.getSpectatorSpawnPos();
            for (ServerPlayer player : serverLevel.getPlayers(p -> !players.contains(p))) {
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(serverLevel, spectatorSpawn.pos.x, spectatorSpawn.pos.y, spectatorSpawn.pos.z,
                        spectatorSpawn.yaw, spectatorSpawn.pitch);
                VoiceChatCompat.addPlayer(player.getUUID());
            }
        }

        // Clear items, reset player state attachments, voice chat group, and clear cooldowns
        for (ServerPlayer player : players) {
            player.getInventory().clearContent();
            player.getData(ModAttachments.PLAYER_MOOD).reset();
            player.getData(ModAttachments.PLAYER_SHOP).reset();
            player.getData(ModAttachments.PLAYER_POISON).reset();
            player.getData(ModAttachments.PLAYER_PSYCHO).reset();
            player.getData(ModAttachments.PLAYER_VARS).reset();
            player.getData(ModAttachments.PLAYER_NOTE).reset();
            VoiceChatCompat.resetPlayer(player.getUUID());

            HashSet<Item> cooldownItems = new HashSet<>(player.getCooldowns().cooldowns.keySet());
            for (Item item : cooldownItems) {
                player.getCooldowns().removeCooldown(item);
            }
        }

        gameState.clearRoleMap();
        gameState.setLooseEndWinner(null);
        serverLevel.getData(ModAttachments.GAME_TIME).reset();

        gameState.cancelPendingMapReset();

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
        gameState.cancelPendingMapReset();
        if (!gameState.isRunning()) {
            cancelStart(level, gameState);
            return;
        }
        TrainRun run = TrainService.active(level);
        if (Workshop.is(level) || run != null && run.game() == null) {
            return;
        }
        GameLifecycleEvent.fireStop(gameState.getGameMode());
        gameState.getGameMode().finalizeGame(level, gameState);

        level.getData(ModAttachments.BLACKOUT_STATE).reset();
        TrainState trainState = level.getData(ModAttachments.TRAIN_STATE);
        trainState.setSpeed(0);
        trainState.setTimeOfDay(TrainState.TimeOfDay.DAY);

        if (run != null) {
            TrainGame.finish(level, run);
        } else {
            // Reset all players back to lobby first (dismounts any seated players)
            for (ServerPlayer player : level.players()) {
                resetPlayer(player);
            }

            clearRoundEntities(level);
        }

        // Reset world game state
        level.getData(ModAttachments.GAME_TIME).reset();
        gameState.clearRoleMap();
        gameState.setGameStatus(GameState.GameStatus.INACTIVE);
        level.getData(ModAttachments.AUTO_START).reset();
        trainState.setTime(0);
        gameState.sync();

        GameLifecycleEvent.fireFinishFinalize(level, gameState);
    }

    public static void resetPlayer(@NotNull ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, AnnounceEndingPayload.INSTANCE);
        player.stopRiding();
        player.getInventory().clearContent();
        player.getData(ModAttachments.PLAYER_MOOD).reset();
        player.getData(ModAttachments.PLAYER_SHOP).reset();
        player.getData(ModAttachments.PLAYER_POISON).reset();
        player.getData(ModAttachments.PLAYER_PSYCHO).reset();
        player.getData(ModAttachments.PLAYER_VARS).reset();
        player.getData(ModAttachments.PLAYER_NOTE).reset();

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

    public static boolean shouldRestrictGameplay(boolean enabled, @Nullable Player player, @Nullable GameType mode) {
        return enabled && mode == GameType.ADVENTURE && player != null && player.isAlive();
    }

    public static boolean isPlayerEliminated(@Nullable Player player) {
        return player == null || !player.isAlive() || player.isCreative() || player.isSpectator();
    }

    public static boolean isPlayerAliveAndSurvival(@Nullable Player player) {
        return player != null && !player.isSpectator() && !player.isCreative();
    }

    public static boolean isPlayerSpectatingOrCreative(@Nullable Player player) {
        return player != null && (player.isSpectator() || player.isCreative());
    }

    public static void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer) {
        killPlayer(victim, spawnBody, killer, GameConstants.DeathReasons.GENERIC);
    }

    public static void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer, @NotNull ResourceLocation deathReason) {
        if (!AllowPlayerDeathEvent.check(victim, killer, deathReason)) {
            return;
        }

        PlayerPsychoState psycho = victim.getData(ModAttachments.PLAYER_PSYCHO);
        if (psycho.getPsychoTicks() > 0) {
            if (psycho.getArmour() > 0) {
                psycho.setArmour(psycho.getArmour() - 1);
                if (victim instanceof ServerPlayer serverVictim) {
                    serverVictim.connection.send(new ClientboundSoundPacket(
                            ModSounds.ITEM_PSYCHO_ARMOUR,
                            SoundSource.MASTER,
                            serverVictim.getX(), serverVictim.getY(), serverVictim.getZ(),
                            5.0f, 1.0f,
                            serverVictim.getRandom().nextLong()
                    ));
                }
                return;
            } else {
                psycho.stopPsycho();
                psycho.sync();
            }
        }

        if (victim instanceof ServerPlayer serverVictim && isPlayerAliveAndSurvival(serverVictim)) {
            serverVictim.setGameMode(GameType.SPECTATOR);
        } else {
            return;
        }

        if (killer != null) {
            if (killer.level().getData(ModAttachments.GAME_STATE).canUseKillerFeatures(killer)) {
                killer.getData(ModAttachments.PLAYER_SHOP).addToBalance(GameConstants.MONEY_PER_KILL);
            }

            // Replenish any used derringers in killer's inventory
            for (List<ItemStack> compartment : killer.getInventory().compartments) {
                for (ItemStack stack : compartment) {
                    Boolean used = stack.get(ModDataComponents.USED.get());
                    if (stack.is(ModItems.DERRINGER.get()) && Boolean.TRUE.equals(used)) {
                        stack.set(ModDataComponents.USED.get(), false);
                        if (killer instanceof ServerPlayer serverKiller) {
                            serverKiller.connection.send(new ClientboundSoundPacket(
                                    ModSounds.ITEM_DERRINGER_RELOAD,
                                    SoundSource.PLAYERS,
                                    serverKiller.getX(), serverKiller.getY(), serverKiller.getZ(),
                                    1.0f, 1.0f,
                                    serverKiller.getRandom().nextLong()
                            ));
                        }
                    }
                }
            }
        }

        victim.getData(ModAttachments.PLAYER_MOOD).reset();
        victim.getData(ModAttachments.PLAYER_POISON).reset();

        if (spawnBody) {
            PlayerBodyEntity body = ModEntities.PLAYER_BODY.get().create(victim.level());
            if (body != null) {
                body.setPlayerUuid(victim.getUUID());
                Vec3 spawnPos = victim.position().add(victim.getLookAngle().normalize());
                body.moveTo(spawnPos.x, victim.getY(), spawnPos.z, victim.getYHeadRot(), 0f);
                body.setYRot(victim.getYHeadRot());
                body.setYHeadRot(victim.getYHeadRot());
                victim.level().addFreshEntity(body);
            }
        }

        for (List<ItemStack> compartment : victim.getInventory().compartments) {
            for (int i = 0; i < compartment.size(); i++) {
                ItemStack stack = compartment.get(i);
                if (shouldDropOnDeath(stack, victim)) {
                    victim.drop(stack, true, false);
                    compartment.set(i, ItemStack.EMPTY);
                }
            }
        }

        GameState gameState = victim.level().getData(ModAttachments.GAME_STATE);
        if (gameState.isInnocent(victim)) {
            victim.level().getData(ModAttachments.GAME_TIME).addTime(GameConstants.TIME_ON_CIVILIAN_KILL);
        }

        VoiceChatCompat.addPlayer(victim.getUUID());
    }

    public static boolean shouldDropOnDeath(@NotNull ItemStack stack, @NotNull Player victim) {
        return !stack.isEmpty() && (stack.is(ModItems.REVOLVER.get()) || ShouldDropOnDeathEvent.check(stack, victim));
    }

    private static boolean isCleanupCandidate(Entity entity) {
        return entity instanceof ItemEntity || entity instanceof PlayerBodyEntity || entity instanceof FirecrackerEntity
                || entity instanceof NoteEntity || entity instanceof GrenadeEntity || entity instanceof SeatEntity;
    }

    public static void markRoundEntity(Entity entity) {
        Level level = entity.level();
        if (isCleanupCandidate(entity) && level.getData(ModAttachments.GAME_STATE).isRunning()
                && level.getData(ModAttachments.MAP_VARIABLES).getPlayArea().contains(entity.position())) {
            entity.getPersistentData().putBoolean(ROUND_ENTITY, true);
        }
    }

    private static void clearRoundEntities(ServerLevel level) {
        AABB area = level.getData(ModAttachments.MAP_VARIABLES).getPlayArea();
        // An intersecting bounding box alone does not establish ownership or an in-bounds position.
        for (Entity entity : level.getEntitiesOfClass(Entity.class, area, e -> isCleanupCandidate(e)
                && area.contains(e.position()) && e.getPersistentData().getBoolean(ROUND_ENTITY))) {
            entity.discard();
        }
    }

    private static void requestChunks(ServerLevel level, BlockPos min, BlockPos max) {
        ChunkPos.rangeClosed(new ChunkPos(min), new ChunkPos(max)).forEach(chunk ->
                level.getChunkSource().addRegionTicket(RESET_TICKET, chunk, 0, chunk));
    }

    private record BlockEntityInfo(CompoundTag tag, DataComponentMap components) {
    }

    private record BlockInfo(BlockPos pos, BlockState state, @Nullable BlockEntityInfo blockEntityInfo) {
    }

    private enum ResetResult { COMPLETE, WAITING, FAILED }

    /** Retains the GameplayHooks convention that false means the reset completed. */
    public static boolean tryResetTrain(@NotNull ServerLevel serverLevel) {
        if (TrainService.occupied(serverLevel) || TrainGame.selected(serverLevel)) {
            return false;
        }
        return resetTrain(serverLevel) != ResetResult.COMPLETE;
    }

    private static ResetResult resetTrain(ServerLevel serverLevel) {
        if (serverLevel != serverLevel.getServer().overworld()) {
            return ResetResult.FAILED;
        }

        MapVariablesState areas = serverLevel.getData(ModAttachments.MAP_VARIABLES);
        AABB templateArea = areas.getResetTemplateArea();
        Vec3i pasteOffset = areas.getResetPasteOffset();

        BlockPos backupMinPos = BlockPos.containing(templateArea.minX, templateArea.minY, templateArea.minZ);
        BlockPos backupMaxPos = BlockPos.containing(templateArea.maxX, templateArea.maxY, templateArea.maxZ);
        BoundingBox backupTrainBox = BoundingBox.fromCorners(backupMinPos, backupMaxPos);

        AABB movedArea = templateArea.move(pasteOffset.getX(), pasteOffset.getY(), pasteOffset.getZ());
        BlockPos trainMinPos = BlockPos.containing(movedArea.minX, movedArea.minY, movedArea.minZ);
        BlockPos trainMaxPos = trainMinPos.offset(
                backupTrainBox.maxX() - backupTrainBox.minX(),
                backupTrainBox.maxY() - backupTrainBox.minY(),
                backupTrainBox.maxZ() - backupTrainBox.minZ()
        );
        BoundingBox trainBox = BoundingBox.fromCorners(trainMinPos, trainMaxPos);

        AABB play = areas.getPlayArea();
        if (!play.contains(trainMinPos.getCenter()) || !play.contains(trainMaxPos.getCenter())
                || !serverLevel.isInWorldBounds(backupMinPos) || !serverLevel.isInWorldBounds(backupMaxPos)
                || !serverLevel.isInWorldBounds(trainMinPos) || !serverLevel.isInWorldBounds(trainMaxPos)
                || backupTrainBox.intersects(trainBox)) {
            AppleTrainMod.LOGGER.warn("Refusing invalid or overlapping train reset from {} to {} in {}", backupTrainBox, trainBox, play);
            return ResetResult.FAILED;
        }
        if (!serverLevel.hasChunksAt(backupMinPos, backupMaxPos) || !serverLevel.hasChunksAt(trainMinPos, trainMaxPos)) {
            // The lobby may be far from the train. Expiring tickets allow loading before teleport.
            requestChunks(serverLevel, backupMinPos, backupMaxPos);
            requestChunks(serverLevel, trainMinPos, trainMaxPos);
            int retries = serverLevel.getData(ModAttachments.GAME_STATE).getConsecutiveResetRetries();
            if (retries == 0 || retries % 10 == 0) {
                AppleTrainMod.LOGGER.info("Train reset deferred (attempt {}): Clone positions not loaded. Queueing another attempt.", retries + 1);
            }
            return ResetResult.WAITING;
        }

        List<BlockInfo> solidBlocks = Lists.newArrayList();
        List<BlockInfo> blockEntityBlocks = Lists.newArrayList();
        List<BlockInfo> nonSolidBlocks = Lists.newArrayList();
        BlockPos offset = new BlockPos(
                trainBox.minX() - backupTrainBox.minX(),
                trainBox.minY() - backupTrainBox.minY(),
                trainBox.minZ() - backupTrainBox.minZ()
        );

        for (int z = backupTrainBox.minZ(); z <= backupTrainBox.maxZ(); z++) {
            for (int y = backupTrainBox.minY(); y <= backupTrainBox.maxY(); y++) {
                for (int x = backupTrainBox.minX(); x <= backupTrainBox.maxX(); x++) {
                    BlockPos srcPos = new BlockPos(x, y, z);
                    BlockPos dstPos = srcPos.offset(offset);
                    BlockInWorld blockInWorld = new BlockInWorld(serverLevel, srcPos, false);
                    BlockState blockState = blockInWorld.getState();

                    BlockEntity blockEntity = serverLevel.getBlockEntity(srcPos);
                    if (blockEntity != null) {
                        BlockEntityInfo info = new BlockEntityInfo(
                                blockEntity.saveCustomOnly(serverLevel.registryAccess()),
                                blockEntity.components()
                        );
                        blockEntityBlocks.add(new BlockInfo(dstPos, blockState, info));
                    } else if (!blockState.isSolidRender(serverLevel, srcPos) && !blockState.isCollisionShapeFullBlock(serverLevel, srcPos)) {
                        nonSolidBlocks.add(new BlockInfo(dstPos, blockState, null));
                    } else {
                        solidBlocks.add(new BlockInfo(dstPos, blockState, null));
                    }
                }
            }
        }

        List<BlockInfo> orderedBlocks = Lists.newArrayList();
        orderedBlocks.addAll(solidBlocks);
        orderedBlocks.addAll(blockEntityBlocks);
        orderedBlocks.addAll(nonSolidBlocks);
        List<BlockInfo> reversedBlocks = Lists.reverse(orderedBlocks);

        for (BlockInfo info : reversedBlocks) {
            BlockEntity existingBe = serverLevel.getBlockEntity(info.pos);
            Clearable.tryClear(existingBe);
            serverLevel.setBlock(info.pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        int copiedCount = 0;
        for (BlockInfo info : orderedBlocks) {
            if (serverLevel.setBlock(info.pos, info.state, Block.UPDATE_CLIENTS)) {
                copiedCount++;
            }
        }

        for (BlockInfo info : blockEntityBlocks) {
            BlockEntity dstBe = serverLevel.getBlockEntity(info.pos);
            if (info.blockEntityInfo != null && dstBe != null) {
                dstBe.loadCustomOnly(info.blockEntityInfo.tag, serverLevel.registryAccess());
                dstBe.setComponents(info.blockEntityInfo.components);
                dstBe.setChanged();
            }
            serverLevel.setBlock(info.pos, info.state, Block.UPDATE_CLIENTS);
        }

        for (BlockInfo info : reversedBlocks) {
            serverLevel.blockUpdated(info.pos, info.state.getBlock());
        }

        serverLevel.getBlockTicks().copyAreaFrom(serverLevel.getBlockTicks(), backupTrainBox, offset);
        if (copiedCount == 0) {
            AppleTrainMod.LOGGER.warn("Train reset failed: No blocks copied.");
            return ResetResult.FAILED;
        }

        clearRoundEntities(serverLevel);

        AppleTrainMod.LOGGER.info("Train reset successful ({} blocks copied).", copiedCount);
        return ResetResult.COMPLETE;
    }
}
