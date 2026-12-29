package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.entity.SeatEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.gamemode.SecretMurderGameMode;
import com.mike5321.appletrain.network.AnnounceEndingPayload;
import com.mike5321.appletrain.network.AnnounceWelcomePayload;
import com.mike5321.appletrain.network.GunDropPayload;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.network.ShootMuzzleS2CPayload;
import com.mike5321.appletrain.network.TaskCompletePayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.SyncPlayerSkinsPayload;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.RoundEndState;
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
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Phase 5 end-to-end multiplayer stability & edge-case GameTest suite:
 * - Mid-game disconnect/reconnect state sync & late-joiner sanitization
 * - Psycho mode Bat slot snapping, drop/offhand-swap protection, armour, & spectator non-collision
 * - Secret Murder fake cohort selection math & LOOSE_END win check
 * - Hot train reset automatic retry when chunks are unloaded
 * - Dynamic gameplay restriction toggling & 3 consecutive multi-mode rounds without entity/state leaks
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase5MultiplayerGameTests {
    private Phase5MultiplayerGameTests() {
    }

    public record TestClient(ServerPlayer player, EmbeddedChannel channel) {
        public List<CustomPacketPayload> drainPayloads() {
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

    public static TestClient connectTestClient(ServerLevel level, UUID uuid, String name, Vec3 pos, GameType mode) {
        TestClient client = reconnectTestClient(level, uuid, name);
        client.player().setGameMode(mode);
        client.player().teleportTo(pos.x, pos.y, pos.z);
        return client;
    }

    /** Keep the position, inventory and game mode restored by PlayerList and login events. */
    public static TestClient reconnectTestClient(ServerLevel level, UUID uuid, String name) {
        CommonListenerCookie cookie = new CommonListenerCookie(
                new GameProfile(uuid, name),
                0,
                ClientInformation.createDefault(),
                false,
                ConnectionType.NEOFORGE
        );
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
        ChannelAttributes.getOrCreateAdHocChannels(connection).addAll(Set.of(
                com.mike5321.appletrain.train.TrainNetwork.Update.TYPE.id(),
                com.mike5321.appletrain.train.TrainNetwork.Progress.TYPE.id(),
                SyncWorldStatePayload.TYPE.id(),
                SyncPlayerStatePayload.TYPE.id(),
                SyncPlayerSkinsPayload.TYPE.id(),
                SyncServerConfigPayload.TYPE.id(),
                ShootMuzzleS2CPayload.TYPE.id(),
                PoisonOverlayPayload.TYPE.id(),
                GunDropPayload.TYPE.id(),
                TaskCompletePayload.TYPE.id(),
                AnnounceWelcomePayload.TYPE.id(),
                AnnounceEndingPayload.TYPE.id()
        ));
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return new TestClient(player, channel);
    }

    private static TestClient connectTestClient(ServerLevel level, String name, Vec3 pos, GameType mode) {
        return connectTestClient(level, UUID.randomUUID(), name, pos, mode);
    }

    public static void disconnectTestClients(ServerLevel level, List<TestClient> clients) {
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
        game.setLooseEndWinner(null);
        game.setKillerDividend(ServerConfig.getDefaultKillerDividend());
        game.setVigilanteDividend(ServerConfig.getDefaultVigilanteDividend());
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

    private static GameState receiveGameState(ServerLevel level, TestClient client) {
        var packets = client.drainPayloads().stream()
                .filter(SyncWorldStatePayload.class::isInstance)
                .map(SyncWorldStatePayload.class::cast)
                .filter(packet -> packet.kind() == WorldStateKind.GAME)
                .toList();
        if (packets.size() != 1 || packets.getFirst().data().contains("CohortSeed")) {
            throw new AssertionError("Expected one viewer-specific GAME packet without the server seed");
        }
        GameState mirror = new GameState(level);
        mirror.deserializeNBT(level.registryAccess(), packets.getFirst().data());
        return mirror;
    }

    @GameTest(template = "empty", batch = "phase5_privacy")
    public static void rolePrivacyForBroadcastJoinAndSave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<TestClient> clients = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            for (int i = 0; i < 5; i++) {
                clients.add(connectTestClient(level, "Privacy" + i, base, GameType.ADVENTURE));
            }
            var roles = List.of(ModRoles.CIVILIAN, ModRoles.VIGILANTE, ModRoles.KILLER, ModRoles.KILLER);
            game.setGameMode(ModGameModes.MURDER);
            for (int i = 0; i < roles.size(); i++) {
                game.addRole(clients.get(i).player(), roles.get(i));
            }
            clients.get(4).player().setGameMode(GameType.SPECTATOR);
            clients.forEach(TestClient::clearOutbound);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < clients.size(); i++) {
                    TestClient client = clients.get(i);
                    if (pass == 1) {
                        StateSyncManager.syncAllWorldStatesToPlayer(client.player());
                    }
                    GameState mirror = receiveGameState(level, client);
                    if (i < 2) {
                        helper.assertTrue(mirror.getRoles().size() == 1 && mirror.isRole(client.player(), roles.get(i)),
                                "Passenger or vigilante must only receive their own identity");
                    } else if (i < 4) {
                        helper.assertTrue(mirror.getRoles().size() == 2
                                        && mirror.isRole(clients.get(2).player(), ModRoles.KILLER)
                                        && mirror.isRole(clients.get(3).player(), ModRoles.KILLER),
                                "Killers should only see their own team");
                    } else {
                        helper.assertTrue(mirror.getRoles().isEmpty(), "Spectators must not receive the roster");
                    }
                }
            }
            GameState restored = new GameState(level);
            restored.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(restored.getRoles().size() == 4 && restored.getRoles().equals(game.getRoles()),
                    "The complete role map must survive server persistence");
            restored.deserializeNBT(level.registryAccess(), StateSyncManager.serializeWorldStateForSync(level, WorldStateKind.GAME));
            helper.assertTrue(restored.getRoles().isEmpty(), "Public sync must clear stale roles");
            clients.get(2).player().setGameMode(GameType.SPECTATOR);
            game.sync();
            helper.assertTrue(receiveGameState(level, clients.get(2)).getRoles().isEmpty(),
                    "Eliminated players must no longer receive team details");
            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "referee_privacy")
    public static void refereeVisibilityAndAdventureRestrictions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        boolean original = ServerConfig.REFEREE_KILLER_NAMES.get();
        // Simulate operator permissions without writing to ops.json.
        class Viewer extends ServerPlayer {
            private boolean operator;
            private GameType mode;

            Viewer(ServerLevel world) {
                super(world.getServer(), world, new GameProfile(UUID.randomUUID(), "Referee"),
                        ClientInformation.createDefault());
            }

            @Override
            public boolean hasPermissions(int required) {
                return operator && required <= 2;
            }

            @Override
            public boolean isSpectator() {
                return mode == GameType.SPECTATOR;
            }

            @Override
            public boolean isCreative() {
                return mode == GameType.CREATIVE;
            }
        }
        try {
            Viewer viewer = new Viewer(level);
            GameState mirror = new GameState(level);
            UUID killer = UUID.randomUUID();
            game.setGameMode(ModGameModes.MURDER);
            game.addRole(killer, ModRoles.KILLER);
            game.addRole(UUID.randomUUID(), ModRoles.CIVILIAN);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            for (GameType mode : GameType.values()) {
                viewer.mode = mode;
                helper.assertTrue(GameFunctions.shouldRestrictGameplay(true, viewer, mode) == (mode == GameType.ADVENTURE)
                        && !GameFunctions.shouldRestrictGameplay(false, viewer, mode), "Restriction scope for " + mode);
                for (boolean enabled : List.of(false, true)) {
                    ServerConfig.REFEREE_KILLER_NAMES.set(enabled);
                    for (boolean operator : List.of(false, true)) {
                        viewer.operator = operator;
                        var tag = game.writeSyncTag(viewer);
                        mirror.deserializeNBT(level.registryAccess(), tag);
                        boolean allowed = enabled && operator && (viewer.isCreative() || viewer.isSpectator());
                        helper.assertTrue(allowed ? mirror.getRoles().size() == 1 && mirror.isRole(killer, ModRoles.KILLER)
                                : mirror.getRoles().isEmpty(), "Only opted-in non-playing referees may see killer markers");
                        helper.assertFalse(tag.contains("PoisonMarker"), "Referees cannot receive poison markers");
                    }
                }
            }
            viewer.mode = GameType.SPECTATOR;
            game.addRole(viewer, ModRoles.CIVILIAN);
            mirror.deserializeNBT(level.registryAccess(), game.writeSyncTag(viewer));
            helper.assertTrue(mirror.getRoles().isEmpty(), "Eliminated operators cannot use referee vision");
            helper.succeed();
        } finally {
            ServerConfig.REFEREE_KILLER_NAMES.set(original);
            resetWorldState(level);
        }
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
            game.addRole(killerClient.player(), ModRoles.KILLER);
            game.addRole(civClient.player(), ModRoles.CIVILIAN);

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
            game.addRole(psychoClient.player(), ModRoles.KILLER);
            game.addRole(killerClient.player(), ModRoles.VIGILANTE);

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

    @GameTest(template = "empty", batch = "phase5_secret_murder")
    public static void secretMurderFakeCohortsAndLooseEndWin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        try {
            // 1. Verify exact fake cohort math across player counts and dividends
            List<UUID> tenPlayers = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                tenPlayers.add(UUID.randomUUID());
            }
            UUID local = tenPlayers.getFirst();
            RandomSource rng = RandomSource.create(12345L);

            // 10 players / dividend 5 => 2 total killers => 1 fake teammate (previously buggy: returned 0!)
            helper.assertTrue(SecretMurderGameMode.getFakeKillerCount(10, 5) == 2, "10 players / div 5 => 2 fake killers");
            List<UUID> cohorts10 = SecretMurderGameMode.computeFakeCohorts(tenPlayers, local, 5, rng);
            helper.assertTrue(cohorts10.size() == 1, "10 players / div 5 must pick exactly 1 fake cohort (got " + cohorts10.size() + ")");
            helper.assertFalse(cohorts10.contains(local), "Fake cohorts must never contain local player");

            // 6 players / dividend 2 => 3 total killers => 2 distinct fake teammates
            List<UUID> sixPlayers = tenPlayers.subList(0, 6);
            List<UUID> cohorts6Div2 = SecretMurderGameMode.computeFakeCohorts(sixPlayers, local, 2, rng);
            helper.assertTrue(cohorts6Div2.size() == 2, "6 players / div 2 must pick 2 fake cohorts");
            helper.assertTrue(new HashSet<>(cohorts6Div2).size() == 2, "Fake cohorts must be distinct");
            helper.assertFalse(cohorts6Div2.contains(local), "Fake cohorts must never contain local player");

            // 3 players / dividend 5 => min 1 total killer => 0 fake teammates (never announces 0 killers)
            helper.assertTrue(SecretMurderGameMode.getFakeKillerCount(3, 5) == 1, "3 players / div 5 must clamp to 1 killer");
            List<UUID> cohorts3 = SecretMurderGameMode.computeFakeCohorts(tenPlayers.subList(0, 3), local, 5, rng);
            helper.assertTrue(cohorts3.isEmpty(), "Solo fake killer should have 0 fake cohorts");

            // 2. Live Secret Murder round & RoundEndState.didWin check for LOOSE_END
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            for (int i = 0; i < 6; i++) {
                clients.add(connectTestClient(level, "SM" + i, base.add(i * 0.5, 0, 0), GameType.ADVENTURE));
            }
            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setKillerDividend(3); // 6 / 3 = 2 killers announced => 1 fake cohort per player
            game.setGameMode(ModGameModes.SECRET_MURDER);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            level.getData(ModAttachments.GAME_TIME).setTime(GameConstants.getInTicks(5, 0));

            List<ServerPlayer> serverPlayers = clients.stream().map(TestClient::player).toList();
            clients.forEach(TestClient::clearOutbound);
            ModGameModes.SECRET_MURDER.initializeGame(level, game, serverPlayers);

            // Verify AnnounceWelcomePayload reports killers=2, targets=4
            List<CustomPacketPayload> welcomePayloads = clients.getFirst().drainPayloads();
            AnnounceWelcomePayload welcome = welcomePayloads.stream()
                    .filter(p -> p instanceof AnnounceWelcomePayload)
                    .map(p -> (AnnounceWelcomePayload) p)
                    .findFirst()
                    .orElse(null);
            helper.assertTrue(welcome != null && welcome.killers() == 2 && welcome.targets() == 4,
                    "Secret Murder with 6 players / div 3 should announce killers=2, targets=4");

            game.sync();
            GameState saved = new GameState(level);
            saved.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(saved.getAllWithRole(ModRoles.SECRET_KILLER).size() == 6,
                    "Only server persistence should contain the secret roster");
            for (TestClient client : clients) {
                GameState mirror = receiveGameState(level, client);
                helper.assertTrue(mirror.getGameMode() == ModGameModes.MURDER
                                && mirror.isRole(client.player(), ModRoles.KILLER)
                                && mirror.getRoles().size() == 2 && mirror.getAllWithRole(ModRoles.KILLER).size() == 2,
                        "Secret Murder should look like Murder with just one apparent ally");
                StateSyncManager.syncAllWorldStatesToPlayer(client.player());
                helper.assertTrue(receiveGameState(level, client).getRoles().equals(mirror.getRoles()),
                        "Full sync must not reroll the secret cohort");
                GameState reloadedView = new GameState(level);
                reloadedView.deserializeNBT(level.registryAccess(), saved.writeSyncTag(client.player()));
                helper.assertTrue(reloadedView.getRoles().equals(mirror.getRoles()),
                        "Reloading must not reroll the secret cohort");
                helper.assertTrue(mirror.matchesPoisonMarker(game.poisonMarkerFor(client.player().getStringUUID()))
                                && !mirror.matchesPoisonMarker(game.poisonMarkerFor(UUID.randomUUID().toString())),
                        "Only the player's own poison should be highlighted in Secret Murder");
            }

            // Eliminate 5 players so SM5 wins
            ServerPlayer winner = serverPlayers.get(5);
            for (int i = 0; i < 5; i++) {
                GameFunctions.killPlayer(serverPlayers.get(i), false, winner, GameConstants.DeathReasons.KNIFE);
            }
            ModGameModes.SECRET_MURDER.tickServerGameLoop(level, game);

            RoundEndState roundEnd = level.getData(ModAttachments.ROUND_END);
            helper.assertTrue(roundEnd.getWinStatus() == WinStatus.LOOSE_END, "Secret Murder winner should trigger LOOSE_END");
            helper.assertTrue(roundEnd.didWin(winner.getUUID()), "RoundEndState.didWin must return true for LOOSE_END winner");
            helper.assertFalse(roundEnd.didWin(serverPlayers.getFirst().getUUID()), "RoundEndState.didWin must return false for eliminated player");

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
        var snapshot = mapVars.serializeNBT(level.registryAccess());
        List<TestClient> clients = new ArrayList<>();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        try {
            BlockPos src = helper.absolutePos(new BlockPos(1, 2, 1));
            BlockPos dst = src.east(4);
            Vec3 lobby = src.south(3).getCenter();
            clients.add(connectTestClient(level, "Waiting", lobby, GameType.ADVENTURE));
            ServerPlayer waiting = clients.getFirst().player();
            waiting.getInventory().setItem(0, new ItemStack(net.minecraft.world.item.Items.DIAMOND));
            mapVars.setReadyArea(new AABB(lobby, lobby).inflate(1));
            mapVars.setPlayAreaOffset(new Vec3i(4, 0, 0));
            mapVars.setPlayArea(new AABB(dst).inflate(5));
            level.setBlock(src, Blocks.EMERALD_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(dst, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
            mapVars.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            mapVars.setResetPasteOffset(new Vec3i(4, 0, 0));
            game.queueMapReset();
            helper.assertFalse(game.isMapResetPending(), "Idle rounds cannot queue a reset");

            // Keep the destination local. The distant source chunk has not loaded in this tick.
            BlockPos far = src.offset(50000, 0, 50000);
            mapVars.setResetTemplateArea(new AABB(far.getCenter(), far.getCenter()));
            mapVars.setResetPasteOffset(dst.subtract(far));
            GameFunctions.startGame(level, ModGameModes.DISCOVERY, ModMapEffects.GENERIC, 1200);
            game.setFade(GameConstants.FADE_TIME + GameConstants.FADE_PAUSE - 1);
            game.serverTick();
            helper.assertTrue(game.isMapResetPending() && game.getConsecutiveResetRetries() == 1,
                    "Unloaded reset should retry before the round starts");
            for (int i = 0; i < 10; i++) game.serverTick();
            helper.assertTrue(game.getConsecutiveResetRetries() == 2 && game.getTicksUntilNextResetAttempt() == 10,
                    "An unloaded retry should wait ten ticks");
            helper.assertTrue(game.getRoles().isEmpty() && !game.isRunning(), "No gameplay before reset");

            GameFunctions.stopGame(level);
            mapVars.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            mapVars.setResetPasteOffset(new Vec3i(4, 0, 0));
            // Force the once-per-second lobby cleanup even when this test started mid-second.
            var data = (net.minecraft.world.level.storage.ServerLevelData) level.getLevelData();
            long now = data.getGameTime();
            try {
                data.setGameTime(now - now % 20);
                game.serverTick();
            } finally {
                data.setGameTime(now);
            }
            for (int i = 0; i < 10; i++) game.serverTick();
            helper.assertTrue(!game.isMapResetPending() && level.getBlockState(dst).is(Blocks.COBBLESTONE),
                    "Canceled starts must not modify the map later");
            helper.assertTrue(waiting.position().equals(lobby) && waiting.getInventory().getItem(0).is(net.minecraft.world.item.Items.DIAMOND),
                    "Cancelling a start must preserve waiting players and inventory");

            mapVars.setResetPasteOffset(Vec3i.ZERO);
            GameFunctions.startGame(level, ModGameModes.DISCOVERY, ModMapEffects.GENERIC, 1200);
            GameFunctions.initializeGame(level);
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && !game.isMapResetPending(),
                    "Overlapping paste must abort immediately");

            mapVars.setResetTemplateArea(new AABB(far.getCenter(), far.getCenter()));
            mapVars.setResetPasteOffset(dst.subtract(far));
            GameFunctions.startGame(level, ModGameModes.DISCOVERY, ModMapEffects.GENERIC, 1200);
            game.setFade(GameConstants.FADE_TIME + GameConstants.FADE_PAUSE - 1);
            for (int i = 0; i < 300; i++) game.serverTick();
            helper.assertTrue(game.isMapResetPending() && game.getConsecutiveResetRetries() == 30,
                    "Wait for all retries before aborting the start");
            game.serverTick();
            helper.assertTrue(waiting.position().equals(lobby) && waiting.getInventory().getItem(0).is(net.minecraft.world.item.Items.DIAMOND),
                    "Timeout must preserve waiting players and inventory");
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && !game.isMapResetPending()
                    && game.getRoles().isEmpty() && level.getBlockState(dst).is(Blocks.COBBLESTONE),
                    "A timed out start must return to the lobby without cloning or assigning roles");

            GameFunctions.startGame(level, ModGameModes.DISCOVERY, ModMapEffects.GENERIC, 1200);
            game.setFade(GameConstants.FADE_TIME + GameConstants.FADE_PAUSE - 1);
            game.serverTick();
            mapVars.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            mapVars.setResetPasteOffset(new Vec3i(4, 0, 0));
            for (int i = 0; i < 10; i++) game.serverTick();
            helper.assertTrue(game.isRunning() && !game.isMapResetPending() && game.getConsecutiveResetRetries() == 0,
                    "Loaded retry must start the round and clear the pending flag");
            helper.assertTrue(level.getBlockState(dst).is(Blocks.EMERALD_BLOCK), "Retry must clone the template");
            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
            game.setFade(0);
            mapVars.deserializeNBT(level.registryAccess(), snapshot);
        }
    }

    @GameTest(template = "empty", batch = "round_lifecycle")
    public static void autoStartRechecksRosterAndRestoresLobby(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<TestClient> clients = new ArrayList<>();
        var map = level.getData(ModAttachments.MAP_VARIABLES);
        var original = map.serializeNBT(level.registryAccess());
        var auto = level.getData(ModAttachments.AUTO_START);
        var result = level.getData(ModAttachments.ROUND_END);
        float origChance = game.getSecretMurderRoundChance();
        try {
            resetWorldState(level);
            BlockPos src = helper.absolutePos(new BlockPos(1, 1, 1));
            Vec3 base = src.south(3).above().getCenter();
            map.setReadyArea(new AABB(base, base).inflate(1));
            map.setSpawnPos(new MapVariablesState.PosWithOrientation(base, 0, 0));
            map.setSpectatorSpawnPos(new MapVariablesState.PosWithOrientation(base.add(4, 0, 0), 0, 0));
            map.setPlayAreaOffset(new Vec3i(4, 0, 0));
            map.setPlayArea(new AABB(src.east(4)).inflate(2, 4, 5));
            map.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            map.setResetPasteOffset(new Vec3i(4, 0, 0));
            for (int i = 0; i < 6; i++) {
                clients.add(connectTestClient(level, "Round" + i, base, GameType.ADVENTURE));
            }
            clients.add(connectTestClient(level, "Watching", base.add(8, 0, 0), GameType.ADVENTURE));
            game.setGameMode(ModGameModes.MURDER);
            game.setMapEffect(ModMapEffects.GENERIC);
            game.setSecretMurderRoundChance(1f);
            auto.setStartTime(2);
            auto.tick();
            helper.assertTrue(auto.getTime() == 1 && !game.isRunning(), "Full lobby countdown required");
            auto.tick();
            int fade = GameConstants.FADE_TIME + GameConstants.FADE_PAUSE;
            for (int i = 0; i < fade; i++) {
                game.serverTick();
                auto.tick();
            }
            helper.assertTrue(game.isRunning() && auto.getTime() == 0 && game.getGameMode() == ModGameModes.SECRET_MURDER,
                    "Countdown must stay at zero through secret round fade");
            GameState restored = new GameState(level);
            restored.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(restored.getGameMode() == ModGameModes.SECRET_MURDER, "Active mode saved");
            restored.setGameStatus(GameState.GameStatus.INACTIVE);
            helper.assertTrue(restored.getGameMode() == ModGameModes.MURDER, "Configured mode survives save");
            level.getData(ModAttachments.GAME_TIME).setTime(0);
            game.serverTick();
            helper.assertTrue(result.getWinStatus() == WinStatus.TIME && result.getPlayers().size() == 6
                    && !result.didWin(clients.getLast().player().getUUID()), "Exclude spectators from standings and wins");
            for (int i = 0; i < fade && game.isRunning(); i++) game.serverTick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && auto.getTime() == 2
                    && game.getGameMode() == ModGameModes.MURDER, "Restore the lobby mode and countdown");

            game.setSecretMurderRoundChance(0f);
            auto.tick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE, "No instant restart");
            auto.tick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STARTING
                    && game.getGameMode() == ModGameModes.MURDER && result.getPlayers().isEmpty(),
                    "New normal round must not inherit the secret mode or last scoreboard");
            for (int i = 5; i < 7; i++) clients.get(i).player().teleportTo(base.x + 8, base.y, base.z);
            for (int i = 0; i < fade; i++) game.serverTick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && game.getRoles().isEmpty()
                    && auto.getTime() == 2 && !game.isMapResetPending(), "Five players cannot start Murder");

            clients.get(5).player().teleportTo(base.x, base.y, base.z);
            GameFunctions.startGame(level, ModGameModes.SECRET_MURDER, ModMapEffects.GENERIC, 1200);
            GameFunctions.initializeGame(level);
            helper.assertTrue(game.getAllWithRole(ModRoles.SECRET_KILLER).size() == 6, "Explicit secret mode still works");
            GameFunctions.stopGame(level);
            GameFunctions.finalizeGame(level);
            helper.assertTrue(result.getWinStatus() == WinStatus.NONE && result.getPlayers().isEmpty(),
                    "Manual stop cannot replay an old result");
            helper.succeed();
        } finally {
            auto.setStartTime(0);
            game.setFade(0);
            game.setSecretMurderRoundChance(origChance);
            map.deserializeNBT(level.registryAccess(), original);
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "round_cleanup")
    public static void cleanupStaysInsideTrainAndEndsWithRound(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        var map = level.getData(ModAttachments.MAP_VARIABLES);
        var original = map.serializeNBT(level.registryAccess());
        try {
            BlockPos src = helper.absolutePos(new BlockPos(1, 2, 1));
            var dst = src.east(2);
            map.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            map.setResetPasteOffset(new Vec3i(2, 0, 0));
            map.setPlayArea(new AABB(dst).inflate(1));
            level.setBlock(src, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(dst, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            ItemEntity existing = dropDiamond(level, dst.above());
            NoteEntity existingNote = ModEntities.NOTE.get().create(level);
            helper.assertTrue(existingNote != null, "Test note must exist");
            existingNote.setPos(dst.above().getCenter());
            level.addFreshEntity(existingNote);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            ItemEntity inside = dropDiamond(level, dst.above());
            ItemEntity outside = dropDiamond(level, dst.east(3));
            ItemEntity movedOutside = dropDiamond(level, dst.above());
            movedOutside.setPos(map.getPlayArea().maxX + 0.01, dst.getY() + 1, dst.getZ() + 0.5);
            game.queueMapReset();
            GameFunctions.finalizeGame(level);
            for (int i = 0; i < 12; i++) game.serverTick();
            helper.assertTrue(!game.isMapResetPending() && level.getBlockState(dst).is(Blocks.STONE),
                    "Inactive rounds must never run delayed clones");
            helper.assertTrue(inside.isRemoved() && !outside.isRemoved() && !existing.isRemoved()
                    && !existingNote.isRemoved() && !movedOutside.isRemoved(),
                    "Only in-area entities created during play may be discarded");
            helper.assertFalse(GameFunctions.tryResetTrain(level), "Valid reset");
            helper.assertTrue(level.getBlockState(dst).is(Blocks.GOLD_BLOCK)
                    && !outside.isRemoved() && !existing.isRemoved(), "Cloning must preserve unrelated items");
            map.setResetPasteOffset(new Vec3i(5, 0, 0));
            helper.assertTrue(GameFunctions.tryResetTrain(level) && !level.getBlockState(dst.east(3)).is(Blocks.GOLD_BLOCK),
                    "An out-of-bounds paste must leave the world unchanged");
            helper.succeed();
        } finally {
            map.deserializeNBT(level.registryAccess(), original);
            resetWorldState(level);
        }
    }

    private static ItemEntity dropDiamond(ServerLevel level, BlockPos pos) {
        Vec3 p = pos.getCenter();
        ItemEntity item = new ItemEntity(level, p.x, p.y, p.z, new ItemStack(net.minecraft.world.item.Items.DIAMOND));
        if (!level.addFreshEntity(item)) throw new AssertionError("Could not spawn test item");
        return item;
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

            // 2. Run 3 consecutive full rounds (MURDER -> SECRET_MURDER -> LOOSE_ENDS) with entities/blackout/psycho
            GameState game = level.getData(ModAttachments.GAME_STATE);
            TrainState train = level.getData(ModAttachments.TRAIN_STATE);
            BlackoutState blackout = level.getData(ModAttachments.BLACKOUT_STATE);
            game.setSecretMurderRoundChance(0f);

            var modes = List.of(ModGameModes.MURDER, ModGameModes.SECRET_MURDER, ModGameModes.LOOSE_ENDS);
            var effects = List.of(ModMapEffects.HARPY_EXPRESS_NIGHT, ModMapEffects.HARPY_EXPRESS_DAY, ModMapEffects.HARPY_EXPRESS_SUNDOWN);

            for (int round = 0; round < 3; round++) {
                for (TestClient client : clients) {
                    client.player().teleportTo(readyCenter.x, readyCenter.y, readyCenter.z);
                    client.player().setGameMode(GameType.ADVENTURE);
                }
                GameFunctions.startGame(level, modes.get(round), effects.get(round), GameConstants.getInTicks(5, 0));
                GameFunctions.initializeGame(level);
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE, "Round " + (round + 1) + " should be ACTIVE");
                helper.assertTrue(game.getLooseEndWinner() == null, "New round must clear previous looseEndWinner");

                // No delayed reset should survive the transition into active play.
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
}
