package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.entity.SeatEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.story.HostDesk;
import com.mike5321.appletrain.item.HostBookItem;
import com.mike5321.appletrain.network.GunDropPayload;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.network.ShootMuzzleS2CPayload;
import com.mike5321.appletrain.network.TaskCompletePayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.SyncPlayerSkinsPayload;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.game.story.StoryBook;
import java.util.UUID;

/**
 * Phase 5 end-to-end multiplayer stability & edge-case GameTest suite:
 * - Mid-game disconnect/reconnect state sync & late-joiner sanitization
 * - Psycho mode Bat slot snapping, drop/offhand-swap protection, armour, & spectator non-collision
 * - Hot train reset automatic retry when chunks are unloaded
 * - Dynamic gameplay restriction toggling & 3 consecutive multi-mode rounds without entity/state leaks
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase5MultiplayerGameTests {
    private Phase5MultiplayerGameTests() {
    }

    private record TestClient(ServerPlayer player, EmbeddedChannel channel) {
        List<CustomPacketPayload> drainPayloads() {
            List<CustomPacketPayload> result = new ArrayList<>();
            Object msg;
            while ((msg = this.channel.readOutbound()) != null) {
                if (msg instanceof ClientboundCustomPayloadPacket pkt) {
                    result.add(pkt.payload());
                }
            }
            return result;
        }

        void clearOutbound() {
            while (this.channel.readOutbound() != null) {
                // discard
            }
        }
    }

    private static TestClient connectTestClient(ServerLevel level, UUID uuid, String name, Vec3 pos, GameType mode) {
        return connectTestClient(level,uuid,name,pos,mode,false);
    }

    private static TestClient connectTestClient(ServerLevel level, UUID uuid, String name, Vec3 pos, GameType mode, boolean operator) {
        CommonListenerCookie cookie = new CommonListenerCookie(
                new GameProfile(uuid, name),
                0,
                ClientInformation.createDefault(),
                false,
                ConnectionType.NEOFORGE
        );
        ServerPlayer player = operator ? new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation()) {
            @Override public int getPermissionLevel() { return 2; }
        } : new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
        ChannelAttributes.getOrCreateAdHocChannels(connection).addAll(Set.of(
                SyncWorldStatePayload.TYPE.id(),
                SyncPlayerStatePayload.TYPE.id(),
                SyncPlayerSkinsPayload.TYPE.id(),
                SyncServerConfigPayload.TYPE.id(),
                ShootMuzzleS2CPayload.TYPE.id(),
                PoisonOverlayPayload.TYPE.id(),
                GunDropPayload.TYPE.id(),
                TaskCompletePayload.TYPE.id()
        ));
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(mode);
        player.teleportTo(pos.x, pos.y, pos.z);
        return new TestClient(player, channel);
    }

    private static TestClient connectTestClient(ServerLevel level, String name, Vec3 pos, GameType mode) {
        return connectTestClient(level, UUID.randomUUID(), name, pos, mode);
    }

    private static void disconnectTestClients(ServerLevel level, List<TestClient> clients) {
        for (TestClient client : clients) {
            if (client != null && client.player() != null && !client.player().isRemoved()) {
                level.getServer().getPlayerList().remove(client.player());
            }
        }
        clients.clear();
    }

    private static void resetWorldState(ServerLevel level) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        game.cancelPendingMapReset();
        level.getData(ModAttachments.BLACKOUT_STATE).reset();
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
        level.getData(ModAttachments.TRAIN_STATE).setSpeed(0);
        level.getData(ModAttachments.TRAIN_STATE).setTime(0);
        level.getData(ModAttachments.GAME_TIME).setResetTime(0);
        level.getData(ModAttachments.GAME_TIME).setTime(0);
        ServerConfig.clearRuntimeOverrides();
        for (PlayerBodyEntity e : level.getEntities(ModEntities.PLAYER_BODY.get(), x -> true)) e.discard();
        for (FirecrackerEntity e : level.getEntities(ModEntities.FIRECRACKER.get(), x -> true)) e.discard();
        for (NoteEntity e : level.getEntities(ModEntities.NOTE.get(), x -> true)) e.discard();
        for (GrenadeEntity e : level.getEntities(ModEntities.GRENADE.get(), x -> true)) e.discard();
        for (SeatEntity e : level.getEntities(ModEntities.SEAT.get(), x -> true)) e.discard();
        for (ItemEntity e : level.getEntities(EntityType.ITEM, x -> true)) e.discard();
    }

    @GameTest(template = "empty", batch = "phase5_reconnect")
    public static void midGameDisconnectReconnectSync(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            UUID killerUuid = UUID.randomUUID();
            TestClient killerClient = connectTestClient(level, killerUuid, "ReconKiller", base, GameType.ADVENTURE);
            TestClient civClient = connectTestClient(level, "ReconCiv", base.add(1.5, 0, 0), GameType.ADVENTURE);
            clients.add(killerClient);
            clients.add(civClient);

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killerClient.player(), EquipmentProfiles.SHOP);
            game.addRole(civClient.player(), EquipmentProfiles.RESTRICTED);

            // Populate killer's shop balance, weapon skin, and active psycho state
            killerClient.player().getData(ModAttachments.PLAYER_SHOP).setBalance(350);
            killerClient.player().getData(ModAttachments.PLAYER_SKIN).setSkin("knife", "golden");
            PlayerPsychoState killerPsycho = killerClient.player().getData(ModAttachments.PLAYER_PSYCHO);
            helper.assertTrue(killerPsycho.startPsycho(), "Killer should enter psycho mode");
            helper.assertTrue(game.getPsychosActive() == 1, "psychosActive should be 1 while psycho is online");

            // Disconnect killer mid-round (persists player NBT & triggers PlayerLoggedOutEvent)
            level.getServer().getPlayerList().remove(killerClient.player());
            clients.remove(killerClient);
            helper.assertTrue(game.getPsychosActive() == 0,
                    "psychosActive must drop to 0 when active psycho disconnects so ambience does not get stuck");

            // Clear civilian's outbound packets before killer reconnects
            civClient.clearOutbound();

            // Reconnect killer with same UUID during the same active round
            TestClient reconnectedKiller = connectTestClient(level, killerUuid, "ReconKiller", base, GameType.ADVENTURE);
            clients.add(reconnectedKiller);

            // Verify persisted attachments & world psycho counter restored
            helper.assertTrue(game.getPsychosActive() == 1,
                    "psychosActive should restore to 1 when active psycho reconnects mid-round");
            helper.assertTrue(reconnectedKiller.player().getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() > 0,
                    "Reconnecting psycho should retain remaining psychoTicks");
            helper.assertTrue(reconnectedKiller.player().getData(ModAttachments.PLAYER_SHOP).getBalance() == 350,
                    "Reconnecting killer should retain shop balance");
            helper.assertTrue("golden".equals(reconnectedKiller.player().getData(ModAttachments.PLAYER_SKIN).getSkin("knife")),
                    "Reconnecting killer should retain weapon skin");
            helper.assertTrue(reconnectedKiller.player().getMainHandItem().is(ModItems.BAT.get()),
                    "Reconnecting psycho should have Bat snapped into mainhand");

            // Verify full S2C sync packets arrived on the reconnecting client's channel
            List<CustomPacketPayload> rejoinPayloads = reconnectedKiller.drainPayloads();
            boolean gotConfig = false;
            boolean gotSkins = false;
            Set<WorldStateKind> worldKinds = EnumSet.noneOf(WorldStateKind.class);
            Set<PlayerStateKind> selfKinds = EnumSet.noneOf(PlayerStateKind.class);
            for (CustomPacketPayload payload : rejoinPayloads) {
                if (payload instanceof SyncServerConfigPayload) {
                    gotConfig = true;
                } else if (payload instanceof SyncPlayerSkinsPayload) {
                    gotSkins = true;
                } else if (payload instanceof SyncWorldStatePayload worldPayload) {
                    worldKinds.add(worldPayload.kind());
                } else if (payload instanceof SyncPlayerStatePayload playerPayload
                        && playerPayload.entityId() == reconnectedKiller.player().getId()) {
                    selfKinds.add(playerPayload.kind());
                }
            }
            helper.assertTrue(gotConfig, "Reconnect must sync SyncServerConfigPayload");
            helper.assertTrue(gotSkins, "Reconnect must sync SyncPlayerSkinsPayload");
            helper.assertTrue(worldKinds.size() == WorldStateKind.values().length,
                    "Reconnect must sync all 7 world state attachments (got " + worldKinds.size() + ")");
            helper.assertTrue(selfKinds.size() == PlayerStateKind.values().length,
                    "Reconnect must sync all 6 self player state attachments (got " + selfKinds.size() + ")");

            // Verify existing civilian received the reconnecting killer's public PSYCHO sync
            List<CustomPacketPayload> civPayloads = civClient.drainPayloads();
            boolean civSawKillerPsycho = civPayloads.stream().anyMatch(p ->
                    p instanceof SyncPlayerStatePayload sp
                            && sp.entityId() == reconnectedKiller.player().getId()
                            && sp.kind() == PlayerStateKind.PSYCHO);
            helper.assertTrue(civSawKillerPsycho, "Existing players should receive reconnecting player's public PSYCHO state");

            // Verify late joiner with NO role (even carrying stale psycho/poison NBT) is cleanly sanitized to SPECTATOR
            UUID lateUuid = UUID.randomUUID();
            TestClient stalePrep = connectTestClient(level, lateUuid, "LateJoiner", base.add(2, 0, 0), GameType.ADVENTURE);
            stalePrep.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(500, killerUuid);
            stalePrep.player().getInventory().setItem(0, new ItemStack(ModItems.KNIFE.get()));
            // Simulate stale psycho saved from an earlier round (without touching active game's psychosActive)
            CompoundTag stalePsychoTag = new CompoundTag();
            stalePsychoTag.putInt("psychoTicks", 400);
            stalePsychoTag.putInt("armour", 1);
            stalePrep.player().getData(ModAttachments.PLAYER_PSYCHO).deserializeNBT(level.registryAccess(), stalePsychoTag);
            // Disconnect manually without decrementing active game's count by stopping first
            level.getServer().getPlayerList().remove(stalePrep.player());
            game.setPsychosActive(1); // active killer still psycho

            TestClient lateJoiner = connectTestClient(level, lateUuid, "LateJoiner", base.add(2, 0, 0), GameType.ADVENTURE);
            // Note: connectTestClient sets mode after login, so check onLogin transition via a direct fresh login without overriding mode
            clients.add(lateJoiner);
            // Re-trigger serverTick roleless guard with ADVENTURE mode to verify serverTick sanitization too
            lateJoiner.player().getData(ModAttachments.PLAYER_PSYCHO).deserializeNBT(level.registryAccess(), stalePsychoTag);
            lateJoiner.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(500, killerUuid);
            lateJoiner.player().getInventory().setItem(0, new ItemStack(ModItems.KNIFE.get()));
            game.serverTick();
            helper.assertTrue(lateJoiner.player().isSpectator(), "Roleless player in active round must be moved to SPECTATOR");
            helper.assertTrue(lateJoiner.player().getInventory().isEmpty(), "Roleless late joiner inventory must be cleared");
            helper.assertTrue(lateJoiner.player().getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() == 0,
                    "Stale psychoTicks must be cleared for roleless player");
            helper.assertTrue(lateJoiner.player().getData(ModAttachments.PLAYER_POISON).poisonTicks == -1,
                    "Stale poisonTicks must be cleared for roleless player");
            helper.assertTrue(game.getPsychosActive() == 1,
                    "Cleaning roleless player's stale psycho must NOT decrement active killer's psychosActive");

            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase5_psycho")
    public static void psychoSlotLockDropGuardArmourAndSpectatorCollision(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            TestClient psychoClient = connectTestClient(level, "PsychoPlayer", base, GameType.ADVENTURE);
            TestClient killerClient = connectTestClient(level, "Attacker", base.add(1, 0, 0), GameType.ADVENTURE);
            TestClient specClient = connectTestClient(level, "Spectator", base.add(2, 0, 0), GameType.SPECTATOR);
            clients.addAll(List.of(psychoClient, killerClient, specClient));

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(psychoClient.player(), EquipmentProfiles.SHOP);
            game.addRole(killerClient.player(), EquipmentProfiles.RESTRICTED);

            // Spectator collision fix: living players collide with each other, NOT with spectators
            helper.assertTrue(psychoClient.player().canCollideWith(killerClient.player()),
                    "Alive survival players should collide while game is running");
            helper.assertFalse(psychoClient.player().canCollideWith(specClient.player()),
                    "Alive players must NOT collide with spectators");
            helper.assertFalse(specClient.player().canCollideWith(psychoClient.player()),
                    "Spectators must NOT collide with alive players");

            // Put an item in slot 0 so Bat goes into slot 1 while player starts on slot 5
            ServerPlayer p = psychoClient.player();
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(ModItems.KEY.get()));
            p.getInventory().selected = 5;

            PlayerPsychoState psycho = p.getData(ModAttachments.PLAYER_PSYCHO);
            helper.assertTrue(psycho.startPsycho(), "startPsycho should succeed with free hotbar slot");
            helper.assertTrue(p.getInventory().selected == 1, "startPsycho must immediately snap selected slot to Bat (slot 1)");
            helper.assertTrue(p.getMainHandItem().is(ModItems.BAT.get()), "Mainhand item must be Bat");

            // Attempt wheel scroll, hotbar switch packet, offhand swap packet, and drop item packet
            p.getInventory().swapPaint(1.0);
            helper.assertTrue(p.getInventory().selected == 1, "InventoryMixin must block scrolling off Bat");

            p.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(0));
            helper.assertTrue(p.getInventory().selected == 1, "ServerGamePacketListenerImplMixin must block hotbar switch packet");

            p.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
            helper.assertTrue(p.getMainHandItem().is(ModItems.BAT.get()) && p.getOffhandItem().isEmpty(),
                    "Server must block offhand swap of Bat during Psycho Mode");

            p.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO, Direction.DOWN));
            helper.assertTrue(p.getMainHandItem().is(ModItems.BAT.get()),
                    "Server must block dropping Bat during Psycho Mode");

            p.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS, BlockPos.ZERO, Direction.DOWN));
            helper.assertTrue(p.getMainHandItem().is(ModItems.BAT.get()),
                    "Server must block dropping stack of Bat during Psycho Mode");

            // Psycho armour absorbs first lethal hit, second hit breaks through and cleans up
            helper.assertTrue(psycho.getArmour() == GameConstants.PSYCHO_MODE_ARMOUR, "Initial psycho armour should match constant");
            GameFunctions.killPlayer(p, true, killerClient.player(), GameConstants.DeathReasons.GUN);
            helper.assertTrue(GameFunctions.isPlayerAliveAndSurvival(p), "First lethal hit must be absorbed by psycho armour");
            helper.assertTrue(psycho.getArmour() == 0, "Psycho armour should decrement to 0 after absorption");
            helper.assertTrue(psycho.getPsychoTicks() > 0 && game.getPsychosActive() == 1, "Player should remain in psycho mode after armour hit");

            GameFunctions.killPlayer(p, true, killerClient.player(), GameConstants.DeathReasons.GUN);
            helper.assertTrue(p.isSpectator(), "Second lethal hit must kill psycho player");
            helper.assertTrue(psycho.getPsychoTicks() == 0, "Psycho ticks must clear on death");
            helper.assertTrue(game.getPsychosActive() == 0, "psychosActive must decrement to 0 on psycho death");
            helper.assertFalse(p.getInventory().contains(s -> s.is(ModItems.BAT.get())), "Bat must be removed when psycho stops");

            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase5_hot_reset")
    public static void hotResetUnloadedChunkAutoRetry(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MapVariablesState mapVars = level.getData(ModAttachments.MAP_VARIABLES);
        AABB origTemplate = mapVars.getResetTemplateArea();
        Vec3i origPasteOffset = mapVars.getResetPasteOffset();

        try {
            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.cancelPendingMapReset();

            // Verify idle ticks do NOT underflow ticksUntilNextResetAttempt
            for (int i = 0; i < 5; i++) {
                game.serverTick();
            }
            helper.assertTrue(game.getTicksUntilNextResetAttempt() == -1,
                    "Idle ticksUntilNextResetAttempt must stay at -1 without underflowing");

            // Point template to unloaded far-away chunks (50000, 64, 50000)
            mapVars.setResetTemplateArea(new AABB(50000, 64, 50000, 50001, 65, 50001));
            mapVars.setResetPasteOffset(new Vec3i(0, 10, 0));
            game.queueMapReset();
            helper.assertTrue(game.isMapResetPending(), "queueMapReset should mark reset pending");

            // Tick 10 times -> attempt 1 fails due to unloaded chunks -> auto-requeues
            for (int i = 0; i < 10; i++) {
                game.serverTick();
            }
            helper.assertTrue(game.isMapResetPending(), "Unloaded chunk reset must remain pending and re-queue");
            helper.assertTrue(game.getConsecutiveResetRetries() == 1, "Retry counter should increment to 1");
            helper.assertTrue(game.getTicksUntilNextResetAttempt() == 10, "Failed reset must reschedule 10 ticks later");

            // Tick 10 more times -> attempt 2 fails -> retry counter reaches 2
            for (int i = 0; i < 10; i++) {
                game.serverTick();
            }
            helper.assertTrue(game.getConsecutiveResetRetries() == 2, "Retry counter should increment to 2");

            // Now point template & paste offset to loaded test blocks -> next retry succeeds automatically!
            BlockPos src = helper.absolutePos(new BlockPos(1, 2, 1));
            Vec3i loadedOffset = new Vec3i(4, 0, 0);
            BlockPos dst = src.offset(loadedOffset);
            level.setBlock(src, Blocks.EMERALD_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(dst, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
            mapVars.setResetTemplateArea(new AABB(src.getX(), src.getY(), src.getZ(), src.getX(), src.getY(), src.getZ()));
            mapVars.setResetPasteOffset(loadedOffset);

            for (int i = 0; i < 10; i++) {
                game.serverTick();
            }
            helper.assertFalse(game.isMapResetPending(), "Map reset must clear pending flag once loaded retry succeeds");
            helper.assertTrue(game.getConsecutiveResetRetries() == 0, "Retry counter must reset to 0 after success");
            helper.assertTrue(level.getBlockState(dst).is(Blocks.EMERALD_BLOCK),
                    "Loaded retry must clone template block into destination");

            helper.succeed();
        } finally {
            resetWorldState(level);
            mapVars.setResetTemplateArea(origTemplate);
            mapVars.setResetPasteOffset(origPasteOffset);
        }
    }

    @GameTest(template = "empty", batch = "phase5_e2e_rounds")
    public static void dynamicRestrictionsToggleAndThreeConsecutiveRounds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        MapVariablesState mapVars = level.getData(ModAttachments.MAP_VARIABLES);

        MapVariablesState.PosWithOrientation origSpawn = mapVars.getSpawnPos();
        MapVariablesState.PosWithOrientation origSpec = mapVars.getSpectatorSpawnPos();
        AABB origReady = mapVars.getReadyArea();
        Vec3i origPlayOffset = mapVars.getPlayAreaOffset();
        AABB origPlay = mapVars.getPlayArea();
        AABB origTemplate = mapVars.getResetTemplateArea();
        Vec3i origPasteOffset = mapVars.getResetPasteOffset();

        try {
            BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
            Vec3i pasteOffset = new Vec3i(4, 0, 0);
            BlockPos playBase = origin.offset(pasteOffset);
            level.setBlock(origin, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            BlockPos lampPos = playBase.above();
            level.setBlock(lampPos, ModBlocks.WALL_LAMP.get().defaultBlockState()
                    .setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);

            Vec3 readyCenter = Vec3.atBottomCenterOf(origin.offset(0, 2, 4));
            mapVars.setSpawnPos(new MapVariablesState.PosWithOrientation(readyCenter, 0f, 0f));
            mapVars.setSpectatorSpawnPos(new MapVariablesState.PosWithOrientation(readyCenter.add(0, 1, 0), 0f, 0f));
            mapVars.setReadyArea(new AABB(readyCenter.subtract(2, 1, 2), readyCenter.add(2, 3, 2)));
            mapVars.setPlayAreaOffset(pasteOffset);
            mapVars.setPlayArea(new AABB(playBase.offset(-2, -1, -2).getCenter(), playBase.offset(4, 6, 6).getCenter()));
            mapVars.setResetTemplateArea(new AABB(origin.getX(), origin.getY(), origin.getZ(),
                    origin.getX(), origin.getY(), origin.getZ()));
            mapVars.setResetPasteOffset(pasteOffset);

            for (int i = 0; i < 6; i++) {
                clients.add(connectTestClient(level, "E2E_" + i, readyCenter, GameType.ADVENTURE));
            }
            clients.forEach(TestClient::clearOutbound);

            // 1. Dynamic debug restriction toggle via /appletrain:gameSettings set restrictions
            var dispatcher = level.getServer().getCommands().getDispatcher();
            var rootSource = level.getServer().createCommandSourceStack();
            dispatcher.execute("appletrain:gameSettings set restrictions false", rootSource);
            helper.assertFalse(ServerConfig.isEnforceGameplayRestrictions(),
                    "Command must disable enforceGameplayRestrictions at runtime");
            for (TestClient client : clients) {
                boolean syncedFalse = client.drainPayloads().stream().anyMatch(p ->
                        p instanceof SyncServerConfigPayload cfg && !cfg.enforceGameplayRestrictions());
                helper.assertTrue(syncedFalse, "All clients must receive SyncServerConfigPayload(false)");
            }

            dispatcher.execute("appletrain:gameSettings set restrictions true", rootSource);
            helper.assertTrue(ServerConfig.isEnforceGameplayRestrictions(),
                    "Command must re-enable enforceGameplayRestrictions at runtime");
            for (TestClient client : clients) {
                boolean syncedTrue = client.drainPayloads().stream().anyMatch(p ->
                        p instanceof SyncServerConfigPayload cfg && cfg.enforceGameplayRestrictions());
                helper.assertTrue(syncedTrue, "All clients must receive SyncServerConfigPayload(true)");
            }

            // 2. Run 3 consecutive full rounds (three chapters) with entities/blackout/psycho
            GameState game = level.getData(ModAttachments.GAME_STATE);
            TrainState train = level.getData(ModAttachments.TRAIN_STATE);
            BlackoutState blackout = level.getData(ModAttachments.BLACKOUT_STATE);

            var modes = List.of(ModGameModes.JOURNEY, ModGameModes.JOURNEY, ModGameModes.JOURNEY);
            var effects = List.of(ModMapEffects.HARPY_EXPRESS_NIGHT, ModMapEffects.HARPY_EXPRESS_DAY, ModMapEffects.HARPY_EXPRESS_SUNDOWN);

            for (int round = 0; round < 3; round++) {
                for (TestClient client : clients) {
                    client.player().teleportTo(readyCenter.x, readyCenter.y, readyCenter.z);
                    client.player().setGameMode(GameType.ADVENTURE);
                }
                GameFunctions.startGame(level, modes.get(round), effects.get(round), GameConstants.getInTicks(5, 0));
                GameFunctions.initializeGame(level);
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE, "Round " + (round + 1) + " should be ACTIVE");

                // Execute queued hot train reset
                for (int t = 0; t < 10; t++) {
                    game.serverTick();
                }
                helper.assertFalse(game.isMapResetPending(), "Hot train reset should finish within 10 ticks");

                // Spawn round entities (body, firecracker, note, seat) + blackout + psycho to stress cleanup
                ServerPlayer p0 = clients.get(0).player();
                ServerPlayer p1 = clients.get(1).player();
                level.setBlock(lampPos, ModBlocks.WALL_LAMP.get().defaultBlockState()
                        .setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
                blackout.triggerBlackout();
                p0.getData(ModAttachments.PLAYER_PSYCHO).startPsycho();

                FirecrackerEntity fc = ModEntities.FIRECRACKER.get().create(level);
                if (fc != null) {
                    fc.setPos(playBase.getX() + 0.5, playBase.getY() + 1.0, playBase.getZ() + 0.5);
                    level.addFreshEntity(fc);
                }
                NoteEntity note = ModEntities.NOTE.get().create(level);
                if (note != null) {
                    note.setPos(playBase.getX() + 0.5, playBase.getY() + 1.0, playBase.getZ() + 0.5);
                    level.addFreshEntity(note);
                }
                SeatEntity seat = ModEntities.SEAT.get().create(level);
                if (seat != null) {
                    seat.setPos(playBase.getX() + 0.5, playBase.getY() + 1.0, playBase.getZ() + 0.5);
                    level.addFreshEntity(seat);
                }
                GameFunctions.killPlayer(p1, true, p0, GameConstants.DeathReasons.BAT);

                // Finalize round and verify zero entity/state leaks
                GameFunctions.stopGame(level);
                GameFunctions.finalizeGame(level);

                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE,
                        "Round " + (round + 1) + " should end INACTIVE");
                helper.assertTrue(game.getRoles().isEmpty(), "Role map must be empty after finalize");
                helper.assertTrue(game.getPsychosActive() == 0, "psychosActive must be 0 after finalize");
                helper.assertFalse(blackout.isBlackoutActive(), "Blackout must be inactive after finalize");
                helper.assertTrue(train.getSpeed() == 0, "Train speed must reset to 0 after finalize");
                helper.assertTrue(level.getEntities(ModEntities.PLAYER_BODY.get(), e -> true).isEmpty(),
                        "Zero PlayerBodyEntity may leak after round " + (round + 1));
                helper.assertTrue(level.getEntities(ModEntities.FIRECRACKER.get(), e -> true).isEmpty(),
                        "Zero FirecrackerEntity may leak after round " + (round + 1));
                helper.assertTrue(level.getEntities(ModEntities.NOTE.get(), e -> true).isEmpty(),
                        "Zero NoteEntity may leak after round " + (round + 1));
                helper.assertTrue(level.getEntities(ModEntities.SEAT.get(), e -> true).isEmpty(),
                        "Zero SeatEntity may leak after round " + (round + 1));
                for (TestClient client : clients) {
                    ServerPlayer sp = client.player();
                    helper.assertTrue(sp.gameMode.getGameModeForPlayer() == GameType.ADVENTURE,
                            "All players must return to ADVENTURE after finalize");
                    helper.assertTrue(sp.getInventory().isEmpty(),
                            "All inventories must be cleared after finalize");
                    helper.assertTrue(sp.getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() == 0,
                            "All psycho states must be reset after finalize");
                    helper.assertTrue(sp.getData(ModAttachments.PLAYER_POISON).poisonTicks == -1,
                            "All poison states must be reset after finalize");
                }
            }

            helper.succeed();
        } catch (Exception e) {
            helper.fail("Unexpected exception in Phase 5 E2E round test: " + e.getMessage());
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
            mapVars.setSpawnPos(origSpawn);
            mapVars.setSpectatorSpawnPos(origSpec);
            mapVars.setReadyArea(origReady);
            mapVars.setPlayAreaOffset(origPlayOffset);
            mapVars.setPlayArea(origPlay);
            mapVars.setResetTemplateArea(origTemplate);
            mapVars.setResetPasteOffset(origPasteOffset);
        }
    }

    @GameTest(template = "empty", batch = "baiyu_decks")
    public static void completeDecksAndLegacyCommands(GameTestHelper helper) {
        var book = com.mike5321.appletrain.game.story.StoryBook.BOOK;
        Set<String> names = new HashSet<>();
        for (var chapter : book.chapters()) {
            for (var card : chapter.cards()) helper.assertTrue(names.add(card.name()), "Repeated character");
            for (int iteration = 0; iteration < 12; iteration++) {
              for (int n = 6; n <= 40; n++) {
                var cards = chapter.deal(n, new java.util.Random(31L + n * 100L + iteration));
                helper.assertTrue(cards.size() == n && new HashSet<>(cards).size() == n, "Seat count " + n);
                for (var c : cards) {
                    if (chapter.code().equals("B") && c.id()==5)
                        helper.assertTrue(cards.contains(chapter.card(7)) && cards.contains(chapter.card(6)),
                                "Reduced cases must keep the ticket clerk and shipwright");
                    helper.assertTrue(cards.contains(chapter.card(c.target())), "Orphan first contact " + c.name());
                    if (chapter.code().equals("A") && c.scene() == 1)
                        helper.assertTrue(cards.containsAll(chapter.cards().subList(0, 4)), "Incomplete reunion cast");
                }
              }
            }
            helper.assertTrue(chapter.cards().stream().filter(c -> c.scene() >= 10).count() == 10, "Ten train participants");
            for (String action : book.actions().keySet()) {
                helper.assertTrue(chapter.cards().stream().filter(c -> action.equals(c.action())).count() == 5, "Action balance");
            }
        }
        helper.assertTrue(names.size() == 120, "Three full decks");
        for (String id : List.of("murder","secret_murder","loose_ends")) {
            helper.assertTrue(ModGameModes.fromId(AppleTrainMod.id(id)) == ModGameModes.JOURNEY, "Legacy launch path");
            helper.assertFalse(ModGameModes.GAME_MODES.containsKey(AppleTrainMod.id(id)), "Retired mode listed");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "baiyu_forty", timeoutTicks = 400)
    public static void fortyTravelersThreeTrips(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        var game = level.getData(ModAttachments.GAME_STATE);
        var trip = level.getData(ModAttachments.JOURNEY);
        var time = level.getData(ModAttachments.GAME_TIME);
        var train = level.getData(ModAttachments.TRAIN_STATE);
        int next = trip.nextChapter();
        try {
            Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
            for (int i = 0; i < 40; i++) clients.add(connectTestClient(level, "Trip" + i, at, GameType.ADVENTURE));
            trip.setNext(0);
            for (int chapter = 0; chapter < 3; chapter++) {
                game.setGameMode(ModGameModes.JOURNEY);
                game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
                game.setGameStatus(GameState.GameStatus.ACTIVE);
                clients.forEach(TestClient::clearOutbound);
                var players = clients.stream().map(TestClient::player).toList();
                time.setTime(12000);
                train.setSpeed(130);
                ModGameModes.JOURNEY.initializeGame(level,game,players);
                helper.assertTrue(trip.size()==40 && trip.chapter()==chapter,"40 assignments in chapter "+chapter);
                var byId = new java.util.HashMap<Integer,ServerPlayer>();
                for (var client : clients) {
                    var p = client.player();
                    var c = trip.card(p.getUUID());
                    helper.assertTrue(byId.put(c.id(),p)==null,"Duplicate assignment");
                    var key=p.getInventory().getItem(0);
                    equip(helper,trip,p);
                    helper.assertTrue(key.is(ModItems.KEY.get()) && key.get(net.minecraft.core.component.DataComponents.LORE)
                            .lines().getFirst().getString().equals("Room "+c.room()),"Key matches card");
                    helper.assertTrue(p.getInventory().countItem(ModItems.LETTER.get())==0 && !game.canUseKillerFeatures(p),"No letter or shop");
                    helper.assertFalse(client.channel().outboundMessages().stream().anyMatch(packet ->
                            packet instanceof ClientboundSetTitleTextPacket || packet instanceof ClientboundSetSubtitleTextPacket
                            || packet instanceof ClientboundSetActionBarTextPacket || packet instanceof ClientboundSystemChatPacket
                            || packet instanceof ClientboundSoundPacket || packet instanceof ClientboundSoundEntityPacket),
                            "Dealing a card must not trigger titles, hints, chat or sounds");
                    var packets=client.drainPayloads().stream().filter(x -> x instanceof SyncPlayerStatePayload data
                            && data.kind()==PlayerStateKind.STORY).map(x -> (SyncPlayerStatePayload)x).toList();
                    helper.assertTrue(packets.size()==1 && packets.getFirst().entityId()==p.getId()
                            && packets.getFirst().data().getString("task").equals(c.task()),"Only own private card is delivered");
                }
                var me=byId.get(1);
                UUID id=me.getUUID();
                var card=trip.card(id);
                helper.assertTrue(trip.view(id).getList("directory",10).size()==39,"Directory includes every other passenger");
                var peer=byId.get(card.target());
                var friend=byId.get(card.friend());
                if (chapter == 0) {
                    helper.assertTrue(trip.view(byId.get(5).getUUID()).getCompound("case").contains("history"), "Photographer gets a separate case");
                    helper.assertFalse(trip.act(byId.get(5), "diner"), "Outsider cannot issue invitation");
                    trip.meet(me,byId.get(3),false);
                    trip.meet(byId.get(3),me,false);
                    helper.assertFalse(trip.view(id).getBoolean("personal"), "Meeting the leader does not find a sibling");
                    helper.assertTrue(trip.act(me, "door") && trip.act(peer, "brother"), "Agree to meet");
                }
                trip.meet(me,peer,false);
                helper.assertTrue(trip.view(id).getInt("score")==0,"One-sided claim blocked");
                trip.meet(peer,me,false);
                trip.meet(me,friend,false);
                trip.meet(friend,me,false);
                if (chapter == 0) {
                    helper.assertTrue(trip.view(id).getInt("score")==1, "Meeting alone cannot satisfy a personal decision");
                    helper.assertTrue(trip.act(peer,"window") && trip.act(me,"verify")
                            && trip.act(peer,"family") && trip.act(peer,"safe") && trip.act(me,"respect"),
                            "Complete private reunion and publication instruction");
                }
                var scripted = new TreeMap<>(byId);
                if (chapter==0) scripted.keySet().removeIf(n -> n <= 4);
                startStories(helper,trip,scripted,false);
                progressStories(helper,trip,scripted,false,me);
                helper.assertTrue(trip.view(id).getInt("score")==2,"Personal goal and contact");
                if (chapter==0) {
                    int index=players.indexOf(me);
                    level.getServer().getPlayerList().remove(me);
                    var again=connectTestClient(level,id,me.getGameProfile().getName(),at,GameType.ADVENTURE);
                    clients.set(index,again);
                    helper.assertTrue(again.drainPayloads().stream().anyMatch(p -> p instanceof SyncPlayerStatePayload data
                            && data.kind()==PlayerStateKind.STORY && data.data().getInt("score")==2
                            && data.data().getString("task").equals(card.task())), "Rejoin restores personal progress");
                }
                if (chapter == 0) {
                    var p = clients.getFirst().player();
                    var q = clients.get(1).player();
                    p.teleportTo(at.x + 12, at.y, at.z);
                    helper.assertTrue(trip.meet(p,q,false).contains("五格"),"Remote witness must fail");
                    p.teleportTo(at.x,at.y,at.z);
                    helper.assertTrue(trip.vote(p,true).contains("没有"),"Out-of-window vote");
                }
                for (int i=1;i<=3;i++) {
                    time.setTime(12000-i*2400);
                    trip.tick(level);
                    helper.assertTrue(trip.view(id).contains("question") && trip.view(id).contains("reports"),"Poll opens with public reports");
                    for (var client : clients) {
                        var uuid=client.player().getUUID();
                        helper.assertTrue(trip.view(uuid).getInt("weight") == (trip.card(uuid).scene()==9+i ? 2 : 1),"Correct incident weight");
                        trip.vote(client.player(),false);
                        trip.vote(client.player(),true);
                    }
                    time.setTime(12000-i*2400-600);
                    trip.tick(level);
                    helper.assertTrue(trip.delays()==i && train.getSpeed()<130,"Slow or stop train");
                }
                progressStories(helper,trip,scripted,false,null);
                assertResolved(helper,trip,scripted);
                for (int i=0;i<300;i++) trip.tick(level);
                helper.assertTrue(train.getSpeed()==130,"Temporary event restores speed");
                if (chapter == 0) {
                    var editor = byId.get(4);
                    var partner = byId.get(trip.card(editor.getUUID()).friend());
                    trip.meet(editor,partner,false);
                    trip.meet(partner,editor,false);
                    time.setTime(3000);
                    trip.tick(level);
                    trip.meet(editor,byId.get(8),false);
                    trip.meet(byId.get(8),editor,false);
                    var view = trip.view(editor.getUUID());
                    helper.assertTrue(view.getBoolean("substitute") && view.getInt("score") == 2
                            && !view.getBoolean("success") && !view.getBoolean("personal"), "Friend + vote + substitute cannot replace editing");
                }
                var engineer=clients.stream().map(TestClient::player).filter(p -> trip.card(p.getUUID()).action().equals("抢修")).findFirst().orElseThrow();
                var guarantor=clients.stream().map(TestClient::player).filter(p -> trip.card(p.getUUID()).action().equals("担保")
                        && trip.card(p.getUUID()).scene()!=trip.card(engineer.getUUID()).scene()).findFirst().orElseThrow();
                trip.meet(engineer,guarantor,true);
                trip.meet(guarantor,engineer,true);
                helper.assertTrue(trip.delays()==2,"Repair recovers one delay");
                var reloaded=new com.mike5321.appletrain.game.story.JourneyState();
                reloaded.deserializeNBT(level.registryAccess(),trip.serializeNBT(level.registryAccess()));
                helper.assertTrue(reloaded.view(id).equals(trip.view(id)), "Journey survives save and reload");
                time.setTime(0);
                trip.tick(level);
                helper.assertTrue(trip.view(id).getString("end").contains("此行如愿")
                        && trip.view(id).getString("end").contains("错过接驳"),"Personal success despite delay");
                for (var client:clients) client.player().getInventory().clearContent();
                game.clearRoleMap();
            }
            helper.succeed();
        } finally {
            trip.setNext(next);
            disconnectTestClients(level,clients);
            resetWorldState(level);
        }
    }
    private static void witness(ServerPlayer first, ServerPlayer second) {
        var trip = first.level().getData(ModAttachments.JOURNEY);
        trip.meet(first,second,false);
        trip.meet(second,first,false);
    }

    @GameTest(template = "empty", batch = "baiyu_reunion", timeoutTicks = 400)
    public static void fourPlayerReunionBranches(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var game = level.getData(ModAttachments.GAME_STATE);
        var trip = level.getData(ModAttachments.JOURNEY);
        var time = level.getData(ModAttachments.GAME_TIME);
        var vars = level.getData(ModAttachments.MAP_VARIABLES);
        var ready = vars.getReadyArea();
        var offset = vars.getPlayAreaOffset();
        var spawn = vars.getSpawnPos();
        var dispatcher = level.getServer().getCommands().getDispatcher();
        var source = level.getServer().createCommandSourceStack();
        int original = trip.nextChapter();
        var clients = new ArrayList<TestClient>();
        var at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
        try {
            vars.setReadyArea(new AABB(at.subtract(2, 1, 2), at.add(2, 3, 2)));
            vars.setPlayAreaOffset(Vec3i.ZERO);
            vars.setSpawnPos(new MapVariablesState.PosWithOrientation(at, 0, 0));
            trip.setNext(2);
            for (int i=0; i<3; i++) clients.add(connectTestClient(level,"Cast"+i,at,GameType.ADVENTURE));
            helper.assertFalse(GameFunctions.startRehearsal(level), "Reject wrong cast size");
            clients.add(connectTestClient(level,"Cast3",at,GameType.ADVENTURE));
            for (int path=0; path<5; path++) {
                for (var c : clients) c.player().teleportTo(at.x,at.y,at.z);
                helper.assertTrue(dispatcher.execute("appletrain:story rehearsal",source)==1, "Rehearsal starts");
                GameFunctions.initializeGame(level);
                helper.assertTrue(trip.rehearsal() && trip.size()==4 && trip.nextChapter()==2, "No chapter consumed");
                var cast = new java.util.HashMap<Integer,ServerPlayer>();
                for (var c : clients) {
                    var player = c.player();
                    var view = trip.view(player.getUUID());
                    cast.put(trip.card(player.getUUID()).id(),player);
                    equip(helper,trip,player);
                    helper.assertTrue(view.contains("case") && !view.contains("friend") && !view.contains("wish")
                            && !view.getBoolean("personal"), "Clean slate, no unreachable objectives");
                }
                var clock = cast.get(1);
                var singer = cast.get(2);
                var leader = cast.get(3);
                var editor = cast.get(4);
                helper.assertFalse(trip.act(leader,"family") || trip.act(editor,"print")
                        || trip.act(clock,"safe") || trip.act(singer,"verify"),"Invalid role or phase blocked");
                helper.assertTrue(dispatcher.execute("appletrain:story act diner",clock.createCommandSourceStack())==1,
                        "Player command begins invitation");
                helper.assertFalse(trip.act(clock,"door"),"Cannot change invite after sending");
                helper.assertTrue(trip.act(editor,"consult") && trip.act(leader,"offer"),"Independent initiators");
                if (path == 0) {
                    helper.assertTrue(trip.act(singer,"brother"),"Direct route");
                    witness(singer,leader);
                    trip.meet(clock,singer,false);
                    helper.assertFalse(trip.act(singer,"window"),"Unilateral meeting not enough");
                    trip.meet(singer,clock,false);
                    witness(leader,singer);
                    helper.assertTrue(trip.act(singer,"counter") && !trip.act(clock,"verify")
                            && trip.act(clock,"retry") && trip.act(singer,"window"), "Retry mismatched proof");
                    helper.assertFalse(trip.view(editor.getUUID()).getCompound("case").toString().contains("橱窗"),
                            "Editor does not receive the answer");
                    var saved = trip.serializeNBT(level.registryAccess());
                    trip.deserializeNBT(level.registryAccess(),saved);
                    helper.assertTrue(trip.act(clock,"verify") && trip.act(singer,"family"),"Private recognition survives save");
                    helper.assertFalse(trip.view(leader.getUUID()).getCompound("case").toString().contains("相认")
                            || trip.view(editor.getUUID()).getCompound("case").toString().contains("相认"), "Kinship stays private");
                    helper.assertTrue(trip.act(singer,"safe") && !trip.act(editor,"print"),"Two signatures required");
                    helper.assertTrue(trip.act(clock,"respect") && settle(helper,trip,editor,"print",cast),"Print authorised notice");
                    helper.assertTrue(wallet(trip,editor).getInt("coins")==15
                            && editor.getInventory().countItem(ModItems.STORY_PROP.get())==0,"Advertisement prepaid exactly once");
                    helper.assertFalse(trip.act(editor,"hold") || trip.act(singer,"blank"), "No changing final decisions");
                    helper.assertTrue(trip.view(singer.getUUID()).getCompound("case").getString("status").contains("只登"), "Proof returned");
                } else if (path == 1) {
                    helper.assertTrue(trip.act(singer,"relay"),"Message route");
                    witness(leader,clock);
                    helper.assertFalse(trip.act(singer,"safe"),"Cannot relay without collecting a message");
                    witness(singer,leader);
                    witness(leader,clock);
                    helper.assertTrue(trip.act(singer,"blank") && !trip.act(clock,"respect")
                            && trip.act(clock,"withdraw") && !trip.act(editor,"print") && trip.act(editor,"hold"),
                            "Confidential relay and veto");
                } else if (path == 2) {
                    helper.assertTrue(trip.act(singer,"decline") && trip.act(leader,"standdown")
                            && !trip.act(singer,"brother") && trip.act(clock,"withdraw")
                            && !trip.act(editor,"print") && trip.act(editor,"hold"), "Refusal is a full resolution");
                } else if (path == 3) {
                    helper.assertTrue(trip.act(singer,"editor"), "Escort to newsroom");
                    witness(leader,singer);
                    witness(singer,editor);
                    witness(singer,leader);
                    helper.assertTrue(!trip.act(singer,"family") && trip.act(singer,"peace")
                            && trip.act(singer,"original") && trip.act(clock,"respect") && settle(helper,trip,editor,"print",cast),
                            "Editor cannot replace verification");
                } else {
                    int index = clients.indexOf(clients.stream().filter(c->c.player()==singer).findFirst().orElseThrow());
                    var uuid = singer.getUUID();
                    var profile = singer.getGameProfile().getName();
                    level.getServer().getPlayerList().remove(singer);
                    helper.assertFalse(trip.act(clock,"archive") || trip.act(editor,"hold"), "Wait until late stage");
                    time.setTime(3000);
                    trip.tick(level);
                    helper.assertFalse(trip.view(clock.getUUID()).contains("question"),"No votes in rehearsal");
                    helper.assertTrue(trip.act(clock,"archive") && !trip.act(editor,"print") && trip.act(editor,"hold")
                            && trip.act(leader,"standdown"),"Seal unanswered invitation");
                    helper.assertFalse(trip.view(uuid).getBoolean("personal"), "Absence cannot sign for the singer");
                    var back = connectTestClient(level,uuid,profile,at,GameType.ADVENTURE);
                    clients.set(index,back);
                    equip(helper,trip,back.player());
                    helper.assertTrue(trip.act(back.player(),"decline"),"Only returning singer can sign her own decision");
                }
                trip.tick(level);
                for (var c : clients) {
                    var view = trip.view(c.player().getUUID());
                    helper.assertTrue(view.getBoolean("finished") && view.getBoolean("success")
                            && view.getInt("score")==1 && view.getCompound("case").getInt("count")==0,
                            "Each actor earned their own ending on path "+path);
                }
                helper.assertFalse(trip.act(clock,"door"), "No actions after settlement");
                GameFunctions.finalizeGame(level);
            }
            helper.succeed();
        } finally {
            disconnectTestClients(level,clients);
            resetWorldState(level);
            vars.setReadyArea(ready);
            vars.setPlayAreaOffset(offset);
            vars.setSpawnPos(spawn);
            trip.requestRehearsal(null);
            trip.setNext(original);
        }
    }
    private static CompoundTag wallet(JourneyState trip, ServerPlayer p) {
        return trip.view(p.getUUID()).getCompound("wallet");
    }

    private static void equip(GameTestHelper helper, JourneyState trip, ServerPlayer p) {
        var inventory=p.getInventory();
        var w=wallet(trip,p);
        helper.assertTrue(w.getInt("coins")==12 && inventory.countItem(ModItems.STORY_PURSE.get())==1,
                "Each passenger has a purse and twelve coins");
        for (int i=0;i<9;i++) if (inventory.getItem(i).is(ModItems.STORY_PROP.get())) {
            helper.assertTrue(inventory.getItem(i).getHoverName().getString().equals(w.getString("prop")), "Role-specific prop");
            inventory.selected=i;
            return;
        }
        helper.fail("Missing physical prop");
    }

    private static boolean settle(GameTestHelper helper, JourneyState trip, ServerPlayer p,
                                  String key,Map<Integer,ServerPlayer> cast) {
        if (!trip.act(p,key)) return false;
        var preview=wallet(trip,p);
        if (!preview.contains("bill")) return true;
        String token=preview.getString("bill");
        helper.assertFalse(trip.view(p.getUUID()).getBoolean("personal"),"Preview does not settle "+key);
        helper.assertTrue(trip.trade(p,token,true),"Send "+key+" "+preview.getString("summary"));
        if (wallet(trip,p).getBoolean("waiting")) {
            var peer=cast.values().stream().filter(q -> q!=p && wallet(trip,q).getString("bill").equals(token))
                    .findFirst().orElseThrow();
            helper.assertFalse(trip.trade(p,token,true),"No self-confirmation");
            helper.assertTrue(trip.trade(peer,token,true),"Accept "+key);
            helper.assertFalse(trip.trade(peer,token,true),"No duplicate receipt");
        }
        helper.assertFalse(trip.trade(p,token,true),"No duplicate charge");
        return true;
    }

    private static void startStories(GameTestHelper helper, JourneyState trip, Map<Integer,ServerPlayer> cast, boolean alternate) {
        var players = List.copyOf(cast.values());
        for (var p : players) {
            var view = trip.view(p.getUUID()).getCompound("case");
            helper.assertTrue(view.getInt("count") > 0, "Every profession can initiate");
            String key = view.getString("cmd" + (alternate ? view.getInt("count")-1 : 0));
            var wrong = players.getFirst() == p ? players.getLast() : players.getFirst();
            helper.assertFalse(trip.act(wrong,key), "Other roles cannot submit a statement");
            equip(helper,trip,p);
            helper.assertTrue(trip.act(p,key) && !trip.act(p,key), "Action allowed only once");
            helper.assertFalse(trip.view(p.getUUID()).getBoolean("personal"), "Statement alone is not a decision");
        }
        for (var a : players) for (var b : players) {
            var card = trip.card(a.getUUID());
            var other = trip.card(b.getUUID());
            if (card.scene() == other.scene() && card.id() < other.id()) witness(a,b);
        }
    }

    private static void progressStories(GameTestHelper helper, JourneyState trip, Map<Integer,ServerPlayer> cast,
                                        boolean alternate, ServerPlayer outside) {
        progressStories(helper,trip,cast,alternate,outside,new HashSet<>(),new HashSet<>());
    }

    // Extra playthroughs for trade options that neither the first nor last route visits.
    private static Set<String> additionalRoute(String code) {
        var steps=switch (code) {
            case "A06" -> List.of("20b_2");
            case "A09" -> List.of("28b_2");
            case "B01" -> List.of("2b_2");
            case "B02" -> List.of("5b_2");
            case "B05" -> List.of("17b_2","18b_4");
            case "C01" -> List.of("1b_2");
            case "C03" -> List.of("10b_2");
            case "C04" -> List.of("13b_2","14b_2");
            case "C05" -> List.of("16b_2");
            case "C06" -> List.of("20b_2","19b_2","21b_2");
            case "C09" -> List.of("30b_2","28c_2");
            default -> List.<String>of();
        };
        Set<String> keys=new HashSet<>();
        for (String step : steps) keys.add(code+"_"+step);
        return keys;
    }

    private static void progressStories(GameTestHelper helper, JourneyState trip, Map<Integer,ServerPlayer> cast,
                                        boolean alternate, ServerPlayer outside,Set<String> requested,Set<String> trades) {
        for (int pass = 0; pass < 20; pass++) {
            boolean changed = false;
            for (var p : cast.values()) {
                var view = trip.view(p.getUUID()).getCompound("case");
                String hint = view.getString("next");
                if (view.getString("cmd0").equals("C08_27c_2") && view.getInt("count")==2)
                    helper.assertFalse(hint.contains("同案人再互点") || hint.contains("案外乘客"),
                            "No extra witness after landlord returns the key");
                if (hint.contains("案外乘客") || hint.contains("同案人再互点")) {
                    var other = outside != null ? outside : cast.values().stream().filter(q -> q != p).findFirst().orElseThrow();
                    witness(p,other);
                    changed = true;
                    view = trip.view(p.getUUID()).getCompound("case");
                }
                int size = view.getInt("count");
                if (size == 0) continue;
                helper.assertTrue(size<=4, "Choices fit screen");
                String key = view.getString("cmd"+(alternate ? size-1 : 0));
                for (int i=0;i<size;i++) if (requested.remove(view.getString("cmd"+i))) {
                    key=view.getString("cmd"+i);
                    break;
                }
                helper.assertTrue(!key.endsWith("seal") && settle(helper,trip,p,key,cast), "Unlocked choice "+key);
                for (int i=0;i<size;i++) if (view.getString("cmd"+i).equals(key)
                        && view.getString("label"+i).startsWith("◇")) trades.add(key);
                changed = true;
            }
            if (!changed) return;
        }
        helper.fail("No stable stopping point");
    }

    private static void assertResolved(GameTestHelper helper, JourneyState trip, Map<Integer,ServerPlayer> cast) {
        cast.forEach((id,p) -> {
            var view = trip.view(p.getUUID());
            var scene = view.getCompound("case");
            helper.assertTrue(view.getBoolean("personal") && !scene.getString("outcome").isEmpty()
                    && scene.getInt("count")==0, "Blocked: "+view.getString("title")+" #"+id+" "+scene.getString("next"));
        });
    }

    @GameTest(template = "empty", batch = "baiyu_all_cases", timeoutTicks = 600)
    public static void allScriptedCasesAndBothPollResults(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var game = level.getData(ModAttachments.GAME_STATE);
        var trip = level.getData(ModAttachments.JOURNEY);
        var time = level.getData(ModAttachments.GAME_TIME);
        var vars = level.getData(ModAttachments.MAP_VARIABLES);
        var ready = vars.getReadyArea();
        var at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
        var clients = new ArrayList<TestClient>();
        int next = trip.nextChapter();
        int completed = 0;
        var trades = new HashSet<String>();
        try {
            vars.setReadyArea(new AABB(at.subtract(2, 1, 2), at.add(2, 3, 2)));
            for (int i=0; i<4; i++) clients.add(connectTestClient(level,"Actor"+i,at,GameType.ADVENTURE));
            for (int chapter=0; chapter<3; chapter++) for (int scene=1; scene<=12; scene++) {
                if (chapter==0 && scene==1) continue;
                var trial = new StoryBook.Rehearsal(chapter,scene);
                for (int route=0;route<3;route++) {
                    boolean alternate=route==1;
                    var requested=route==2 ? additionalRoute(trial.code()) : new HashSet<String>();
                    if (route==2 && requested.isEmpty()) continue;
                    var players = clients.stream().limit(trial.cast().size()).map(TestClient::player).toList();
                    for (var c : clients) {
                        var p = c.player();
                        p.getInventory().clearContent();
                        p.teleportTo(at.x+(players.contains(p)?0:12),at.y,at.z);
                        c.clearOutbound();
                    }
                    var command = "appletrain:story rehearsal "+trial.code();
                    helper.assertTrue(level.getServer().getCommands().getDispatcher().execute(command,
                            level.getServer().createCommandSourceStack())==1,command);
                    time.setTime(12000);
                    game.setGameStatus(GameState.GameStatus.ACTIVE);
                    ModGameModes.JOURNEY.initializeGame(level,game,players);
                    var cast = new TreeMap<Integer,ServerPlayer>();
                    for (var p : players) cast.put(trip.card(p.getUUID()).id(),p);
                    helper.assertTrue(trip.chapter()==chapter && trip.nextChapter()==next && trip.rehearsal()
                            && cast.size()==trial.cast().size(),"Correct cast "+trial.code());
                    startStories(helper,trip,cast,alternate);
                    if (trial.code().equals("A04") && !alternate) {
                        helper.assertFalse(trip.act(cast.get(15),"A04_15b_2"),"No ticket holder disclosure without consent");
                        helper.assertFalse(trip.view(cast.get(13).getUUID()).getCompound("case")
                                .getString("history").contains("只准说座位"),"Private request stays with the ticket clerk");
                    }
                    if (trial.code().equals("C02") && alternate)
                        helper.assertFalse(trip.act(cast.get(5),"C02_5b_1"),"Both people must agree to split records");
                    if (trial.code().equals("B02") && !alternate)
                        helper.assertFalse(trip.act(cast.get(5),"B02_5b_1"),"Cannot inherit before hearing the terms");
                    var before = trip.view(players.getFirst().getUUID());
                    var saved = trip.serializeNBT(level.registryAccess());
                    trip.deserializeNBT(level.registryAccess(),saved);
                    helper.assertTrue(before.equals(trip.view(players.getFirst().getUUID())), "Restored choices and meetings");
                    progressStories(helper,trip,cast,alternate,null,requested,trades);
                    if (scene>=10 || trial.code().equals("A02")) {
                        trip.tick(level);
                        for (var p : players) {
                            helper.assertTrue(trip.view(p.getUUID()).contains("question"),"Trial vote "+trial.code());
                            trip.vote(p,alternate);
                        }
                        trip.tick(level);
                        helper.assertTrue(trip.delays()==(alternate?1:0),"Trial delay");
                        progressStories(helper,trip,cast,alternate,null,requested,trades);
                    }
                    helper.assertTrue(requested.isEmpty(),"Missed exchanges "+requested);
                    assertResolved(helper,trip,cast);
                    if (trial.code().equals("B02") && !alternate) {
                        var captain=cast.get(5);
                        int charge=route==2 ? 4 : 8;
                        helper.assertTrue(wallet(trip,captain).getInt("coins")==12-charge
                                && wallet(trip,cast.get(6)).getInt("coins")==4+charge
                                && captain.getInventory().countItem(ModItems.STORY_PROP.get())==3
                                && cast.get(6).getInventory().countItem(ModItems.STORY_PROP.get())==0,
                                "Ticket and deed received, eight coins paid exactly once");
                    }
                    if (trial.code().equals("C04")) {
                        helper.assertTrue(cast.get(14).getInventory().countItem(ModItems.STORY_PROP.get())==
                                (route==2 ? 11 : alternate ? 1 : 2), "Postcard quantities match receipt");
                    }
                    trip.tick(level);
                    for (var p : players) {
                        var view = trip.view(p.getUUID());
                        helper.assertTrue(view.getBoolean("finished") && view.getBoolean("success")
                                && view.getInt("score")==1,"Rehearsal only counts personal ending");
                        if (route!=2) completed++;
                    }
                    game.clearRoleMap();
                    game.setGameStatus(GameState.GameStatus.INACTIVE);
                }
            }
            helper.assertTrue(trades.size()==69,"Expected all 69 scripted trade options, got "+trades.size());
            helper.assertTrue(completed==232,"Both runs for all 116 roles");
            helper.succeed();
        } finally {
            disconnectTestClients(level,clients);
            resetWorldState(level);
            vars.setReadyArea(ready);
            trip.setNext(next);
            trip.requestRehearsal(null);
        }
    }

    @GameTest(template = "empty", batch = "baiyu_custody", timeoutTicks = 400)
    public static void physicalHandoverAndCoins(GameTestHelper helper) throws Exception {
        var level=helper.getLevel();
        var game=level.getData(ModAttachments.GAME_STATE);
        var trip=level.getData(ModAttachments.JOURNEY);
        var time=level.getData(ModAttachments.GAME_TIME);
        var at=Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        var clients=new ArrayList<TestClient>();
        int next=trip.nextChapter();
        try {
            for (int i=0;i<4;i++) clients.add(connectTestClient(level,"Cash"+i,at,GameType.ADVENTURE));
            var cast=new TreeMap<Integer,ServerPlayer>();
            var players=clients.stream().map(TestClient::player).toList();
            game.setGameMode(ModGameModes.JOURNEY);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            trip.requestRehearsal(new StoryBook.Rehearsal(1,2));
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            time.setTime(12000);
            ModGameModes.JOURNEY.initializeGame(level,game,players);
            players.forEach(p->cast.put(trip.card(p.getUUID()).id(),p));
            var buyer=cast.get(5);
            var smith=cast.get(6);
            var clerk=cast.get(7);
            var lawyer=cast.get(8);
            var inv=buyer.getInventory();
            inv.selected=0;
            helper.assertFalse(trip.act(buyer,"B02_5a_1"),"A room key cannot serve as the paddle");
            inv.selected=1;
            buyer.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.DROP_ITEM,BlockPos.ZERO,Direction.DOWN));
            helper.assertTrue(inv.getItem(1).is(ModItems.STORY_PROP.get()),"Dropping cargo cannot bypass consent");
            var paddle=inv.getItem(1).copy();
            inv.setItem(1,smith.getInventory().getItem(1).copy());
            inv.selected=1;
            helper.assertFalse(trip.act(buyer,"B02_5a_1"),"Other player's item cannot be used");
            helper.assertTrue(trip.reissue(buyer),"Restore own cargo");
            inv.setItem(1,paddle);
            helper.assertFalse(trip.act(buyer,"B02_5a_1"),"Old serial invalid after reissue");
            helper.assertTrue(trip.reissue(buyer),"Restore cargo again");
            startStories(helper,trip,cast,false);
            helper.assertTrue(trip.act(clerk,"B02_7b_1"),"Ticket preview");
            String first=wallet(trip,clerk).getString("bill");
            helper.assertFalse(trip.trade(buyer,first,true),"Private preview cannot be accepted");
            helper.assertTrue(trip.trade(clerk,first,true),"Offer ticket");
            helper.assertFalse(trip.trade(lawyer,first,true),"Wrong person cannot accept");
            helper.assertFalse(wallet(trip,lawyer).contains("bill"),"Offer only visible to participants");
            helper.assertTrue(trip.trade(buyer,first,false),"Refuse ticket");
            helper.assertFalse(trip.trade(buyer,first,true) || trip.act(smith,"B02_6b_1")
                    || trip.view(clerk.getUUID()).getBoolean("personal"),"Refusal grants no proof");
            helper.assertTrue(trip.act(clerk,"B02_7b_1"),"Retry ticket");
            String token=wallet(trip,clerk).getString("bill");
            helper.assertTrue(trip.trade(clerk,token,true),"Retry offer");
            buyer.teleportTo(at.x+10,at.y,at.z);
            helper.assertFalse(trip.trade(buyer,token,true),"Too far at acceptance");
            buyer.teleportTo(at.x,at.y,at.z);
            for (int i=3;i<9;i++) inv.setItem(i,new ItemStack(ModItems.KEY.get()));
            helper.assertFalse(trip.trade(buyer,token,true),"Full hotbar blocks handover");
            helper.assertTrue(clerk.getInventory().countItem(ModItems.STORY_PROP.get())==1,"Ticket stays with sender");
            for (int i=3;i<9;i++) inv.setItem(i,ItemStack.EMPTY);
            helper.assertTrue(trip.trade(buyer,token,true) && trip.reissue(clerk)
                    && clerk.getInventory().countItem(ModItems.STORY_PROP.get())==0,"Cannot reissue a delivered ticket");
            helper.assertTrue(trip.act(smith,"B02_6b_1") && trip.act(lawyer,"B02_8b_1"),"Authorize partnership");
            var hint=trip.view(smith.getUUID()).getCompound("case").getString("next");
            helper.assertTrue(hint.contains("渡船女掌舵") && hint.contains("待签"),"Deed signer must know to stay");
            helper.assertFalse(trip.pay(buyer,buyer,1) || trip.pay(buyer,lawyer,13)
                    || trip.pay(buyer,lawyer,-1),"No self, excess or negative payments");
            var dispatcher=level.getServer().getCommands().getDispatcher();
            helper.assertTrue(dispatcher.execute("appletrain:story pay "+lawyer.getGameProfile().getName()+" 6",
                    buyer.createCommandSourceStack())==1,"Transfer through player command");
            String gift=wallet(trip,buyer).getString("bill");
            helper.assertTrue(trip.trade(buyer,gift,true) && trip.trade(lawyer,gift,true)
                    && !trip.trade(lawyer,gift,true),"Gift transferred once");
            helper.assertTrue(wallet(trip,buyer).getInt("coins")==6 && wallet(trip,lawyer).getInt("coins")==18
                    && !trip.view(buyer.getUUID()).getBoolean("personal"),"Gift cannot pay berth fee");
            helper.assertTrue(trip.act(buyer,"B02_5b_1"),"Quote whole cost");
            helper.assertTrue(wallet(trip,buyer).getInt("after")==-2,"Shortfall preview");
            String full=wallet(trip,buyer).getString("bill");
            helper.assertFalse(trip.trade(buyer,full,true),"Insufficient funds cannot authorize");
            helper.assertTrue(trip.trade(buyer,full,false),"Cancel quote");
            helper.assertTrue(trip.act(buyer,"B02_5b_2"),"Quote shared fee");
            String shared=wallet(trip,buyer).getString("bill");
            helper.assertTrue(trip.trade(buyer,shared,true),"Offer shared fee");
            helper.assertTrue(wallet(trip,buyer).getInt("after")==2 && wallet(trip,smith).getInt("after")==8
                    && wallet(trip,smith).getString("terms").contains("柜台代收 8")
                    && wallet(trip,buyer).contains("proof") && !wallet(trip,smith).contains("proof"),"Private net amounts");
            var ticket=inv.removeItemNoUpdate(3);
            helper.assertFalse(trip.trade(smith,shared,true),"Missing ticket before acceptance");
            inv.setItem(3,ticket);
            helper.assertTrue(wallet(trip,buyer).getInt("coins")==6 && wallet(trip,smith).getInt("coins")==12
                    && smith.getInventory().countItem(ModItems.STORY_PROP.get())==1,"No partial debit or delivery");
            trip.deserializeNBT(level.registryAccess(),trip.serializeNBT(level.registryAccess()));
            helper.assertFalse(trip.trade(smith,shared,true),"Outstanding offers expire on restart");
            helper.assertTrue(settle(helper,trip,buyer,"B02_5b_2",cast),"Settle after restart");
            var id=buyer.getUUID();
            var name=buyer.getGameProfile().getName();
            level.getServer().getPlayerList().remove(buyer);
            var again=connectTestClient(level,id,name,at,GameType.ADVENTURE);
            clients.set(players.indexOf(buyer),again);
            helper.assertTrue(wallet(trip,again.player()).getInt("coins")==2
                    && wallet(trip,smith).getInt("coins")==8
                    && again.player().getInventory().countItem(ModItems.STORY_PROP.get())==3
                    && trip.view(id).getBoolean("personal"),"Rejoin preserves balances, evidence, deed and goal");
            trip.tick(level);
            helper.assertFalse(trip.pay(again.player(),smith,1) || trip.reissue(again.player()),"Closed journey immutable");
            helper.succeed();
        } finally {
            disconnectTestClients(level,clients);
            resetWorldState(level);
            trip.setNext(next);
            trip.requestRehearsal(null);
        }
    }

    @GameTest(template = "empty", batch = "baiyu_contacts", timeoutTicks = 400)
    public static void privateContactsAndAbsence(GameTestHelper helper) {
        var level=helper.getLevel();
        var clock=(net.minecraft.world.level.storage.ServerLevelData)level.getLevelData();
        long initial=clock.getGameTime();
        var game=level.getData(ModAttachments.GAME_STATE);
        var trip=level.getData(ModAttachments.JOURNEY);
        var clients=new ArrayList<TestClient>();
        int next=trip.nextChapter();
        var at=Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        try {
            for (int i=0;i<4;i++) clients.add(connectTestClient(level,"Desk"+i,at,GameType.ADVENTURE));
            game.setGameMode(ModGameModes.JOURNEY);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            level.getData(ModAttachments.GAME_TIME).setTime(12000);
            var players=clients.stream().map(TestClient::player).toList();
            trip.requestRehearsal(new StoryBook.Rehearsal(1,2));
            ModGameModes.JOURNEY.initializeGame(level,game,players);
            var cast=new TreeMap<Integer,ServerPlayer>();
            players.forEach(p->{ cast.put(trip.card(p.getUUID()).id(),p); equip(helper,trip,p); });
            var me=cast.get(5);
            var clerk=cast.get(7);
            var smith=cast.get(6);
            var lawyer=cast.get(8);
            UUID a=me.getUUID(), b=clerk.getUUID(), c=lawyer.getUUID();
            var directory=trip.view(a).getList("directory",10);
            helper.assertTrue(directory.size()==3 && directory.getCompound(0).getInt("id")==7
                    && !directory.getCompound(0).contains("task"),"Only public details, first contact first");
            trip.locate(me,7);
            var offer=trip.view(b).getList("invites",10).getCompound(0);
            String token=offer.getString("token");
            helper.assertTrue(offer.getBoolean("incoming") && !token.isEmpty()
                    && trip.view(c).getList("invites",10).isEmpty(),"Private invite");
            trip.respond(lawyer,token,true);
            trip.respond(me,token,true);
            helper.assertFalse(trip.view(a).contains("guide"),"No self or third-party consent");
            trip.respond(clerk,token,true);
            helper.assertTrue(trip.view(a).contains("guide") && trip.view(b).contains("guide")
                    && !trip.view(c).contains("guide"),"Pair only");
            helper.assertFalse(trip.view(a).getCompound("case").getString("meetings").contains("✓"),"Consent is not evidence");
            trip.respond(me,token,false);
            trip.respond(clerk,token,true);
            helper.assertFalse(trip.view(b).contains("guide"),"Revoked guide cannot be replayed");
            clock.setGameTime(initial+101);
            trip.locate(me,7);
            token=trip.view(b).getList("invites",10).getCompound(0).getString("token");
            clock.setGameTime(initial+701);
            trip.respond(clerk,token,true);
            trip.tick(level);
            helper.assertTrue(trip.view(a).getList("invites",10).isEmpty() && !trip.view(a).contains("guide"),
                    "Invitation expires exactly at 30 seconds");
            trip.locate(me,7);
            token=trip.view(b).getList("invites",10).getCompound(0).getString("token");
            trip.respond(clerk,token,true);
            clock.setGameTime(initial+1901);
            trip.tick(level);
            helper.assertFalse(trip.view(a).contains("guide"),"Sharing expires at 60 seconds");
            for (int id:cast.keySet()) helper.assertTrue(trip.act(cast.get(id),"B02_"+id+"a_1"),"Open case "+id);
            trip.meet(clerk,me,false);
            String witness=trip.view(a).getList("invites",10).getCompound(0).getString("token");
            trip.respond(me,witness,false);
            trip.respond(me,witness,true);
            helper.assertFalse(trip.view(a).getCompound("case").getString("meetings").contains("✓"),"Refused invitation stays refused");
            trip.meet(clerk,me,false);
            witness=trip.view(a).getList("invites",10).getCompound(0).getString("token");
            clerk.teleportTo(at.x+9,at.y,at.z);
            trip.respond(me,witness,true);
            helper.assertFalse(trip.view(a).getCompound("case").getString("meetings").contains("✓"),"No remote witness");
            clerk.teleportTo(at.x,at.y,at.z);
            trip.respond(me,witness,true);
            helper.assertTrue(trip.view(a).getCompound("case").getString("meetings").contains("✓ 码头代售员"),
                    "Nearby recipient can accept without aiming back");
            helper.assertTrue(trip.act(clerk,"B02_7b_1"),"Prepare ticket");
            String bill=wallet(trip,clerk).getString("bill");
            helper.assertTrue(trip.trade(clerk,bill,true) && wallet(trip,me).getBoolean("received")
                    && !wallet(trip,lawyer).contains("party"),"Private pending trade");
            trip.meet(clerk,smith,false);
            trip.locate(me,7);
            trip.respond(clerk,trip.view(b).getList("invites",10).getCompound(0).getString("token"),true);
            level.getServer().getPlayerList().remove(clerk);
            helper.assertTrue(!wallet(trip,me).contains("bill") && !trip.trade(me,bill,true)
                    && !trip.view(a).contains("guide") && trip.view(smith.getUUID()).getList("invites",10).isEmpty()
                    && wallet(trip,me).getInt("coins")==12,"Leave cancels all pending work");
            var again=connectTestClient(level,b,clerk.getGameProfile().getName(),at,GameType.ADVENTURE);
            clients.set(players.indexOf(clerk),again);
            helper.assertTrue(!trip.view(a).getCompound("case").contains("away") && !trip.trade(me,bill,true)
                    && again.player().getInventory().countItem(ModItems.STORY_PROP.get())==1,"Reconnect without item duplication or stale bill");
            helper.assertTrue(trip.pay(me,again.player(),3),"Preview before a peer disconnects");
            level.getServer().getPlayerList().remove(again.player());
            helper.assertFalse(wallet(trip,me).contains("bill"),"Cancel even an unsent private preview");
            witness(me,smith);
            witness(me,lawyer);
            witness(smith,lawyer);
            clock.setGameTime(initial+2500);
            trip.tick(level);
            helper.assertFalse(trip.act(smith,"B02_6b_seal"),"No early closure inside grace");
            clock.setGameTime(initial+2501);
            trip.tick(level);
            helper.assertTrue(trip.act(smith,"B02_6b_seal") && trip.act(lawyer,"B02_8b_seal")
                    && trip.act(me,"B02_5b_seal"),"Offline dependency propagates without forced consent");
            helper.assertTrue(wallet(trip,me).getInt("coins")==12 && wallet(trip,smith).getInt("coins")==12
                    && !trip.view(b).getBoolean("personal") && trip.view(a).getBoolean("personal")
                    && me.getInventory().countItem(ModItems.STORY_PROP.get())==1,"No deed, fee, or absent player's signature");
            var restored=trip.serializeNBT(level.registryAccess());
            trip.deserializeNBT(level.registryAccess(),restored);
            helper.assertTrue(trip.view(a).getBoolean("personal") && !trip.view(a).contains("guide"),
                    "Durable outcome, transient sharing");
            helper.succeed();
        } finally {
            clock.setGameTime(initial);
            disconnectTestClients(level,clients);
            resetWorldState(level);
            trip.setNext(next);
            trip.requestRehearsal(null);
        }
    }

    @GameTest(template = "empty", batch = "baiyu_absent_singer", timeoutTicks = 400)
    public static void missingSingerCannotAuthorizePrint(GameTestHelper helper) {
        var level=helper.getLevel();
        var clock=(net.minecraft.world.level.storage.ServerLevelData)level.getLevelData();
        long start=clock.getGameTime();
        var game=level.getData(ModAttachments.GAME_STATE);
        var trip=level.getData(ModAttachments.JOURNEY);
        var clients=new ArrayList<TestClient>();
        var at=Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        int next=trip.nextChapter();
        try {
            for (int i=0;i<4;i++) clients.add(connectTestClient(level,"Blind"+i,at,GameType.ADVENTURE));
            game.setGameMode(ModGameModes.JOURNEY);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            level.getData(ModAttachments.GAME_TIME).setTime(12000);
            trip.requestRehearsal(new StoryBook.Rehearsal(0,1));
            var players=clients.stream().map(TestClient::player).toList();
            ModGameModes.JOURNEY.initializeGame(level,game,players);
            var cast=new TreeMap<Integer,ServerPlayer>();
            players.forEach(p->{ cast.put(trip.card(p.getUUID()).id(),p); equip(helper,trip,p); });
            var watch=cast.get(1);
            var singer=cast.get(2);
            var leader=cast.get(3);
            var editor=cast.get(4);
            helper.assertTrue(trip.act(watch,"door") && trip.act(leader,"offer")
                    && trip.act(editor,"consult") && trip.act(singer,"brother"),"Initial permissions");
            level.getServer().getPlayerList().remove(singer);
            helper.assertFalse(trip.act(editor,"hold") || trip.act(watch,"archive"),"No early closure");
            clock.setGameTime(start+600);
            trip.tick(level);
            helper.assertFalse(trip.act(editor,"print"),"Absence is not consent to publish");
            helper.assertTrue(trip.act(editor,"hold") && trip.act(leader,"close") && trip.act(watch,"archive"),
                    "Survivors can independently protect privacy");
            helper.assertTrue(wallet(trip,editor).getInt("coins")==12 && !trip.view(singer.getUUID()).getBoolean("personal")
                    && !trip.act(editor,"print"),"No forged permission, publication, or advertising revenue");
            helper.succeed();
        } finally {
            clock.setGameTime(start);
            disconnectTestClients(level,clients);
            resetWorldState(level);
            trip.setNext(next);
            trip.requestRehearsal(null);
        }
    }

    @GameTest(template = "empty", batch = "baiyu_host", timeoutTicks = 400)
    public static void hostBookIsPrivateAndCannotActForPassengers(GameTestHelper helper) {
        var level=helper.getLevel();
        var game=level.getData(ModAttachments.GAME_STATE);
        var map=level.getData(ModAttachments.MAP_VARIABLES);
        var trip=level.getData(ModAttachments.JOURNEY);
        var clients=new ArrayList<TestClient>();
        var at=Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        int next=trip.nextChapter();
        var ready=map.getReadyArea();
        var offset=map.getPlayAreaOffset();
        var spec=map.getSpectatorSpawnPos();
        try {
            map.setReadyArea(new AABB(at.subtract(2,1,2),at.add(2,3,2)));
            map.setPlayAreaOffset(Vec3i.ZERO);
            map.setSpectatorSpawnPos(new MapVariablesState.PosWithOrientation(at,0,0));
            clients.add(connectTestClient(level,UUID.randomUUID(),"Manager",at.add(5,0,0),GameType.ADVENTURE,true));
            var host=clients.getFirst().player();
            helper.assertTrue(HostDesk.request(host,0,0,0).contains("denied"),"Even a host needs the book");
            host.getInventory().setItem(0,new ItemStack(ModItems.KEY.get()));
            helper.assertTrue(HostBookItem.equip(host)==1 && HostBookItem.equip(host)==1
                    && host.getInventory().countItem(ModItems.KEY.get())==1
                    && host.getInventory().countItem(ModItems.HOST_BOOK.get())==1,"Re-equip without overwriting or duplicating");
            long oldKey=HostDesk.request(host,0,0,0).getLong("revision");
            for (int i=0;i<4;i++) clients.add(connectTestClient(level,UUID.randomUUID(),"Guest"+i,at,GameType.ADVENTURE,i==0));
            var ordinary=clients.get(2).player();
            ordinary.getInventory().setItem(0,new ItemStack(ModItems.HOST_BOOK.get()));
            helper.assertTrue(HostDesk.request(ordinary,0,0,0).contains("denied"),"A book cannot grant permission");
            HostDesk.request(host,HostDesk.START,202,oldKey);
            helper.assertTrue(game.getGameStatus()==GameState.GameStatus.INACTIVE,"Stale cast cannot start");
            var lobby=HostDesk.request(host,0,0,0);
            helper.assertTrue(lobby.getInt("ready")==4 && !lobby.getBoolean("inside"),"Ready count excludes host");
            HostDesk.request(host,HostDesk.START,202,lobby.getLong("revision"));
            helper.assertTrue(game.getGameStatus()==GameState.GameStatus.STARTING,"Host starts B02");
            host.teleportTo(at.x,at.y,at.z);
            GameFunctions.initializeGame(level);
            helper.assertTrue(game.getGameStatus()==GameState.GameStatus.INACTIVE && host.getMainHandItem().is(ModItems.HOST_BOOK.get()),
                    "Moving into the cast during fade cancels launch before clearing inventories");
            host.teleportTo(at.x+5,at.y,at.z);
            HostDesk.request(host,HostDesk.START,202,lobby.getLong("revision"));
            GameFunctions.initializeGame(level);
            helper.assertTrue(host.isSpectator() && trip.size()==4 && trip.card(host.getUUID())==null,"Operator stays outside the cast");
            var cast=new TreeMap<Integer,ServerPlayer>();
            for (var c:clients.subList(1,5)) {
                var p=c.player();
                int id=trip.card(p.getUUID()).id();
                cast.put(id,p);
                equip(helper,trip,p);
                helper.assertTrue(trip.act(p,"B02_"+id+"a_1"),"First step");
            }
            var first=clients.get(1).player();
            var saved=first.getMainHandItem();
            first.getInventory().setItem(first.getInventory().selected,new ItemStack(ModItems.HOST_BOOK.get()));
            helper.assertTrue(HostDesk.request(first,0,0,0).contains("denied"),"Playing operators cannot inspect the case");
            first.getInventory().setItem(first.getInventory().selected,saved);
            var clerk=cast.get(7);
            var buyer=cast.get(5);
            trip.meet(buyer,clerk,false);
            trip.meet(clerk,buyer,false);
            helper.assertTrue(trip.act(clerk,"B02_7b_1"),"Preview");
            String token=wallet(trip,clerk).getString("bill");
            helper.assertTrue(trip.trade(clerk,token,true),"Send");
            trip.locate(cast.get(6),8);
            var panel=HostDesk.request(host,0,0,0);
            long key=panel.getLong("revision");
            var rows=panel.getList("rows",10);
            helper.assertTrue(rows.size()==4 && rows.getCompound(0).getString("bill").contains("待签")
                    && rows.getCompound(3).getString("invite").contains("待回应"),"Pending work and audience");
            helper.assertFalse(panel.toString().contains(token) || panel.toString().contains("coins")
                    || panel.toString().contains("token") || panel.toString().contains("history"),"No private data");
            HostDesk.request(host,HostDesk.REMIND,5,key+1);
            helper.assertFalse(trip.liveView(buyer).getString("notice").contains("主持人"),"Reject stale reminder");
            HostDesk.request(host,HostDesk.REMIND,5,key);
            helper.assertTrue(trip.liveView(buyer).getString("notice").contains("主持人")
                    && !trip.liveView(clerk).getString("notice").contains("主持人")
                    && HostDesk.request(host,HostDesk.REMIND,5,key).getString("feedback").contains("稍候")
                    && wallet(trip,buyer).getString("bill").equals(token),"One private reminder, no signature");
            level.getServer().getPlayerList().remove(clerk);
            var after=HostDesk.request(host,HostDesk.READ,0,0).getList("rows",10);
            helper.assertTrue(after.getCompound(2).getBoolean("offline") && after.getCompound(2).getInt("grace")==30
                    && !after.getCompound(0).contains("bill"),"Offline grace and trade cancellation");
            GameFunctions.finalizeGame(level);
            helper.assertTrue(host.getMainHandItem().is(ModItems.HOST_BOOK.get())
                    && !HostDesk.request(host,0,0,0).contains("rows"),"Handbook returns to a clean lobby");
            helper.succeed();
        } finally {
            map.setReadyArea(ready);
            map.setPlayAreaOffset(offset);
            map.setSpectatorSpawnPos(spec);
            disconnectTestClients(level,clients);
            resetWorldState(level);
            trip.setNext(next);
            trip.requestRehearsal(null);
        }
    }
}
