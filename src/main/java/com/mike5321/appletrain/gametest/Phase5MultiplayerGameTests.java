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
import com.mike5321.appletrain.game.Boarding;
import com.mike5321.appletrain.game.Luggage;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.game.ColdSystem;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.HeatField;
import com.mike5321.appletrain.network.AnnounceEndingPayload;
import com.mike5321.appletrain.network.LuggagePayload;
import com.mike5321.appletrain.network.AnnounceWelcomePayload;
import com.mike5321.appletrain.network.GunDropPayload;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.network.ShootMuzzleS2CPayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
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
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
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
import java.util.UUID;

/**
 * Phase 5 end-to-end multiplayer stability & edge-case GameTest suite:
 * - Role privacy, referee visibility, and adventure restrictions
 * - Mid-game disconnect/reconnect state sync & late-joiner sanitization
 * - Hot train reset automatic retry when chunks are unloaded
 * - Auto-start roster recheck and lobby restoration
 * - Dynamic gameplay restriction toggling & 3 consecutive Murder rounds without entity/state leaks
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
        return connect(level, uuid, name, false);
    }

    /** Operator fixture for controller tests. Never edit the server's operator list. */
    public static TestClient connectDirector(ServerLevel level) {
        return connect(level, UUID.randomUUID(), "Director", true);
    }

    static TestClient connect(ServerLevel level, UUID uuid, String name, boolean director) {
        CommonListenerCookie cookie = new CommonListenerCookie(
                new GameProfile(uuid, name),
                0,
                ClientInformation.createDefault(),
                false,
                ConnectionType.NEOFORGE
        );
        ServerPlayer player = director ? new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation()) {
            @Override public boolean hasPermissions(int required) { return required <= 2; }
            @Override public int getPermissionLevel() { return 2; }
        } : new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
        ChannelAttributes.getOrCreateAdHocChannels(connection).addAll(Set.of(
                com.mike5321.appletrain.train.TrainNetwork.Update.TYPE.id(),
                com.mike5321.appletrain.train.TrainNetwork.Progress.TYPE.id(),
                SyncWorldStatePayload.TYPE.id(),
                SyncPlayerStatePayload.TYPE.id(),
                SyncServerConfigPayload.TYPE.id(),
                ShootMuzzleS2CPayload.TYPE.id(),
                PoisonOverlayPayload.TYPE.id(),
                GunDropPayload.TYPE.id(),
                AnnounceWelcomePayload.TYPE.id(),
                LuggagePayload.TYPE.id(),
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

    @GameTest(template = "empty", batch = "passenger_bag")
    public static void passengerBagCapacityAndPrivacy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<TestClient> clients = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            for (int i = 0; i < 2; i++) clients.add(connectTestClient(level, "Bag" + i, base, GameType.ADVENTURE));
            var players = clients.stream().map(TestClient::player).toList();
            var p = players.getFirst();
            var inv = p.getInventory();
            game.setGameMode(ModGameModes.JOURNEY);
            game.boarding().begin(players);
            game.boarding().open(p);
            var prompt = clients.getFirst().drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                    .map(LuggagePayload.class::cast).findFirst().orElseThrow();
            for (int i = 0; i < Boarding.INTRO; i++) game.boarding().tick();
            int mask = Luggage.NOTE.bit() | Luggage.MOJITO.bit() | Luggage.CHAMPAGNE.bit();
            helper.assertTrue(game.boarding().choose(p.getUUID(), prompt.session(), mask), "packing rejected");
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            ModGameModes.JOURNEY.initializeGame(level, game, players);
            inv.clearContent();
            p.addItem(ModItems.KEY.toStack());
            p.addItem(ModItems.LETTER.toStack());
            game.boarding().deliver(players);
            helper.assertTrue(inv.getFreeSlot() == -1 && inv.getItem(4).is(ModItems.CHAMPAGNE.get()), "five places");
            var extra = ModItems.MEDKIT.toStack();
            helper.assertTrue(!inv.add(extra) && !extra.isEmpty() && inv.getItem(5).isEmpty(), "lost sixth item");
            inv.selected = PassengerInventory.EMPTY_HAND;
            PassengerInventory.reconcile(p);
            helper.assertTrue(p.getMainHandItem().isEmpty() && !inv.add(extra), "full bag must allow empty hand only");
            inv.swapPaint(-1);
            helper.assertTrue(inv.selected == 0, "wheel from empty hand");
            inv.swapPaint(1);
            helper.assertTrue(inv.selected == 4, "wheel wrap");
            var menu = p.inventoryMenu;
            menu.clicked(36, 5, ClickType.SWAP, p);
            menu.clicked(36, 40, ClickType.SWAP, p);
            helper.assertTrue(inv.getItem(0).is(ModItems.KEY.get()), "hidden swap");
            menu.clicked(36, 2, ClickType.SWAP, p);
            helper.assertTrue(inv.getItem(0).is(ModItems.NOTE.get()), "valid swap");
            inv.removeItem(0, 1);
            ItemStack notes = new ItemStack(ModItems.NOTE.get(), 2);
            helper.assertTrue(inv.add(notes) && notes.getCount() == 1 && inv.getItem(0).getCount() == 1,
                    "stacked pickup must leave remainder");
            var local = new Boarding();
            local.readPrivate(game.writeSyncTag(p));
            helper.assertTrue(local.localPacked() == mask && !local.localOrigin(inv.getItem(0))
                    && local.localOrigin(inv.getItem(2)), "wrong origin");
            local.readPrivate(game.writeSyncTag(null));
            helper.assertTrue(local.localPacked() == 0 && !local.localOrigin(inv.getItem(2)), "stale receipt");
            var other = players.getLast();
            var old = other.getInventory();
            old.clearContent();
            old.setItem(7, new ItemStack(ModItems.NOTE.get(), 4));
            old.setItem(8, ModItems.KEY.toStack());
            old.setItem(40, ModItems.MEDKIT.toStack());
            PassengerInventory.reconcile(other);
            helper.assertTrue(old.getFreeSlot() == -1 && old.getItem(0).getCount() == 1
                    && old.getItem(4).is(ModItems.KEY.get()) && old.getItem(7).isEmpty()
                    && old.getItem(8).isEmpty() && old.getItem(40).isEmpty(), "migrate old inventory");
            var overflow = level.getEntitiesOfClass(ItemEntity.class, other.getBoundingBox().inflate(2),
                    item -> item.getItem().is(ModItems.MEDKIT.get()));
            helper.assertTrue(overflow.size() == 1, "preserve overflow without duplication");
            overflow.getFirst().discard();
            var owner = game.writeSyncTag(p);
            helper.assertTrue(owner.getInt("Packed") == mask && owner.contains("PersonalCard")
                    && game.writeSyncTag(players.getLast()).getInt("Packed") == 0
                    && !game.writeSyncTag(null).contains("BagReceipt") && !owner.contains("Deliveries"), "private data");
            GameState restored = new GameState(level);
            restored.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(restored.boarding().packed(p.getUUID()) == mask, "delivery missing after save");
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            helper.assertTrue(inv.add(extra) && inv.getItem(5).is(ModItems.MEDKIT.get()), "lobby inventory restricted");
            helper.succeed();
        } finally {
            game.boarding().clear();
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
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

            // Populate killer's persisted note, poison, and vars state
            killerClient.player().getData(ModAttachments.PLAYER_NOTE).setNote("Clue A", "Clue B", "", "");
            killerClient.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(400, civClient.player().getUUID());
            killerClient.player().getData(ModAttachments.PLAYER_VARS).setInnocentKills(1);

            // Disconnect killer mid-round (persists player NBT & triggers PlayerLoggedOutEvent)
            level.getServer().getPlayerList().remove(killerClient.player());
            clients.remove(killerClient);

            // Clear civilian's outbound packets before killer reconnects
            civClient.clearOutbound();

            // Reconnect killer with same UUID during the same active round
            TestClient reconnectedKiller = connectTestClient(level, killerUuid, "ReconKiller", base, GameType.ADVENTURE);
            clients.add(reconnectedKiller);

            // Verify persisted attachments restored
            helper.assertTrue("Clue A".equals(reconnectedKiller.player().getData(ModAttachments.PLAYER_NOTE).text[0]),
                    "Reconnecting killer should retain note lines");
            helper.assertTrue(reconnectedKiller.player().getData(ModAttachments.PLAYER_POISON).poisonTicks == 400,
                    "Reconnecting killer should retain remaining poisonTicks");
            helper.assertTrue(reconnectedKiller.player().getData(ModAttachments.PLAYER_VARS).getInnocentKills() == 1,
                    "Reconnecting killer should retain player vars");

            // Verify full S2C sync packets arrived on the reconnecting client's channel
            List<CustomPacketPayload> rejoinPayloads = reconnectedKiller.drainPayloads();
            boolean gotConfig = false;
            Set<WorldStateKind> worldKinds = EnumSet.noneOf(WorldStateKind.class);
            Set<PlayerStateKind> selfKinds = EnumSet.noneOf(PlayerStateKind.class);
            for (CustomPacketPayload payload : rejoinPayloads) {
                if (payload instanceof SyncServerConfigPayload) {
                    gotConfig = true;
                } else if (payload instanceof SyncWorldStatePayload worldPayload) {
                    worldKinds.add(worldPayload.kind());
                } else if (payload instanceof SyncPlayerStatePayload playerPayload
                        && playerPayload.entityId() == reconnectedKiller.player().getId()) {
                    selfKinds.add(playerPayload.kind());
                }
            }
            helper.assertTrue(gotConfig, "Reconnect must sync SyncServerConfigPayload");
            helper.assertTrue(worldKinds.size() == WorldStateKind.values().length,
                    "Reconnect must sync all world state attachments (got " + worldKinds.size() + ")");
            helper.assertTrue(selfKinds.size() == PlayerStateKind.values().length,
                    "Reconnect must sync all self player state attachments (got " + selfKinds.size() + ")");

            // Verify late joiner with NO role (carrying stale poison NBT & weapon) is cleanly sanitized to SPECTATOR
            UUID lateUuid = UUID.randomUUID();
            TestClient stalePrep = connectTestClient(level, lateUuid, "LateJoiner", base.add(2, 0, 0), GameType.ADVENTURE);
            stalePrep.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(500, killerUuid);
            stalePrep.player().getInventory().setItem(0, new ItemStack(ModItems.KNIFE.get()));
            level.getServer().getPlayerList().remove(stalePrep.player());

            TestClient lateJoiner = connectTestClient(level, lateUuid, "LateJoiner", base.add(2, 0, 0), GameType.ADVENTURE);
            clients.add(lateJoiner);
            // Re-trigger serverTick roleless guard with ADVENTURE mode to verify serverTick sanitization too
            lateJoiner.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(500, killerUuid);
            lateJoiner.player().getInventory().setItem(0, new ItemStack(ModItems.KNIFE.get()));
            game.serverTick();
            helper.assertTrue(lateJoiner.player().isSpectator(), "Roleless player in active round must be moved to SPECTATOR");
            helper.assertTrue(lateJoiner.player().getInventory().isEmpty(), "Roleless late joiner inventory must be cleared");
            helper.assertTrue(lateJoiner.player().getData(ModAttachments.PLAYER_POISON).poisonTicks == -1,
                    "Stale poisonTicks must be cleared for roleless player");

            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "cold_rescue")
    public static void sustainedColdRescueAndTimeout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        var game = level.getData(ModAttachments.GAME_STATE);
        var map = level.getData(ModAttachments.MAP_VARIABLES);
        AABB original = map.getPlayArea();
        BlockPos heater = helper.absolutePos(new BlockPos(2, 1, 2));
        Vec3 corridor = heater.offset(6, 0, 6).getCenter();
        int samples = ColdExposure.DAMAGE_INTERVAL_TICKS / ColdExposure.SAMPLE_TICKS;
        try {
            resetWorldState(level);
            map.setPlayArea(new AABB(heater).inflate(8));
            level.setBlock(heater, ModBlocks.HEAT_SOURCE.get().defaultBlockState(), Block.UPDATE_ALL);
            clients.add(connectTestClient(level, "ColdVictim", corridor, GameType.ADVENTURE));
            clients.add(connectTestClient(level, "ColdRescuer", corridor.add(1, 0, 0), GameType.ADVENTURE));
            var victim = clients.getFirst().player();
            var rescuer = clients.getLast().player();
            var state = victim.getData(ModAttachments.PLAYER_DOWNED);
            var helperState = rescuer.getData(ModAttachments.PLAYER_DOWNED);
            var vars = victim.getData(ModAttachments.PLAYER_VARS);
            game.addRole(victim, ModRoles.CIVILIAN);
            game.addRole(rescuer, ModRoles.CIVILIAN);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            for (int i = 0; i < 65; i++) victim.tick(); // Expire vanilla spawn protection.
            victim.setHealth(4);
            vars.setCold(99.9f, false);
            for (int i = 0; i < samples; i++) ColdSystem.sample(level);
            victim.heal(1);
            helper.assertTrue(victim.getHealth() == 4, "Full cold must give warning and prevent regeneration");
            victim.teleportTo(heater.getX() + 1.5, heater.getY() + 0.5, heater.getZ() + 0.5);
            ColdSystem.sample(level);
            helper.assertTrue(vars.isWarming(), "Heater should interrupt freezing");
            victim.teleportTo(corridor.x, corridor.y, corridor.z);
            vars.setCold(100, false);
            for (int i = 1; i < samples; i++) ColdSystem.sample(level);
            helper.assertTrue(victim.getHealth() == 4, "Re-entering the cold reused old exposure");
            ColdSystem.sample(level);
            helper.assertTrue(victim.getHealth() == 2, "First full exposure must cost one heart");
            victim.invulnerableTime = 0; // Manual sampling skips the intervening vanilla player ticks.
            victim.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(2);
            victim.setAbsorptionAmount(2);
            for (int i = 0; i < samples; i++) ColdSystem.sample(level);
            helper.assertTrue(!state.isDowned() && victim.getAbsorptionAmount() == 0 && victim.getHealth() == 2,
                    "Absorption must be used before lethal cold triggers a fall");
            victim.invulnerableTime = 0;
            for (int i = 0; i < samples * 3; i++) ColdSystem.sample(level);
            helper.assertTrue(state.isDowned() && state.isHypothermia() && !victim.isSpectator()
                    && state.getLastAttacker() == null, "Cold must down once and never execute a victim");
            helper.assertTrue(PlayerDownedState.startDrag(rescuer, victim), "Hypothermia must permit dragging");
            PlayerDownedState.stopDrag(rescuer);
            helper.assertTrue(PlayerDownedState.startRescue(rescuer, victim), "Hypothermia must permit rescue");
            for (int i = 0; i < GameConstants.RESCUE_NORMAL_TICKS; i++) {
                state.serverTick();
                helperState.serverTick();
                if (i % ColdExposure.SAMPLE_TICKS == 0) ColdSystem.sample(level);
            }
            helper.assertTrue(state.isRising() && victim.getHealth() == ColdExposure.RESCUE_HEALTH,
                    "Rescue did not restore the victim");
            for (int i = 0; i < GameConstants.RESCUE_RISE_TICKS + GameConstants.RESCUE_WEAKNESS_TICKS; i++) {
                if (i % ColdExposure.SAMPLE_TICKS == 0) ColdSystem.sample(level);
                state.serverTick();
            }
            helper.assertTrue(victim.getHealth() == ColdExposure.RESCUE_HEALTH && vars.getCold() == 100,
                    "Rescue must protect the recovery animation without warming a cold room");
            victim.setHealth(2);
            victim.invulnerableTime = 0;
            for (int i = 0; i < samples; i++) ColdSystem.sample(level);
            helper.assertTrue(state.isDowned(), "Continued exposure should become dangerous again");
            for (int i = 0; i < GameConstants.DOWNED_BLEEDOUT_TICKS; i++) state.serverTick();
            helper.assertTrue(victim.isSpectator() && !state.isDowned(), "No rescue must lead to final elimination");
            helper.succeed();
        } finally {
            level.removeBlock(heater, false);
            disconnectTestClients(level, clients);
            resetWorldState(level);
            map.setPlayArea(original);
        }
    }

    @GameTest(template = "empty", batch = "cold_round")
    public static void sharedCabinColdAndRecovery(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        var game = level.getData(ModAttachments.GAME_STATE);
        var map = level.getData(ModAttachments.MAP_VARIABLES);
        AABB original = map.getPlayArea();
        BlockPos heater = helper.absolutePos(new BlockPos(3, 1, 4));
        try {
            resetWorldState(level);
            map.setPlayArea(new AABB(heater).inflate(5));
            clients.add(connectTestClient(level, "CabinA", heater.east().getCenter(), GameType.ADVENTURE));
            clients.add(connectTestClient(level, "CabinB", heater.west().getCenter(), GameType.ADVENTURE));
            var first = clients.getFirst().player();
            var second = clients.getLast().player();
            game.addRole(first, ModRoles.CIVILIAN);
            game.addRole(second, ModRoles.KILLER);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            var a = first.getData(ModAttachments.PLAYER_VARS);
            var b = second.getData(ModAttachments.PLAYER_VARS);
            ColdSystem.sample(level);
            helper.assertTrue(a.getCold() == 0 && b.getCold() == 0, "Unmarked maps should stay compatible");

            level.setBlock(heater, ModBlocks.HEAT_SOURCE.get().defaultBlockState(), Block.UPDATE_ALL);
            double baseSpeed = first.getAttributeValue(Attributes.MOVEMENT_SPEED);
            a.setCold(81, false);
            b.setCold(50, false);
            helper.assertTrue(first.getAttributeValue(Attributes.MOVEMENT_SPEED) < baseSpeed * 0.75, "No severe slowdown");
            clients.forEach(TestClient::clearOutbound);
            ColdSystem.sample(level);
            helper.assertTrue(a.getCold() < 80 && b.getCold() < 50 && a.isWarming() && b.isWarming(),
                    "Both players should recover regardless of role or keys");
            helper.assertTrue(first.getAttributeValue(Attributes.MOVEMENT_SPEED) > baseSpeed * 0.85,
                    "Recovery should reduce the penalty");
            for (TestClient client : clients) {
                var updates = client.drainPayloads().stream().filter(p -> p instanceof SyncPlayerStatePayload state
                        && state.kind() == PlayerStateKind.PLAYER_VARS).toList();
                helper.assertTrue(updates.size() == 1 && ((SyncPlayerStatePayload) updates.getFirst()).entityId() == client.player().getId(),
                        "Cold should only sync to the player it belongs to");
            }
            first.teleportTo(heater.getX() + 5.5, heater.getY() + 0.5, heater.getZ() + 5.5);
            second.setGameMode(GameType.SPECTATOR);
            float before = a.getCold();
            ColdSystem.sample(level);
            helper.assertTrue(a.getCold() > before && !a.isWarming(), "Leaving the warm area must increase cold");
            helper.assertTrue(b.getCold() == 0 && !b.isWarming(), "Spectators should be exempt");
            game.setGameStatus(GameState.GameStatus.STOPPING);
            ColdSystem.sample(level);
            helper.assertTrue(a.getCold() == 0 && first.getAttributeValue(Attributes.MOVEMENT_SPEED) == baseSpeed,
                    "Round end must clear cold and restore speed");
            helper.succeed();
        } finally {
            level.removeBlock(heater, false);
            disconnectTestClients(level, clients);
            resetWorldState(level);
            map.setPlayArea(original);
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
            for (int i = 0; i < 6; i++) {
                clients.add(connectTestClient(level, "Waiting" + i, lobby, GameType.ADVENTURE));
            }
            ServerPlayer waiting = clients.getFirst().player();
            waiting.getInventory().setItem(0, new ItemStack(net.minecraft.world.item.Items.DIAMOND));
            mapVars.setReadyArea(new AABB(lobby, lobby).inflate(1));
            mapVars.setPlayAreaOffset(new Vec3i(4, 0, 0));
            mapVars.setPlayArea(new AABB(dst).inflate(5));
            level.setBlock(src, Blocks.EMERALD_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(dst, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
            var heaters = level.getData(ModAttachments.HEAT_SOURCES);
            heaters.toggleEmbedded(src, level.getBlockState(src), Direction.UP);
            heaters.toggleEmbedded(dst, level.getBlockState(dst), Direction.EAST);
            mapVars.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            mapVars.setResetPasteOffset(new Vec3i(4, 0, 0));
            game.queueMapReset();
            helper.assertFalse(game.isMapResetPending(), "Idle rounds cannot queue a reset");

            // Keep the destination local. The distant source chunk has not loaded in this tick.
            BlockPos far = src.offset(50000, 0, 50000);
            mapVars.setResetTemplateArea(new AABB(far.getCenter(), far.getCenter()));
            mapVars.setResetPasteOffset(dst.subtract(far));
            GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.GENERIC, 1200);
            while (game.boarding().ticks() > 0) game.boarding().tick();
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
            GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.GENERIC, 1200);
            GameFunctions.initializeGame(level);
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && !game.isMapResetPending(),
                    "Overlapping paste must abort immediately");

            mapVars.setResetTemplateArea(new AABB(far.getCenter(), far.getCenter()));
            mapVars.setResetPasteOffset(dst.subtract(far));
            GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.GENERIC, 1200);
            while (game.boarding().ticks() > 0) game.boarding().tick();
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

            GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.GENERIC, 1200);
            while (game.boarding().ticks() > 0) game.boarding().tick();
            game.setFade(GameConstants.FADE_TIME + GameConstants.FADE_PAUSE - 1);
            game.serverTick();
            mapVars.setResetTemplateArea(new AABB(src.getCenter(), src.getCenter()));
            mapVars.setResetPasteOffset(new Vec3i(4, 0, 0));
            for (int i = 0; i < 10; i++) game.serverTick();
            helper.assertTrue(game.isRunning() && !game.isMapResetPending() && game.getConsecutiveResetRetries() == 0,
                    "Loaded retry must start the round and clear the pending flag");
            helper.assertTrue(level.getBlockState(dst).is(Blocks.EMERALD_BLOCK), "Retry must clone the template");
            helper.assertTrue(HeatField.sample(level, new AABB(dst)).at(dst.above()) == HeatField.SOURCE_HEAT,
                    "Heater should follow the template with the correct facing");
            heaters.toggleEmbedded(src, level.getBlockState(src), Direction.UP);
            helper.assertFalse(GameFunctions.tryResetTrain(level), "Second reset should succeed");
            helper.assertFalse(HeatField.sample(level, new AABB(dst)).enabled(),
                    "Removing a template heater should remove the previous round's heater");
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
            auto.setStartTime(2);
            auto.tick();
            helper.assertTrue(auto.getTime() == 1 && !game.isRunning(), "Full lobby countdown required");
            auto.tick();
            int fade = GameConstants.FADE_TIME + GameConstants.FADE_PAUSE;
            for (int i = 0; i < Boarding.DURATION + fade; i++) {
                game.serverTick();
                auto.tick();
            }
            helper.assertTrue(game.isRunning() && auto.getTime() == 0 && game.getGameMode() == ModGameModes.MURDER,
                    "Countdown must stay at zero through round fade");
            GameState restored = new GameState(level);
            restored.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(restored.getGameMode() == ModGameModes.MURDER, "Active mode saved");
            level.getData(ModAttachments.GAME_TIME).setTime(0);
            game.serverTick();
            helper.assertTrue(result.getWinStatus() == WinStatus.TIME && result.getPlayers().size() == 6
                    && !result.didWin(clients.getLast().player().getUUID()), "Exclude spectators from standings and wins");
            for (int i = 0; i < fade && game.isRunning(); i++) game.serverTick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && auto.getTime() == 2
                    && game.getGameMode() == ModGameModes.MURDER, "Restore the lobby mode and countdown");

            auto.tick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE, "No instant restart");
            auto.tick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STARTING
                    && game.getGameMode() == ModGameModes.MURDER && result.getPlayers().isEmpty(),
                    "New normal round must clear last scoreboard");
            for (int i = 5; i < 7; i++) clients.get(i).player().teleportTo(base.x + 8, base.y, base.z);
            for (int i = 0; i < Boarding.DURATION + fade; i++) game.serverTick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && game.getRoles().isEmpty()
                    && auto.getTime() == 2 && !game.isMapResetPending(), "Five players cannot start Murder");

            clients.get(5).player().teleportTo(base.x, base.y, base.z);
            GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.GENERIC, 1200);
            GameFunctions.initializeGame(level);
            helper.assertTrue(game.getRoles().size() == 6, "Murder round should assign 6 roles");
            GameFunctions.stopGame(level);
            GameFunctions.finalizeGame(level);
            helper.assertTrue(result.getWinStatus() == WinStatus.NONE && result.getPlayers().isEmpty(),
                    "Manual stop cannot replay an old result");
            helper.succeed();
        } finally {
            auto.setStartTime(0);
            game.setFade(0);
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

    @GameTest(template = "empty", batch = "phase5_boarding")
    public static void fortyPrivateBagsAndRoundResults(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var clients = new ArrayList<TestClient>();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        var areas = level.getData(ModAttachments.MAP_VARIABLES);
        var original = areas.serializeNBT(level.registryAccess());
        try {
            Vec3 point = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            areas.setReadyArea(new AABB(point, point).inflate(1));
            areas.setResetTemplateArea(new AABB(point, point));
            areas.setResetPasteOffset(new Vec3i(4, 0, 0));
            areas.setPlayAreaOffset(new Vec3i(4, 0, 0));
            areas.setPlayArea(new AABB(point, point).move(4, 1, 0).inflate(2));
            for (int i = 0; i < 40; i++) {
                clients.add(connectTestClient(level, "Bag" + i, point, GameType.ADVENTURE));
            }
            var observer = connectTestClient(level, "Observer", point.add(4, 0, 0), GameType.ADVENTURE);
            clients.add(observer);
            for (var client : clients) {
                helper.assertTrue(client.drainPayloads().stream().noneMatch(LuggagePayload.class::isInstance),
                        "Connecting to the lobby must not open the packing screen");
            }
            GameFunctions.startGame(level, ModGameModes.MURDER, ModMapEffects.GENERIC, GameConstants.getInTicks(5, 0));
            var boarding = game.boarding();
            game.serverTick();
            helper.assertTrue(game.getFade() == 0 && boarding.ticks() == Boarding.DURATION - 1,
                    "The normal start fade must wait for packing");
            for (int t = 1; t < Boarding.INTRO; t++) boarding.tick();
            for (int i = 0; i < 40; i++) {
                var client = clients.get(i);
                var opening = client.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                        .map(LuggagePayload.class::cast).findFirst().orElseThrow();
                int mask = i % 2 == 0 ? Luggage.NOTE.bit() : Luggage.FIRECRACKER.bit();
                helper.assertTrue(boarding.choose(client.player().getUUID(), opening.session(), mask), "Private choice " + i);
            }
            while (game.boarding().ticks() > 0) game.boarding().tick();
            game.setFade(GameConstants.FADE_TIME + GameConstants.FADE_PAUSE - 1);
            game.serverTick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE, "Packing timeout must start game");
            for (int i = 0; i < 40; i++) {
                var player = clients.get(i).player();
                helper.assertTrue(player.getInventory().contains(s -> s.is(ModItems.NOTE.get())) == (i % 2 == 0)
                        && player.getInventory().contains(s -> s.is(ModItems.FIRECRACKER.get())) == (i % 2 != 0),
                        "Unexpected bag for passenger " + i);
                if (i % 3 == 0) player.setGameMode(GameType.SPECTATOR);
            }
            var round = level.getData(ModAttachments.ROUND_END);
            round.setRoundEndData(WinStatus.PASSENGERS);
            helper.assertTrue(round.getPlayers().size() == 40, "The register must exclude lobby observers");
            GameFunctions.stopGame(level);
            GameFunctions.finalizeGame(level);
            for (int i = 0; i < 40; i++) {
                var client = clients.get(i);
                var result = client.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                        .map(LuggagePayload.class::cast).findFirst().orElseThrow();
                helper.assertTrue(result.ending() && result.alive() == (i % 3 != 0)
                                && result.won() == round.didWin(client.player().getUUID())
                                && result.mask() == (i % 2 == 0 ? Luggage.NOTE.bit() : Luggage.FIRECRACKER.bit()),
                        "Personal result must survive the lobby reset for passenger " + i);
            }
            helper.assertTrue(observer.drainPayloads().stream().noneMatch(LuggagePayload.class::isInstance),
                    "Observers must receive neither luggage nor a personal ending");
            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            game.boarding().clear();
            resetWorldState(level);
            areas.deserializeNBT(level.registryAccess(), original);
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

            // 2. Run 3 consecutive full Murder rounds across all Harpy Express map effects with entities/blackout
            GameState game = level.getData(ModAttachments.GAME_STATE);
            TrainState train = level.getData(ModAttachments.TRAIN_STATE);
            BlackoutState blackout = level.getData(ModAttachments.BLACKOUT_STATE);

            var effects = List.of(ModMapEffects.HARPY_EXPRESS_NIGHT, ModMapEffects.HARPY_EXPRESS_DAY, ModMapEffects.HARPY_EXPRESS_SUNDOWN);

            UUID previousSession = UUID.randomUUID();
            for (int round = 0; round < 3; round++) {
                for (TestClient client : clients) {
                    client.player().teleportTo(readyCenter.x, readyCenter.y, readyCenter.z);
                    client.player().setGameMode(GameType.ADVENTURE);
                }
                GameFunctions.startGame(level, ModGameModes.MURDER, effects.get(round), GameConstants.getInTicks(5, 0));
                TestClient first = clients.getFirst();
                var prompt = first.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                        .map(LuggagePayload.class::cast).filter(p -> !p.ending()).findFirst().orElseThrow();
                UUID id = first.player().getUUID();
                Boarding boarding = game.boarding();
                int selected = Luggage.NOTE.bit() | Luggage.FIRECRACKER.bit();
                helper.assertTrue(prompt.mask() == 0 && boarding.ticks() == Boarding.DURATION, "New session starts empty");
                helper.assertFalse(boarding.choose(id, prompt.session(), selected), "Cannot pack during introduction");
                for (int tick = 0; tick < Boarding.INTRO; tick++) boarding.tick();
                helper.assertFalse(boarding.choose(id, previousSession, selected), "No replay from prior round");
                helper.assertFalse(boarding.choose(UUID.randomUUID(), prompt.session(), selected), "Only ready players can pack");
                helper.assertTrue(boarding.choose(id, prompt.session(), selected), "Three points should fit");
                helper.assertFalse(boarding.choose(id, prompt.session(), selected | Luggage.MOJITO.bit()), "Reject excess energy");
                helper.assertFalse(boarding.choose(id, prompt.session(), 1 << 20), "Reject unknown item IDs");
                for (int tick = 0; tick < Boarding.SELECTION; tick++) boarding.tick();
                helper.assertFalse(boarding.choose(id, prompt.session(), 0), "Timeout locks the last valid bag");
                previousSession = prompt.session();
                GameFunctions.initializeGame(level);
                helper.assertTrue(first.player().getInventory().contains(s -> s.is(ModItems.NOTE.get()))
                        && first.player().getInventory().contains(s -> s.is(ModItems.FIRECRACKER.get())),
                        "Map and role initialization must preserve the selected bag");
                helper.assertFalse(clients.getLast().player().getInventory().contains(s -> s.is(ModItems.FIRECRACKER.get())),
                        "Luggage must be private");
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE, "Round " + (round + 1) + " should be ACTIVE");

                // No delayed reset should survive the transition into active play.
                for (int t = 0; t < 10; t++) {
                    game.serverTick();
                }
                helper.assertFalse(game.isMapResetPending(), "Hot train reset should finish within 10 ticks");

                // Spawn round entities (body, firecracker, note, seat) + blackout to stress cleanup
                ServerPlayer p0 = clients.get(0).player();
                ServerPlayer p1 = clients.get(1).player();
                level.setBlock(lampPos, ModBlocks.WALL_LAMP.get().defaultBlockState()
                        .setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
                blackout.triggerBlackout();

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
                GameFunctions.killPlayer(p1, true, p0, GameConstants.DeathReasons.BAT);

                // Finalize round and verify zero entity/state leaks
                GameFunctions.stopGame(level);
                GameFunctions.finalizeGame(level);

                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE,
                        "Round " + (round + 1) + " should end INACTIVE");
                helper.assertTrue(game.getRoles().isEmpty(), "Role map must be empty after finalize");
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
                    helper.assertTrue(sp.getData(ModAttachments.PLAYER_POISON).poisonTicks == -1,
                            "All poison states must be reset after finalize");
                    helper.assertFalse(GameFunctions.isPlayerDowned(sp),
                            "All downed states must be reset after finalize");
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
