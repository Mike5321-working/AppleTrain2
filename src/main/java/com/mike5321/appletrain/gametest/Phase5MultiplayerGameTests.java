package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.ModRoles;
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
import com.mike5321.appletrain.network.LuggagePayload;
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
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.train.ModularTestFixture;
import com.mike5321.appletrain.train.TrainService;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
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
 * - Role privacy, spectator visibility, and adventure restrictions
 * - Mid-game disconnect/reconnect state sync & late-joiner sanitization
 * - Cabin heating & hypothermia rescue loop
 * - Auto-start roster recheck and lobby restoration on modular trains
 * - Dynamic gameplay restriction toggling & 3 consecutive modular Baiyu rounds without entity/state leaks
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
                LuggagePayload.TYPE.id()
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
        level.getData(ModAttachments.BLACKOUT_STATE).reset();
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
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
            GameMode bagMode = new GameMode(AppleTrainMod.id("test_bag"), 10, 2) {
                @Override
                public void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> ready) {
                    for (ServerPlayer player : ready) gameState.addRole(player, ModRoles.TRAVELER);
                }

                @Override
                public void tickServerGameLoop(ServerLevel serverLevel, GameState gameState) {
                }
            };
            game.setGameMode(bagMode);
            game.boarding().begin(players);
            game.boarding().open(p);
            var prompt = clients.getFirst().drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                    .map(LuggagePayload.class::cast).findFirst().orElseThrow();
            for (int i = 0; i < Boarding.INTRO; i++) game.boarding().tick();
            int mask = Luggage.NOTE.bit() | Luggage.MOJITO.bit() | Luggage.CHAMPAGNE.bit();
            helper.assertTrue(game.boarding().choose(p.getUUID(), prompt.session(), mask), "packing rejected");
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            bagMode.initializeGame(level, game, players);
            inv.clearContent();
            p.addItem(ModItems.KEY.toStack());
            p.addItem(ModItems.LETTER.toStack());
            game.boarding().deliver(players);
            p.addItem(ModItems.FIRECRACKER.toStack());
            p.addItem(ModItems.LOCKPICK.toStack());
            p.addItem(ModItems.CROWBAR.toStack());
            helper.assertTrue(inv.getFreeSlot() == -1 && inv.getItem(4).is(ModItems.CHAMPAGNE.get())
                    && inv.getItem(7).is(ModItems.CROWBAR.get()), "eight places");
            var extra = ModItems.MEDKIT.toStack();
            helper.assertTrue(!inv.add(extra) && !extra.isEmpty() && inv.getItem(PassengerInventory.EMPTY_HAND).isEmpty(),
                    "lost ninth item");
            inv.selected = PassengerInventory.EMPTY_HAND;
            PassengerInventory.reconcile(p);
            helper.assertTrue(p.getMainHandItem().isEmpty() && !inv.add(extra), "full bag must allow empty hand only");
            inv.swapPaint(-1);
            helper.assertTrue(inv.selected == 0, "wheel from empty hand");
            inv.swapPaint(1);
            helper.assertTrue(inv.selected == PassengerInventory.SIZE - 1, "wheel wrap");
            var menu = p.inventoryMenu;
            menu.clicked(36, PassengerInventory.EMPTY_HAND, ClickType.SWAP, p);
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
            old.setItem(8, new ItemStack(ModItems.NOTE.get(), 7));
            old.setItem(9, ModItems.KEY.toStack());
            old.setItem(40, ModItems.MEDKIT.toStack());
            PassengerInventory.reconcile(other);
            helper.assertTrue(old.getFreeSlot() == -1 && old.getItem(0).getCount() == 1
                    && old.getItem(7).is(ModItems.KEY.get()) && old.getItem(8).isEmpty()
                    && old.getItem(9).isEmpty() && old.getItem(40).isEmpty(), "migrate old inventory");
            var overflow = level.getEntitiesOfClass(ItemEntity.class, other.getBoundingBox().inflate(2),
                    item -> item.getItem().is(ModItems.MEDKIT.get()));
            helper.assertTrue(overflow.size() == 1, "preserve overflow without duplication");
            overflow.getFirst().discard();
            var owner = game.writeSyncTag(p);
            helper.assertTrue(owner.getInt("Packed") == mask
                    && game.writeSyncTag(players.getLast()).getInt("Packed") == 0
                    && !game.writeSyncTag(null).contains("BagReceipt") && !owner.contains("Deliveries"), "private data");
            GameState restored = new GameState(level);
            restored.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(restored.boarding().packed(p.getUUID()) == mask, "delivery missing after save");
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            helper.assertTrue(inv.add(extra) && inv.getItem(8).is(ModItems.MEDKIT.get()), "lobby inventory restricted");
            helper.succeed();
        } finally {
            game.boarding().clear();
            game.setGameMode(ModGameModes.BAIYU);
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
            game.setGameMode(ModGameModes.BAIYU);
            for (int i = 0; i < 4; i++) {
                game.addRole(clients.get(i).player(), ModRoles.TRAVELER);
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
                    if (i < 4) {
                        helper.assertTrue(mirror.getRoles().size() == 1 && mirror.isRole(client.player(), ModRoles.TRAVELER),
                                "Active traveler must only receive their own identity");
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
                    "Eliminated players must no longer receive private role details");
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
            game.setGameMode(ModGameModes.BAIYU);
            game.addRole(UUID.randomUUID(), ModRoles.TRAVELER);
            game.addRole(UUID.randomUUID(), ModRoles.TRAVELER);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            for (GameType mode : GameType.values()) {
                viewer.mode = mode;
                helper.assertTrue(GameFunctions.shouldRestrictGameplay(true, viewer, mode) == (mode == GameType.ADVENTURE)
                        && !GameFunctions.shouldRestrictGameplay(false, viewer, mode), "Restriction scope for " + mode);
                for (boolean operator : List.of(false, true)) {
                    viewer.operator = operator;
                    var tag = game.writeSyncTag(viewer);
                    mirror.deserializeNBT(level.registryAccess(), tag);
                    helper.assertTrue(mirror.getRoles().isEmpty(), "Non-playing viewers must not receive other players' roles");
                    helper.assertFalse(tag.contains("PoisonMarker"), "Viewers cannot receive poison markers");
                }
            }
            viewer.mode = GameType.SPECTATOR;
            game.addRole(viewer, ModRoles.TRAVELER);
            mirror.deserializeNBT(level.registryAccess(), game.writeSyncTag(viewer));
            helper.assertTrue(mirror.getRoles().isEmpty(), "Eliminated players receive no active roles");
            helper.succeed();
        } finally {
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase5_reconnect")
    public static void midGameDisconnectReconnectSync(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            UUID travelerUuid = UUID.randomUUID();
            TestClient travelerClient = connectTestClient(level, travelerUuid, "ReconA", base, GameType.ADVENTURE);
            TestClient peerClient = connectTestClient(level, "ReconB", base.add(1.5, 0, 0), GameType.ADVENTURE);
            clients.add(travelerClient);
            clients.add(peerClient);

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(travelerClient.player(), ModRoles.TRAVELER);
            game.addRole(peerClient.player(), ModRoles.TRAVELER);

            // Populate persisted note, poison, and vars state
            travelerClient.player().getData(ModAttachments.PLAYER_NOTE).setNote("Clue A", "Clue B", "", "");
            travelerClient.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(400, peerClient.player().getUUID());
            travelerClient.player().getData(ModAttachments.PLAYER_VARS).setCold(45f, false);

            // Disconnect mid-round (persists player NBT & triggers PlayerLoggedOutEvent)
            level.getServer().getPlayerList().remove(travelerClient.player());
            clients.remove(travelerClient);

            // Clear peer's outbound packets before reconnect
            peerClient.clearOutbound();

            // Reconnect with same UUID during the same active round
            TestClient reconnected = connectTestClient(level, travelerUuid, "ReconA", base, GameType.ADVENTURE);
            clients.add(reconnected);

            // Verify persisted attachments restored
            helper.assertTrue("Clue A".equals(reconnected.player().getData(ModAttachments.PLAYER_NOTE).text[0]),
                    "Reconnecting traveler should retain note lines");
            helper.assertTrue(reconnected.player().getData(ModAttachments.PLAYER_POISON).poisonTicks == 400,
                    "Reconnecting traveler should retain remaining poisonTicks");
            helper.assertTrue(Math.abs(reconnected.player().getData(ModAttachments.PLAYER_VARS).getCold() - 45f) < 0.01f,
                    "Reconnecting traveler should retain player vars cold");

            // Verify full S2C sync packets arrived on the reconnecting client's channel
            List<CustomPacketPayload> rejoinPayloads = reconnected.drainPayloads();
            boolean gotConfig = false;
            Set<WorldStateKind> worldKinds = EnumSet.noneOf(WorldStateKind.class);
            Set<PlayerStateKind> selfKinds = EnumSet.noneOf(PlayerStateKind.class);
            for (CustomPacketPayload payload : rejoinPayloads) {
                if (payload instanceof SyncServerConfigPayload) {
                    gotConfig = true;
                } else if (payload instanceof SyncWorldStatePayload worldPayload) {
                    worldKinds.add(worldPayload.kind());
                } else if (payload instanceof SyncPlayerStatePayload playerPayload
                        && playerPayload.entityId() == reconnected.player().getId()) {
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
            stalePrep.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(500, travelerUuid);
            stalePrep.player().getInventory().setItem(0, new ItemStack(ModItems.KNIFE.get()));
            level.getServer().getPlayerList().remove(stalePrep.player());

            TestClient lateJoiner = connectTestClient(level, lateUuid, "LateJoiner", base.add(2, 0, 0), GameType.ADVENTURE);
            clients.add(lateJoiner);
            // Re-trigger serverTick roleless guard with ADVENTURE mode to verify serverTick sanitization too
            lateJoiner.player().getData(ModAttachments.PLAYER_POISON).setPoisonTicks(500, travelerUuid);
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
            game.addRole(victim, ModRoles.TRAVELER);
            game.addRole(rescuer, ModRoles.TRAVELER);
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
            level.getChunkSource().move(first);
            level.getChunkSource().move(second);
            game.addRole(first, ModRoles.TRAVELER);
            game.addRole(second, ModRoles.TRAVELER);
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
            ((com.mike5321.appletrain.game.PlayerStaminaAccess) first).appletrain$setStaminaTicks(30.0f);
            clients.forEach(TestClient::clearOutbound);
            ColdSystem.sample(level);
            helper.assertTrue(a.getCold() < 80 && b.getCold() < 50 && a.isWarming() && b.isWarming(),
                    "Both players should recover regardless of role or keys");
            helper.assertTrue(first.getAttributeValue(Attributes.MOVEMENT_SPEED) > baseSpeed * 0.85,
                    "Recovery should reduce the penalty");
            for (TestClient client : clients) {
                var updates = client.drainPayloads().stream()
                        .filter(p -> p instanceof SyncPlayerStatePayload state && state.kind() == PlayerStateKind.PLAYER_VARS)
                        .map(SyncPlayerStatePayload.class::cast)
                        .toList();
                boolean gotFirst = updates.stream().anyMatch(u -> u.entityId() == first.getId()
                        && Math.abs(u.data().getFloat("Cold") - a.getCold()) < 0.01f
                        && Math.abs(u.data().getFloat("StaminaTicks") - 30.0f) < 0.01f
                        && !u.data().contains("FreezingTicks"));
                boolean gotSecond = updates.stream().anyMatch(u -> u.entityId() == second.getId()
                        && Math.abs(u.data().getFloat("Cold") - b.getCold()) < 0.01f
                        && !u.data().contains("FreezingTicks"));
                helper.assertTrue(gotFirst && gotSecond,
                        "Cold and stamina checkpoints must sync publicly to self and nearby tracking viewers without leaking server-only FreezingTicks");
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

    @GameTest(template = "empty", batch = "round_lifecycle")
    public static void autoStartRechecksRosterAndRestoresLobby(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<TestClient> clients = new ArrayList<>();
        var auto = level.getData(ModAttachments.AUTO_START);
        try (ModularTestFixture fixture = new ModularTestFixture(level, helper.absolutePos(new BlockPos(1, 1, 1)))) {
            resetWorldState(level);
            Vec3 ready = fixture.readyPos();
            Vec3 outside = fixture.outsideReadyPos();
            for (int i = 0; i < 6; i++) {
                clients.add(connectTestClient(level, "Round" + i, ready, GameType.ADVENTURE));
            }
            clients.add(connectTestClient(level, "Watching", outside, GameType.ADVENTURE));
            game.setGameMode(ModGameModes.BAIYU);
            game.setMapEffect(ModMapEffects.HARPY_EXPRESS_DAY);
            auto.setStartTime(2);
            auto.tick();
            helper.assertTrue(auto.getTime() == 1 && !game.isRunning() && !TrainService.occupied(level),
                    "Full lobby countdown required");
            auto.tick();
            helper.assertTrue(TrainService.occupied(level) && auto.getTime() == 0,
                    "Auto-start must dispatch modular train preparation");
            fixture.waitStarting();
            helper.assertTrue(game.boarding().ticks() > 0, "Auto-start must open luggage boarding");
            while (game.boarding().ticks() > 0) game.boarding().tick();
            int fade = GameConstants.FADE_TIME + GameConstants.FADE_PAUSE;
            for (int i = 0; i < fade; i++) {
                game.serverTick();
                auto.tick();
            }
            helper.assertTrue(game.isRunning() && auto.getTime() == 0 && game.getGameMode() == ModGameModes.BAIYU,
                    "Countdown must stay at zero through round fade");
            GameState restored = new GameState(level);
            restored.deserializeNBT(level.registryAccess(), game.serializeNBT(level.registryAccess()));
            helper.assertTrue(restored.getGameMode() == ModGameModes.BAIYU, "Active mode saved");
            level.getData(ModAttachments.GAME_TIME).setTime(0);
            game.serverTick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STOPPING,
                    "Zero game time must transition Baiyu into STOPPING");
            for (int i = 0; i < fade && game.isRunning(); i++) game.serverTick();
            fixture.waitIdle();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && auto.getTime() == 2
                    && game.getGameMode() == ModGameModes.BAIYU, "Restore the lobby mode and countdown");

            // Return 6 players to ready area for next auto-start
            for (int i = 0; i < 6; i++) clients.get(i).player().teleportTo(ready.x, ready.y, ready.z);
            auto.tick();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && !TrainService.occupied(level),
                    "No instant restart");
            auto.tick();
            fixture.waitStarting();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STARTING
                    && game.getGameMode() == ModGameModes.BAIYU
                    && game.boarding().ticks() > 0, "Second round should enter STARTING with boarding");
            // Drop below 6 players before fade completes -> launch aborts cleanly
            clients.get(5).player().teleportTo(outside.x, outside.y, outside.z);
            while (game.boarding().ticks() > 0) game.boarding().tick();
            for (int i = 0; i < fade; i++) game.serverTick();
            fixture.waitIdle();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && game.getRoles().isEmpty()
                    && auto.getTime() == 2, "Five players cannot start Baiyu");

            clients.get(5).player().teleportTo(ready.x, ready.y, ready.z);
            helper.assertTrue(GameFunctions.startGame(level, ModGameModes.BAIYU, ModMapEffects.HARPY_EXPRESS_DAY, 1200),
                    "Six players should start Baiyu");
            fixture.waitStarting();
            GameFunctions.initializeGame(level);
            helper.assertTrue(game.getRoles().size() == 6, "Baiyu round should assign 6 roles");
            GameFunctions.stopGame(level);
            GameFunctions.finalizeGame(level);
            fixture.waitIdle();
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && game.getRoles().isEmpty(),
                    "Manual stop must return cleanly to lobby");
            helper.succeed();
        } finally {
            auto.setStartTime(0);
            game.setFade(0);
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "boarding_overlap")
    public static void luggageWaitsForTrainAndCancelsWithoutInventoryLoss(GameTestHelper helper) {
        var level = helper.getLevel();
        var clients = new ArrayList<TestClient>();
        var game = level.getData(ModAttachments.GAME_STATE);
        try (var fixture = new ModularTestFixture(level, helper.absolutePos(new BlockPos(1, 1, 1)))) {
            var client = connectTestClient(level, "Packing", fixture.readyPos(), GameType.ADVENTURE);
            clients.add(client);
            var observer = connectTestClient(level, "Watching", fixture.readyPos(), GameType.SPECTATOR);
            clients.add(observer);
            observer.clearOutbound();
            var player = client.player();
            player.getInventory().setItem(0, new ItemStack(ModItems.KEY.get()));
            helper.assertTrue(GameFunctions.startPractice(level, ModMapEffects.HARPY_EXPRESS_DAY, 1200, 0),
                    "Practice did not start");
            var initialPackets = client.drainPayloads();
            helper.assertTrue(observer.drainPayloads().stream().noneMatch(packet -> packet instanceof LuggagePayload
                            || packet instanceof SyncWorldStatePayload state && state.kind() == WorldStateKind.GAME
                            && state.data().getString("GameStatus").equals(GameState.GameStatus.STARTING.name())),
                    "An observer must not enter the opening sequence");
            helper.assertTrue(initialPackets.stream().anyMatch(packet -> packet instanceof SyncWorldStatePayload state
                            && state.kind() == WorldStateKind.GAME
                            && state.data().getString("GameStatus").equals(GameState.GameStatus.STARTING.name())
                            && state.data().getInt("BoardingTicks") == Boarding.DURATION),
                    "The client needs the opening clock before assembly");
            var opening = initialPackets.stream().filter(LuggagePayload.class::isInstance)
                    .map(LuggagePayload.class::cast).findFirst().orElseThrow();
            for (int i = 0; i < Boarding.INTRO; i++) game.boarding().tick();
            helper.assertTrue(game.boarding().choose(player.getUUID(), opening.session(), Luggage.NOTE.bit()),
                    "Luggage must be editable while the train is pending");
            while (game.boarding().ticks() > 1) game.boarding().tick();
            // Advance the game clock without running assembly, emulating slow generation.
            for (int i = 0; i < 80; i++) game.serverTick();
            helper.assertTrue(game.boarding().ticks() == 1 && game.getFade() == 0 && !game.isRunning()
                            && !game.boarding().selecting(), "Hold the closed suitcase before the fade");
            var passengerId = player.getUUID();
            level.getServer().getPlayerList().remove(player);
            client = reconnectTestClient(level, passengerId, "Packing");
            clients.set(0, client);
            player = client.player();
            var restored = client.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                    .map(LuggagePayload.class::cast).findFirst().orElseThrow();
            helper.assertTrue(restored.session().equals(opening.session()) && restored.mask() == Luggage.NOTE.bit(),
                    "Reopening a pending suitcase lost the bag");
            GameFunctions.stopGame(level);
            helper.assertTrue(!TrainService.occupied(level) && game.getGameStatus() == GameState.GameStatus.INACTIVE
                            && game.boarding().ticks() == 0 && player.getInventory().countItem(ModItems.KEY.get()) == 1
                            && player.getInventory().countItem(ModItems.NOTE.get()) == 0,
                    "Cancelling pending generation must leave the inventory intact");
            helper.assertTrue(GameFunctions.startPractice(level, ModMapEffects.HARPY_EXPRESS_DAY, 1200, 0),
                    "Cannot start again after cancelling a pending train");
            game.boarding().syncClock(1);
            for (int i = 0; i < 60 * 20; i++) game.serverTick();
            helper.assertTrue(!TrainService.occupied(level) && game.getGameStatus() == GameState.GameStatus.INACTIVE
                            && game.boarding().ticks() == 0 && player.getInventory().countItem(ModItems.KEY.get()) == 1,
                    "Stalled scenery must release the lobby and preserve items");
            helper.assertTrue(GameFunctions.startPractice(level, ModMapEffects.HARPY_EXPRESS_DAY, 1200, 0),
                    "Cannot start again after a timeout");
            while (game.boarding().ticks() > 1) game.boarding().tick();
            game.serverTick();
            fixture.waitStarting();
            game.serverTick();
            game.serverTick();
            helper.assertTrue(game.boarding().ticks() == 0 && game.getFade() == 1,
                    "Ready train did not release the held suitcase into the departure fade");
            GameFunctions.stopGame(level);
            fixture.waitIdle();
            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase5_boarding")
    public static void fortyPrivateBagsAndRoundResults(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var clients = new ArrayList<TestClient>();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        try {
            Vec3 point = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            for (int i = 0; i < 40; i++) {
                clients.add(connectTestClient(level, "Bag" + i, point, GameType.ADVENTURE));
            }
            var observer = connectTestClient(level, "Observer", point.add(4, 0, 0), GameType.ADVENTURE);
            clients.add(observer);
            for (var client : clients) {
                helper.assertTrue(client.drainPayloads().stream().noneMatch(LuggagePayload.class::isInstance),
                        "Connecting to the lobby must not open the packing screen");
            }
            List<ServerPlayer> readyPlayers = clients.subList(0, 40).stream().map(TestClient::player).toList();
            Boarding boarding = game.boarding();
            boarding.begin(readyPlayers);
            readyPlayers.forEach(boarding::open);
            helper.assertTrue(boarding.ticks() == Boarding.DURATION, "New session starts with full duration");

            // Validate session/phase/budget guards on first passenger
            TestClient first = clients.getFirst();
            UUID firstId = first.player().getUUID();
            var firstOpening = first.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                    .map(LuggagePayload.class::cast).filter(p -> !p.ending()).findFirst().orElseThrow();
            int combo = Luggage.NOTE.bit() | Luggage.FIRECRACKER.bit();
            helper.assertTrue(firstOpening.mask() == 0, "Initial mask must be empty");
            helper.assertFalse(boarding.choose(firstId, firstOpening.session(), combo), "Cannot pack during introduction");
            for (int t = 0; t < Boarding.INTRO; t++) boarding.tick();
            helper.assertFalse(boarding.choose(firstId, UUID.randomUUID(), combo), "No replay with stale session");
            helper.assertFalse(boarding.choose(observer.player().getUUID(), firstOpening.session(), combo), "Only enrolled players can pack");
            helper.assertFalse(boarding.choose(firstId, firstOpening.session(), combo | Luggage.MOJITO.bit()), "Reject excess energy");
            helper.assertFalse(boarding.choose(firstId, firstOpening.session(), 1 << 20), "Reject unknown item IDs");
            helper.assertTrue(boarding.choose(firstId, firstOpening.session(), Luggage.NOTE.bit()), "Valid choice accepted");

            for (int i = 1; i < 40; i++) {
                var client = clients.get(i);
                var opening = client.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                        .map(LuggagePayload.class::cast).findFirst().orElseThrow();
                int mask = i % 2 == 0 ? Luggage.NOTE.bit() : Luggage.FIRECRACKER.bit();
                helper.assertTrue(boarding.choose(client.player().getUUID(), opening.session(), mask), "Private choice " + i);
            }
            for (int t = 0; t < Boarding.SELECTION; t++) boarding.tick();
            helper.assertFalse(boarding.choose(firstId, firstOpening.session(), 0), "Timeout locks the last valid bag");

            boarding.deliver(readyPlayers);
            for (int i = 0; i < 40; i++) {
                var player = clients.get(i).player();
                helper.assertTrue(player.getInventory().contains(s -> s.is(ModItems.NOTE.get())) == (i % 2 == 0)
                        && player.getInventory().contains(s -> s.is(ModItems.FIRECRACKER.get())) == (i % 2 != 0),
                        "Unexpected bag for passenger " + i);
                boolean alive = i % 3 != 0;
                boolean won = i % 2 == 0;
                boarding.recordPersonalResult(player.getUUID(), won, alive);
            }
            boarding.finish(level);
            for (int i = 0; i < 40; i++) {
                var client = clients.get(i);
                var result = client.drainPayloads().stream().filter(LuggagePayload.class::isInstance)
                        .map(LuggagePayload.class::cast).findFirst().orElseThrow();
                helper.assertTrue(result.ending() && result.alive() == (i % 3 != 0)
                                && result.won() == (i % 2 == 0)
                                && result.mask() == (i % 2 == 0 ? Luggage.NOTE.bit() : Luggage.FIRECRACKER.bit()),
                        "Personal result must arrive accurately for passenger " + i);
            }
            helper.assertTrue(observer.drainPayloads().stream().noneMatch(LuggagePayload.class::isInstance),
                    "Observers must receive neither luggage nor a personal ending");
            helper.succeed();
        } finally {
            disconnectTestClients(level, clients);
            game.boarding().clear();
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase5_e2e_rounds")
    public static void dynamicRestrictionsToggleAndThreeConsecutiveRounds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<TestClient> clients = new ArrayList<>();

        try (ModularTestFixture fixture = new ModularTestFixture(level, helper.absolutePos(new BlockPos(1, 1, 1)))) {
            Vec3 readyCenter = fixture.readyPos();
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

            // 2. Run 3 consecutive full modular Baiyu rounds across all Harpy Express map effects with entities/blackout
            GameState game = level.getData(ModAttachments.GAME_STATE);
            TrainState train = level.getData(ModAttachments.TRAIN_STATE);
            BlackoutState blackout = level.getData(ModAttachments.BLACKOUT_STATE);

            var effects = List.of(ModMapEffects.HARPY_EXPRESS_NIGHT, ModMapEffects.HARPY_EXPRESS_DAY, ModMapEffects.HARPY_EXPRESS_SUNDOWN);

            for (int round = 0; round < 3; round++) {
                for (TestClient client : clients) {
                    client.player().teleportTo(readyCenter.x, readyCenter.y, readyCenter.z);
                    client.player().setGameMode(GameType.ADVENTURE);
                }
                helper.assertTrue(GameFunctions.startGame(level, ModGameModes.BAIYU, effects.get(round), GameConstants.getInTicks(5, 0)),
                        "Round " + (round + 1) + " should start on modular train");
                fixture.waitStarting();
                GameFunctions.initializeGame(level);
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE, "Round " + (round + 1) + " should be ACTIVE");
                helper.assertTrue(train.getSpeed() == 130, "Round " + (round + 1) + " modular train speed must be 130");

                for (int t = 0; t < 10; t++) {
                    game.serverTick();
                }

                // Spawn round entities inside modular car + trigger blackout to stress cleanup
                ServerPlayer p0 = clients.get(0).player();
                ServerPlayer p1 = clients.get(1).player();
                BlockPos lampPos = fixture.lampPos();
                helper.assertTrue(level.getBlockState(lampPos).getValue(BlockStateProperties.LIT),
                        "Assembled modular car lamp must start lit");
                helper.assertTrue(blackout.triggerBlackout(), "Blackout must trigger on active modular train");
                helper.assertFalse(level.getBlockState(lampPos).getValue(BlockStateProperties.LIT),
                        "Blackout must extinguish modular car lamp");

                Vec3 interior = Vec3.atCenterOf(fixture.interiorPos());
                FirecrackerEntity fc = ModEntities.FIRECRACKER.get().create(level);
                if (fc != null) {
                    fc.setPos(interior);
                    level.addFreshEntity(fc);
                }
                NoteEntity note = ModEntities.NOTE.get().create(level);
                if (note != null) {
                    note.setPos(interior);
                    level.addFreshEntity(note);
                }
                SeatEntity seat = ModEntities.SEAT.get().create(level);
                if (seat != null) {
                    seat.setPos(interior);
                    level.addFreshEntity(seat);
                }
                GameFunctions.killPlayer(p1, true, p0, GameConstants.DeathReasons.BAT);
                GameFunctions.killPlayer(p1, true, p0, GameConstants.DeathReasons.BAT);

                // Finalize round, recycle modular train, and verify zero entity/state leaks
                GameFunctions.stopGame(level);
                GameFunctions.finalizeGame(level);
                fixture.waitIdle();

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
        }
    }
}
