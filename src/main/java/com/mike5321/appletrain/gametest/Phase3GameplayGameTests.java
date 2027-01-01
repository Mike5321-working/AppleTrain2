package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.event.AllowPlayerDeathEvent;
import com.mike5321.appletrain.api.event.AllowPlayerOpenLockedDoorEvent;
import com.mike5321.appletrain.api.event.AllowPlayerPunchingEvent;
import com.mike5321.appletrain.api.event.CanSeePoisonEvent;
import com.mike5321.appletrain.api.event.GameLifecycleEvent;
import com.mike5321.appletrain.api.event.ShouldDropOnDeathEvent;
import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrimmedBedBlock;
import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.blockentity.TrimmedBedBlockEntity;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.network.GunShootPayload;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.network.ShootMuzzleS2CPayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.GameTimeState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.train.ModularTestFixture;
import com.mike5321.appletrain.util.PoisonUtils;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * End-to-end NeoForge GameTest verification suite for core Mixins, NeoForge native event replacements,
 * extension events, weapon/item/poison/blackout loops, and Baiyu lifecycle on modular trains.
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class Phase3GameplayGameTests {
    private Phase3GameplayGameTests() {
    }

    private static ServerPlayer spawnRealTestPlayer(ServerLevel level, String name, Vec3 pos, GameType mode) {
        CommonListenerCookie cookie = new CommonListenerCookie(
                new GameProfile(UUID.randomUUID(), name),
                0,
                ClientInformation.createDefault(),
                false,
                ConnectionType.NEOFORGE
        );
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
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
                com.mike5321.appletrain.network.LuggagePayload.TYPE.id()
        ));
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(mode);
        player.teleportTo(pos.x, pos.y, pos.z);
        return player;
    }

    private static void removeTestPlayers(ServerLevel level, List<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            if (p != null) {
                level.getServer().getPlayerList().remove(p);
            }
        }
        players.clear();
    }

    private static void resetWorldState(ServerLevel level) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        level.getData(ModAttachments.BLACKOUT_STATE).reset();
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
        level.getData(ModAttachments.GAME_TIME).setResetTime(0);
        level.getData(ModAttachments.GAME_TIME).setTime(0);
        for (PlayerBodyEntity e : level.getEntities(ModEntities.PLAYER_BODY.get(), x -> true)) e.discard();
        for (FirecrackerEntity e : level.getEntities(ModEntities.FIRECRACKER.get(), x -> true)) e.discard();
        for (NoteEntity e : level.getEntities(ModEntities.NOTE.get(), x -> true)) e.discard();
        for (ItemEntity e : level.getEntities(EntityType.ITEM, x -> true)) e.discard();
    }

    @GameTest(template = "empty", batch = "phase3_mixins")
    public static void commonMixinsApplyAndBehave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            // Force-load DedicatedPlayerList too so its Mixin is verified if present on classpath
            Class.forName("net.minecraft.server.dedicated.DedicatedPlayerList");

            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer p1 = spawnRealTestPlayer(level, "MixinA", base, GameType.ADVENTURE);
            ServerPlayer p2 = spawnRealTestPlayer(level, "MixinB", base.add(1, 0, 0), GameType.ADVENTURE);
            players.add(p1);
            players.add(p2);

            // 1. FoodDataMixin: locks food=20, saturation=0
            p1.getFoodData().setFoodLevel(5);
            p1.getFoodData().setSaturation(8.0f);
            p1.getFoodData().tick(p1);
            helper.assertTrue(p1.getFoodData().getFoodLevel() == 20, "FoodDataMixin should lock foodLevel to 20");
            helper.assertTrue(p1.getFoodData().getSaturationLevel() == 0.0f, "FoodDataMixin should lock saturation to 0");

            // 2. PlayerMixin: canEat always true; custom speed 0.07 walk / 0.1 sprint
            helper.assertTrue(p1.canEat(false), "PlayerMixin should allow eating at full hunger");
            p1.setSprinting(false);
            helper.assertTrue(Math.abs(p1.getSpeed() - 0.07f) < 0.001f, "Walking speed should be 0.07f");
            p1.setSprinting(true);
            helper.assertTrue(Math.abs(p1.getSpeed() - 0.1f) < 0.001f, "Sprinting speed should be 0.1f");
            p1.setSprinting(false);

            // 3. Player collision enforcement removed: players should not collide even when active
            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            helper.assertFalse(p1.canCollideWith(p2), "Players should not collide when game is inactive");
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            helper.assertFalse(p1.canCollideWith(p2), "Players should not collide when game is active");

            helper.succeed();
        } catch (ClassNotFoundException e) {
            helper.fail("Failed to load target class: " + e.getMessage());
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase3_events")
    public static void customEventsAndKillMechanics(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        List<Object> listeners = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer killer = spawnRealTestPlayer(level, "Killer", base, GameType.ADVENTURE);
            ServerPlayer victim = spawnRealTestPlayer(level, "Victim", base.add(1, 0, 0), GameType.ADVENTURE);
            players.add(killer);
            players.add(victim);

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killer, ModRoles.TRAVELER);
            game.addRole(victim, ModRoles.TRAVELER);
            GameTimeState timeState = level.getData(ModAttachments.GAME_TIME);
            timeState.setTime(GameConstants.getInTicks(2, 0));

            // AllowPlayerOpenLockedDoorEvent + CanSeePoisonEvent
            helper.assertFalse(GameplayHooks.canOpenLockedDoor(killer), "Locked door access defaults to false");
            Consumer<AllowPlayerOpenLockedDoorEvent> doorListener = e -> {
                if (e.getPlayer().equals(killer)) e.setAllowed(true);
            };
            NeoForge.EVENT_BUS.addListener(doorListener);
            listeners.add(doorListener);
            helper.assertTrue(GameplayHooks.canOpenLockedDoor(killer), "AllowPlayerOpenLockedDoorEvent should grant access");

            helper.assertFalse(CanSeePoisonEvent.check(victim), "CanSeePoisonEvent defaults to false");
            Consumer<CanSeePoisonEvent> poisonSightListener = e -> {
                if (e.getPlayer().equals(victim)) e.setVisible(true);
            };
            NeoForge.EVENT_BUS.addListener(poisonSightListener);
            listeners.add(poisonSightListener);
            helper.assertTrue(CanSeePoisonEvent.check(victim), "CanSeePoisonEvent should report visible=true");

            // AttackEntityEvent punching block + AllowPlayerPunchingEvent + Knife bypass
            AttackEntityEvent blockedPunch = new AttackEntityEvent(victim, killer);
            NeoForge.EVENT_BUS.post(blockedPunch);
            helper.assertTrue(blockedPunch.isCanceled(), "Empty-hand punching by adventure player should be canceled");

            victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.KNIFE.get()));
            AttackEntityEvent knifePunch = new AttackEntityEvent(victim, killer);
            NeoForge.EVENT_BUS.post(knifePunch);
            helper.assertFalse(knifePunch.isCanceled(), "Knife attack should not be canceled");
            victim.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            Consumer<AllowPlayerPunchingEvent> punchListener = e -> {
                if (e.getAttacker().equals(victim)) e.setAllowed(true);
            };
            NeoForge.EVENT_BUS.addListener(punchListener);
            listeners.add(punchListener);
            AttackEntityEvent allowedPunch = new AttackEntityEvent(victim, killer);
            NeoForge.EVENT_BUS.post(allowedPunch);
            helper.assertFalse(allowedPunch.isCanceled(), "AllowPlayerPunchingEvent should allow punching");

            // AllowPlayerDeathEvent cancel
            Consumer<AllowPlayerDeathEvent> deathCancelListener = e -> {
                if (e.getVictim().equals(victim) && e.getDeathReason().equals(GameConstants.DeathReasons.GENERIC)) {
                    e.setCanceled(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(deathCancelListener);
            listeners.add(deathCancelListener);
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.GENERIC);
            helper.assertTrue(GameFunctions.isPlayerAliveAndSurvival(victim), "Canceled AllowPlayerDeathEvent should prevent death");

            // Equip attacker with used Derringer, victim with Revolver + custom drop item
            ItemStack usedDerringer = new ItemStack(ModItems.DERRINGER.get());
            usedDerringer.set(ModDataComponents.USED.get(), true);
            killer.getInventory().setItem(0, usedDerringer);

            victim.getInventory().setItem(1, new ItemStack(ModItems.REVOLVER.get()));
            victim.getInventory().setItem(2, new ItemStack(ModItems.KEY.get()));
            Consumer<ShouldDropOnDeathEvent> dropListener = e -> {
                if (e.getStack().is(ModItems.KEY.get())) e.setShouldDrop(true);
            };
            NeoForge.EVENT_BUS.addListener(dropListener);
            listeners.add(dropListener);

            // First lethal hit downs victim without immediately eliminating or dropping items
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.KNIFE);
            helper.assertTrue(GameFunctions.isPlayerDowned(victim) && !victim.isSpectator(),
                    "First lethal hit should down victim instead of instant spectator");
            helper.assertTrue(Boolean.TRUE.equals(usedDerringer.get(ModDataComponents.USED.get())),
                    "Derringer should not reload until confirmed elimination");
            helper.assertTrue(level.getEntities(ModEntities.PLAYER_BODY.get(), e -> e.getPlayerUuid().equals(victim.getUUID())).isEmpty(),
                    "Corpse entity should not spawn while victim is still downed");

            // Finisher hit eliminates downed victim
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.KNIFE);

            helper.assertTrue(victim.isSpectator(), "Victim should become spectator on finisher death");
            helper.assertFalse(Boolean.TRUE.equals(usedDerringer.get(ModDataComponents.USED.get())),
                    "Attacker's used Derringer should replenish on confirmed elimination");
            helper.assertTrue(!level.getEntities(ModEntities.PLAYER_BODY.get(), e -> e.getPlayerUuid().equals(victim.getUUID())).isEmpty(),
                    "Corpse entity should spawn for victim");

            List<? extends ItemEntity> drops = level.getEntities(EntityType.ITEM, e -> true);
            boolean droppedRevolver = drops.stream().anyMatch(e -> e.getItem().is(ModItems.REVOLVER.get()));
            boolean droppedKey = drops.stream().anyMatch(e -> e.getItem().is(ModItems.KEY.get()));
            helper.assertTrue(droppedRevolver, "Revolver should drop on death");
            helper.assertTrue(droppedKey, "ShouldDropOnDeathEvent custom item should drop on death");

            helper.succeed();
        } finally {
            for (Object listener : listeners) {
                NeoForge.EVENT_BUS.unregister(listener);
            }
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase3_poison")
    public static void poisonAndSleepMechanics(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer killer = spawnRealTestPlayer(level, "Poisoner", base, GameType.ADVENTURE);
            ServerPlayer victim = spawnRealTestPlayer(level, "Sleeper", base.add(1, 0, 0), GameType.ADVENTURE);
            players.add(killer);
            players.add(victim);

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killer, ModRoles.TRAVELER);
            game.addRole(victim, ModRoles.TRAVELER);

            // 1. Sleep events: daytime sleep allowed, continue sleeping allowed, non-forced spawn blocked
            BlockPos bedFoot = helper.absolutePos(new BlockPos(2, 2, 2));
            BlockPos bedHead = bedFoot.relative(Direction.NORTH);
            level.setBlock(bedFoot, ModBlocks.WHITE_TRIMMED_BED.get().defaultBlockState()
                    .setValue(TrimmedBedBlock.FACING, Direction.NORTH)
                    .setValue(TrimmedBedBlock.PART, BedPart.FOOT), Block.UPDATE_ALL);
            level.setBlock(bedHead, ModBlocks.WHITE_TRIMMED_BED.get().defaultBlockState()
                    .setValue(TrimmedBedBlock.FACING, Direction.NORTH)
                    .setValue(TrimmedBedBlock.PART, BedPart.HEAD), Block.UPDATE_ALL);

            CanPlayerSleepEvent sleepEvent = new CanPlayerSleepEvent(victim, bedHead, Player.BedSleepingProblem.NOT_POSSIBLE_NOW);
            NeoForge.EVENT_BUS.post(sleepEvent);
            helper.assertTrue(sleepEvent.getProblem() == null, "CanPlayerSleepEvent should allow sleeping during daytime");

            CanContinueSleepingEvent continueEvent = new CanContinueSleepingEvent(victim, Player.BedSleepingProblem.NOT_POSSIBLE_NOW);
            NeoForge.EVENT_BUS.post(continueEvent);
            helper.assertTrue(continueEvent.mayContinueSleeping(), "CanContinueSleepingEvent should keep players asleep during daytime");

            PlayerSetSpawnEvent bedSpawn = new PlayerSetSpawnEvent(victim, level.dimension(), bedHead, false);
            NeoForge.EVENT_BUS.post(bedSpawn);
            helper.assertTrue(bedSpawn.isCanceled(), "Non-forced spawn point setting should be canceled");

            PlayerSetSpawnEvent forcedSpawn = new PlayerSetSpawnEvent(victim, level.dimension(), bedHead, true);
            NeoForge.EVENT_BUS.post(forcedSpawn);
            helper.assertFalse(forcedSpawn.isCanceled(), "Forced /spawnpoint should still be allowed");

            // 2. Poisoned food via LivingEntityUseItemEvent.Finish
            ItemStack poisonedApple = new ItemStack(Items.APPLE);
            poisonedApple.set(ModDataComponents.POISONER.get(), killer.getStringUUID());
            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            try {
                ItemStack.STREAM_CODEC.encode(buffer, poisonedApple);
                ItemStack received = ItemStack.STREAM_CODEC.decode(buffer);
                helper.assertFalse(killer.getStringUUID().equals(received.get(ModDataComponents.POISONER.get())),
                        "Poisoned food must not disclose the poisoner over the network");
            } finally {
                buffer.release();
            }
            BlockPos platePos = helper.absolutePos(new BlockPos(5, 2, 5));
            level.setBlock(platePos, ModBlocks.FOOD_PLATTER.get().defaultBlockState(), Block.UPDATE_ALL);
            BeveragePlateBlockEntity plate = (BeveragePlateBlockEntity) level.getBlockEntity(platePos);
            helper.assertTrue(plate != null, "Expected a food platter");
            plate.addItem(poisonedApple);
            plate.setPoisoner(killer.getStringUUID());
            var plateUpdate = plate.getUpdateTag(level.registryAccess());
            helper.assertTrue(plateUpdate.hasUUID("PoisonMarker") && !plateUpdate.toString().contains(killer.getStringUUID())
                            && killer.getStringUUID().equals(plate.getStoredItems().getFirst().get(ModDataComponents.POISONER.get())),
                    "Platter and stored food must not transmit the poisoner or lose server credit");
            EventHooks.onItemUseFinish(victim, poisonedApple, 0, ItemStack.EMPTY);

            PlayerPoisonState poison = victim.getData(ModAttachments.PLAYER_POISON);
            helper.assertTrue(poison.poisonTicks >= PlayerPoisonState.CLAMP_MIN_TICKS
                    && poison.poisonTicks <= PlayerPoisonState.CLAMP_MAX_TICKS, "Eating poisoned food should set poisonTicks");
            helper.assertTrue(killer.getUUID().equals(poison.poisoner), "Poisoner UUID should be recorded");
            helper.assertTrue(poison.serializeNBT(level.registryAccess()).hasUUID("poisoner")
                            && !poison.writeSyncTag().contains("poisoner"),
                    "Poison credit is server-only");

            // 3. Bed scorpion sting preserves killer UUID
            poison.reset();
            TrimmedBedBlockEntity bedBe = (TrimmedBedBlockEntity) level.getBlockEntity(bedHead);
            helper.assertTrue(bedBe != null, "TrimmedBedBlockEntity should exist at bed head");
            bedBe.setHasScorpion(true, killer.getUUID());
            var bedUpdate = bedBe.getUpdateTag(level.registryAccess());
            helper.assertTrue(!bedUpdate.contains("poisoner") && bedUpdate.hasUUID("PoisonMarker")
                            && !bedUpdate.getUUID("PoisonMarker").equals(killer.getUUID()),
                    "Scorpion update must use an anonymous particle marker");
            victim.startSleepInBed(bedHead);
            PoisonUtils.bedPoison(victim);
            helper.assertFalse(bedBe.hasScorpion(), "Scorpion should be consumed after stinging sleeper");
            helper.assertTrue(poison.poisonTicks > 0, "Bed scorpion should poison sleeping victim");
            helper.assertTrue(killer.getUUID().equals(poison.poisoner), "Bed scorpion should credit original poisoner UUID");
            victim.stopSleeping();

            // 4. Poison countdown downs victim (and subsequent bleedout/finisher eliminates)
            poison.setPoisonTicks(1, killer.getUUID());
            poison.serverTick();
            helper.assertTrue(GameFunctions.isPlayerDowned(victim) && !victim.isSpectator(),
                    "Poison reaching 0 ticks should down victim");
            helper.assertTrue(poison.poisonTicks == -1, "Poison ticks should clear upon downing");
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.POISON);
            helper.assertTrue(victim.isSpectator(), "Finishing poisoned downed victim should eliminate them");

            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase3_items")
    public static void itemsDoorsPickupAndBlackout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer outsider = spawnRealTestPlayer(level, "ItemOutsider", base, GameType.ADVENTURE);
            ServerPlayer traveler1 = spawnRealTestPlayer(level, "Traveler1", base.add(1, 0, 0), GameType.ADVENTURE);
            ServerPlayer traveler2 = spawnRealTestPlayer(level, "Traveler2", base.add(2, 0, 0), GameType.ADVENTURE);
            players.add(outsider);
            players.add(traveler1);
            players.add(traveler2);

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            // outsider intentionally has no assigned role while round is active
            game.addRole(traveler1, ModRoles.TRAVELER);
            game.addRole(traveler2, ModRoles.TRAVELER);

            // 1. ItemEntityPickupEvent.Pre gun pickup rules
            ItemEntity droppedGun = new ItemEntity(level, base.x, base.y, base.z, new ItemStack(ModItems.REVOLVER.get()));
            droppedGun.setThrower(traveler1);

            ItemEntityPickupEvent.Pre outsiderPickup = new ItemEntityPickupEvent.Pre(outsider, droppedGun);
            NeoForge.EVENT_BUS.post(outsiderPickup);
            helper.assertTrue(outsiderPickup.canPickup() == TriState.FALSE, "Roleless player in active round must not pick up dropped revolver");

            ItemEntityPickupEvent.Pre throwerPickup = new ItemEntityPickupEvent.Pre(traveler1, droppedGun);
            NeoForge.EVENT_BUS.post(throwerPickup);
            helper.assertTrue(throwerPickup.canPickup() == TriState.FALSE, "Thrower must not pick up own dropped revolver");

            traveler2.getInventory().setItem(0, new ItemStack(ModItems.REVOLVER.get()));
            ItemEntityPickupEvent.Pre alreadyArmedPickup = new ItemEntityPickupEvent.Pre(traveler2, droppedGun);
            NeoForge.EVENT_BUS.post(alreadyArmedPickup);
            helper.assertTrue(alreadyArmedPickup.canPickup() == TriState.FALSE, "Traveler already holding a gun must not pick up another");

            traveler2.getInventory().clearContent();
            ItemEntityPickupEvent.Pre validPickup = new ItemEntityPickupEvent.Pre(traveler2, droppedGun);
            NeoForge.EVENT_BUS.post(validPickup);
            helper.assertTrue(validPickup.canPickup() != TriState.FALSE, "Unarmed active traveler non-thrower should be allowed to pick up revolver");

            // 2. AdventureUsable via UseItemOnBlockEvent (Lockpick jam + Crowbar blast + Firecracker + Note)
            BlockPos doorPos = helper.absolutePos(new BlockPos(2, 2, 4));
            BlockState doorLower = ModBlocks.SMALL_WOOD_DOOR.get().defaultBlockState()
                    .setValue(SmallDoorBlock.FACING, Direction.NORTH)
                    .setValue(SmallDoorBlock.HALF, DoubleBlockHalf.LOWER);
            level.setBlock(doorPos, doorLower, Block.UPDATE_ALL);
            level.setBlock(doorPos.above(), doorLower.setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
            SmallDoorBlockEntity doorBe = (SmallDoorBlockEntity) level.getBlockEntity(doorPos);
            helper.assertTrue(doorBe != null, "SmallDoorBlockEntity should exist");

            // Adventure mode player (!mayBuild) shift-using Lockpick jams door
            helper.assertFalse(outsider.getAbilities().mayBuild, "Adventure player must not have mayBuild");
            ItemStack lockpick = new ItemStack(ModItems.LOCKPICK.get());
            outsider.setItemInHand(InteractionHand.MAIN_HAND, lockpick);
            outsider.setShiftKeyDown(true);
            BlockHitResult doorHit = new BlockHitResult(Vec3.atCenterOf(doorPos), Direction.SOUTH, doorPos, false);
            InteractionResult jamResult = lockpick.useOn(new UseOnContext(outsider, InteractionHand.MAIN_HAND, doorHit));
            helper.assertTrue(jamResult.consumesAction(), "Lockpick shift-use in Adventure mode should succeed via UseItemOnBlockEvent");
            helper.assertTrue(doorBe.isJammed(), "Door should be jammed by lockpick");
            outsider.setShiftKeyDown(false);

            // Crowbar blasts door permanently open in Adventure mode
            ItemStack crowbar = new ItemStack(ModItems.CROWBAR.get());
            outsider.setItemInHand(InteractionHand.MAIN_HAND, crowbar);
            InteractionResult pryResult = crowbar.useOn(new UseOnContext(outsider, InteractionHand.MAIN_HAND, doorHit));
            helper.assertTrue(pryResult.consumesAction(), "Crowbar use in Adventure mode should succeed");
            helper.assertTrue(doorBe.isBlasted() && doorBe.isOpen(), "Crowbar should blast door open");

            // Firecracker placed in Adventure mode
            BlockPos floorPos = helper.absolutePos(new BlockPos(5, 1, 5));
            level.setBlock(floorPos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            ItemStack firecracker = new ItemStack(ModItems.FIRECRACKER.get());
            outsider.setItemInHand(InteractionHand.MAIN_HAND, firecracker);
            BlockHitResult floorHit = new BlockHitResult(Vec3.atCenterOf(floorPos).add(0, 0.5, 0), Direction.UP, floorPos, false);
            firecracker.useOn(new UseOnContext(outsider, InteractionHand.MAIN_HAND, floorHit));
            helper.assertTrue(!level.getEntities(ModEntities.FIRECRACKER.get(), e -> true).isEmpty(), "FirecrackerEntity should spawn in Adventure mode");

            // Note placed in Adventure mode after writing note lines
            outsider.getData(ModAttachments.PLAYER_NOTE).setNote("Clue 1", "Clue 2", "", "");
            ItemStack note = new ItemStack(ModItems.NOTE.get());
            outsider.setItemInHand(InteractionHand.MAIN_HAND, note);
            note.useOn(new UseOnContext(outsider, InteractionHand.MAIN_HAND, floorHit));
            helper.assertTrue(!level.getEntities(ModEntities.NOTE.get(), e -> true).isEmpty(), "NoteEntity should spawn in Adventure mode");

            // 3. BodyBag removes PlayerBodyEntity
            PlayerBodyEntity body = ModEntities.PLAYER_BODY.get().create(level);
            helper.assertTrue(body != null, "PlayerBodyEntity creation should succeed");
            body.setPlayerUuid(traveler1.getUUID());
            body.setPos(base.x, base.y, base.z);
            level.addFreshEntity(body);
            ItemStack bodyBag = new ItemStack(ModItems.BODY_BAG.get());
            outsider.setItemInHand(InteractionHand.MAIN_HAND, bodyBag);
            InteractionResult bagResult = bodyBag.interactLivingEntity(outsider, body, InteractionHand.MAIN_HAND);
            helper.assertTrue(bagResult.consumesAction() && body.isRemoved(), "BodyBag should discard corpse entity");

            // 4. Blackout turns off lit lights on an active modular train run and reset restores them
            try (ModularTestFixture fixture = new ModularTestFixture(level, helper.absolutePos(new BlockPos(1, 1, 1)))) {
                BlockPos lampPos = fixture.lampPos();
                game.setGameStatus(GameState.GameStatus.ACTIVE);
                fixture.mountActiveRun(130, List.of(traveler1.getUUID()), java.util.Map.of(
                        lampPos, ModBlocks.WALL_LAMP.get().defaultBlockState().setValue(BlockStateProperties.LIT, true)));
                BlackoutState blackout = level.getData(ModAttachments.BLACKOUT_STATE);
                helper.assertTrue(blackout.triggerBlackout(), "Blackout should trigger on active modular run");
                helper.assertFalse(level.getBlockState(lampPos).getValue(BlockStateProperties.LIT), "Blackout should turn off lamp");
                blackout.reset();
                helper.assertTrue(level.getBlockState(lampPos).getValue(BlockStateProperties.LIT), "Blackout reset should restore lamp");
            }

            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase3_modes")
    public static void baiyuLifecycleEventsOnModularTrain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        List<Object> listeners = new ArrayList<>();

        try (ModularTestFixture fixture = new ModularTestFixture(level, helper.absolutePos(new BlockPos(1, 1, 1)))) {
            // Track GameLifecycleEvents
            AtomicInteger startCount = new AtomicInteger();
            AtomicInteger finishInitCount = new AtomicInteger();
            AtomicInteger stopCount = new AtomicInteger();
            AtomicInteger finishFinalizeCount = new AtomicInteger();
            Consumer<GameLifecycleEvent.Start> onStart = e -> startCount.incrementAndGet();
            Consumer<GameLifecycleEvent.FinishInitialize> onFinishInit = e -> finishInitCount.incrementAndGet();
            Consumer<GameLifecycleEvent.Stop> onStop = e -> stopCount.incrementAndGet();
            Consumer<GameLifecycleEvent.FinishFinalize> onFinishFinal = e -> finishFinalizeCount.incrementAndGet();
            NeoForge.EVENT_BUS.addListener(onStart);
            NeoForge.EVENT_BUS.addListener(onFinishInit);
            NeoForge.EVENT_BUS.addListener(onStop);
            NeoForge.EVENT_BUS.addListener(onFinishFinal);
            listeners.addAll(List.of(onStart, onFinishInit, onStop, onFinishFinal));

            Vec3 readyCenter = fixture.readyPos();
            for (int i = 0; i < 6; i++) {
                players.add(spawnRealTestPlayer(level, "P" + i, readyCenter, GameType.ADVENTURE));
            }

            GameState game = level.getData(ModAttachments.GAME_STATE);
            TrainState train = level.getData(ModAttachments.TRAIN_STATE);

            var effects = List.of(ModMapEffects.HARPY_EXPRESS_NIGHT, ModMapEffects.HARPY_EXPRESS_DAY);
            for (var effect : effects) {
                for (ServerPlayer p : players) {
                    p.setGameMode(GameType.ADVENTURE);
                    p.teleportTo(readyCenter.x, readyCenter.y, readyCenter.z);
                }
                helper.assertTrue(GameFunctions.startGame(level, ModGameModes.BAIYU, effect, GameConstants.getInTicks(5, 0)),
                        "Baiyu should start on selected modular train");
                fixture.waitStarting();
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STARTING, "Baiyu should enter STARTING");
                GameFunctions.initializeGame(level);
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE, "Baiyu should be ACTIVE");
                helper.assertTrue(train.getSpeed() == 130, "Modular Baiyu train should cruise at speed=130");
                helper.assertTrue(game.getAllWithRole(ModRoles.TRAVELER).size() == 6, "All 6 players should be TRAVELER");
                GameFunctions.stopGame(level);
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STOPPING, "stopGame should trigger STOPPING");
                GameFunctions.finalizeGame(level);
                fixture.waitIdle();
                helper.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE, "Finalize should return to INACTIVE");
                helper.assertTrue(train.getSpeed() == 0, "Modular train speed should reset to 0 after recycling");
            }

            helper.assertTrue(startCount.get() == 2 && finishInitCount.get() == 2
                    && stopCount.get() == 2 && finishFinalizeCount.get() == 2,
                    "All 4 GameLifecycleEvents should fire once per modular Baiyu round");

            helper.succeed();
        } finally {
            for (Object listener : listeners) {
                NeoForge.EVENT_BUS.unregister(listener);
            }
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "server_ray")
    public static void serverChecksGunRayAndRound(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = helper.absolutePos(new BlockPos(2, 3, 2)).getCenter();
            ServerPlayer shooter = spawnRealTestPlayer(level, "Marksman", base, GameType.ADVENTURE);
            ServerPlayer target = spawnRealTestPlayer(level, "Distant", base.add(0, 0, 16), GameType.ADVENTURE);
            ServerPlayer front = spawnRealTestPlayer(level, "Nearest", base.add(3, 0, 2), GameType.ADVENTURE);
            players.addAll(List.of(shooter, target, front));
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(shooter, ModRoles.TRAVELER);
            game.addRole(target, ModRoles.TRAVELER);
            game.addRole(front, ModRoles.TRAVELER);
            shooter.setYRot(0);
            shooter.setXRot(0);
            shooter.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.REVOLVER.get()));
            var shot = new GunShootPayload(target.getId());
            shot.fire(shooter);
            helper.assertFalse(GameFunctions.isPlayerDowned(target) || target.isSpectator(), "Target beyond 15 blocks must not be hit");
            helper.assertTrue(shooter.getCooldowns().isOnCooldown(ModItems.REVOLVER.get()), "Miss consumes cooldown");

            target.teleportTo(base.x, base.y, base.z + 5);
            shot.fire(shooter);
            helper.assertFalse(GameFunctions.isPlayerDowned(target) || target.isSpectator(), "Cannot refire on cooldown");
            shooter.getCooldowns().removeCooldown(ModItems.REVOLVER.get());
            shooter.setYRot(90);
            shot.fire(shooter);
            helper.assertFalse(GameFunctions.isPlayerDowned(target) || target.isSpectator(), "Cannot hit an off-axis target");
            shooter.setYRot(0);
            BlockPos wall = BlockPos.containing(shooter.getEyePosition()).south(1);
            level.setBlock(wall, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            shooter.getCooldowns().removeCooldown(ModItems.REVOLVER.get());
            shot.fire(shooter);
            helper.assertFalse(GameFunctions.isPlayerDowned(target) || target.isSpectator(), "Solid block must stop a bullet");
            level.setBlock(wall, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            front.teleportTo(base.x, base.y, base.z + 2);
            shooter.getCooldowns().removeCooldown(ModItems.REVOLVER.get());
            shot.fire(shooter);
            helper.assertTrue(!GameFunctions.isPlayerDowned(front) && !GameFunctions.isPlayerDowned(target),
                    "Cannot select a target behind a player");

            shooter.getCooldowns().removeCooldown(ModItems.REVOLVER.get());
            game.setGameStatus(GameState.GameStatus.STOPPING);
            new GunShootPayload(front.getId()).fire(shooter);
            helper.assertFalse(GameFunctions.isPlayerDowned(front), "Cannot fire during settlement");
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            shooter.setGameMode(GameType.SPECTATOR);
            new GunShootPayload(front.getId()).fire(shooter);
            helper.assertFalse(GameFunctions.isPlayerDowned(front), "Spectators cannot shoot");
            shooter.setGameMode(GameType.ADVENTURE);
            new GunShootPayload(front.getId()).fire(shooter);
            helper.assertTrue(GameFunctions.isPlayerDowned(front), "First visible player should be downed");

            ItemStack derringer = new ItemStack(ModItems.DERRINGER.get());
            shooter.setItemInHand(InteractionHand.MAIN_HAND, derringer);
            new GunShootPayload(-1).fire(shooter);
            shot.fire(shooter);
            helper.assertTrue(!GameFunctions.isPlayerDowned(target) && !target.isSpectator()
                            && derringer.getOrDefault(ModDataComponents.USED.get(), false),
                    "Derringer miss spends the round and prevents another shot");
            derringer.set(ModDataComponents.USED.get(), false);
            shot.fire(shooter);
            helper.assertTrue(GameFunctions.isPlayerDowned(target) && derringer.getOrDefault(ModDataComponents.USED.get(), false),
                    "First Derringer hit should down target and wait for confirmed elimination to reload");
            GameFunctions.killPlayer(target, true, shooter, GameConstants.DeathReasons.GUN);
            helper.assertTrue(target.isSpectator() && !derringer.getOrDefault(ModDataComponents.USED.get(), false),
                    "A confirmed derringer kill should reload it");
            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    private static void releaseKnife(ServerPlayer player, int ticks) {
        player.startUsingItem(InteractionHand.MAIN_HAND);
        for (int i = 0; i < ticks; i++) player.doTick();
        player.releaseUsingItem();
    }

    @GameTest(template = "empty", batch = "server_knife")
    public static void knifeRequiresServerChargeAndSight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = helper.absolutePos(new BlockPos(2, 3, 2)).getCenter();
            ServerPlayer killer = spawnRealTestPlayer(level, "KnifeUser", base, GameType.ADVENTURE);
            ServerPlayer victim = spawnRealTestPlayer(level, "KnifeTarget", base.add(0, 0, 2.5), GameType.ADVENTURE);
            players.addAll(List.of(killer, victim));
            game.setGameMode(ModGameModes.BAIYU);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killer, ModRoles.TRAVELER);
            game.addRole(victim, ModRoles.TRAVELER);
            killer.setNoGravity(true);
            killer.setYRot(0);
            killer.setXRot(0);
            killer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.KNIFE.get()));
            releaseKnife(killer, 10);
            helper.assertFalse(GameFunctions.isPlayerDowned(victim) || victim.isSpectator(), "Early release must not stab");
            BlockPos wall = BlockPos.containing(killer.getEyePosition()).south(1);
            level.setBlock(wall, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            releaseKnife(killer, 12);
            helper.assertFalse(GameFunctions.isPlayerDowned(victim) || victim.isSpectator(), "Knife cannot stab through a wall");
            level.setBlock(wall, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            victim.teleportTo(base.x, base.y, base.z + 4);
            releaseKnife(killer, 12);
            helper.assertFalse(GameFunctions.isPlayerDowned(victim) || victim.isSpectator(), "Knife cannot stab beyond three blocks");
            victim.teleportTo(base.x, base.y, base.z + 2.5);
            killer.getCooldowns().addCooldown(ModItems.KNIFE.get(), 60);
            releaseKnife(killer, 12);
            helper.assertFalse(GameFunctions.isPlayerDowned(victim) || victim.isSpectator(), "Knife cooldown must be enforced");
            killer.getCooldowns().removeCooldown(ModItems.KNIFE.get());
            game.setGameStatus(GameState.GameStatus.STOPPING);
            releaseKnife(killer, 12);
            helper.assertFalse(GameFunctions.isPlayerDowned(victim) || victim.isSpectator(), "Charged knife cannot kill during settlement");
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            killer.setYRot(90);
            releaseKnife(killer, 12);
            helper.assertFalse(GameFunctions.isPlayerDowned(victim) || victim.isSpectator(), "A charged knife still requires aim");
            killer.setYRot(0);
            releaseKnife(killer, 11);
            helper.assertTrue(GameFunctions.isPlayerDowned(victim) && !victim.isSpectator()
                            && killer.getCooldowns().isOnCooldown(ModItems.KNIFE.get()),
                    "Charged server release must down the visible victim and start cooldown");
            // Second charged stab aimed down at prone victim executes them
            killer.getCooldowns().removeCooldown(ModItems.KNIFE.get());
            killer.setXRot(28f);
            releaseKnife(killer, 11);
            helper.assertTrue(victim.isSpectator(), "Second charged knife stab must execute downed victim");
            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "phase3_weapons")
    public static void weaponsAndSprintStamina(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer attacker = spawnRealTestPlayer(level, "WeaponAttacker", base, GameType.ADVENTURE);
            ServerPlayer target1 = spawnRealTestPlayer(level, "Target1", base.add(1.5, 0, 0), GameType.ADVENTURE);
            ServerPlayer target2 = spawnRealTestPlayer(level, "Target2", base.add(2.0, 0, 0), GameType.ADVENTURE);
            ServerPlayer runner = spawnRealTestPlayer(level, "Runner", base.add(0, 0, 1.5), GameType.ADVENTURE);
            players.addAll(List.of(attacker, target1, target2, runner));

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(attacker, ModRoles.TRAVELER);
            game.addRole(target1, ModRoles.TRAVELER);
            game.addRole(target2, ModRoles.TRAVELER);
            game.addRole(runner, ModRoles.TRAVELER);

            // 1. Bat uncharged swing does not down; full-charge swing downs then finisher executes via AttackEntityEvent
            attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.BAT.get()));
            attacker.doTick();
            attacker.resetAttackStrengthTicker();
            AttackEntityEvent unchargedBat = new AttackEntityEvent(attacker, target1);
            NeoForge.EVENT_BUS.post(unchargedBat);
            helper.assertTrue(GameFunctions.isPlayerStandingAndAlive(target1), "Uncharged Bat swing should not down target");

            for (int t = 0; t < 30; t++) {
                attacker.doTick();
            }
            AttackEntityEvent batAttack = new AttackEntityEvent(attacker, target1);
            NeoForge.EVENT_BUS.post(batAttack);
            helper.assertTrue(batAttack.isCanceled(), "Bat full-charge attack should cancel vanilla damage");
            helper.assertTrue(GameFunctions.isPlayerDowned(target1) && !target1.isSpectator(),
                    "Bat full-charge attack should down target first");
            for (int t = 0; t < 30; t++) {
                attacker.doTick();
            }
            AttackEntityEvent batFinisher = new AttackEntityEvent(attacker, target1);
            NeoForge.EVENT_BUS.post(batFinisher);
            helper.assertTrue(target1.isSpectator(), "Second Bat full-charge attack should execute downed target");

            // 2. KnifeItem attribute modifier adds +0.5 ATTACK_KNOCKBACK
            attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.KNIFE.get()));
            attacker.doTick();
            double knifeKb = attacker.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_KNOCKBACK);
            helper.assertTrue(knifeKb >= 0.5 - 1e-4, "Holding Knife should grant +0.5 ATTACK_KNOCKBACK attribute modifier");

            // 3. Unified sprint stamina (224 ticks = 11.2s), bottom-20% linear speed decay penalty,
            //    and 0%->20% sprint recovery lock
            helper.assertTrue(GameConstants.MAX_SPRINT_TICKS == 224
                            && ModRoles.TRAVELER.getMaxSprintTime() == GameConstants.MAX_SPRINT_TICKS,
                    "Traveler must use the unified 224-tick (11.2s) max sprint stamina");
            GameFunctions.resetPlayerStamina(runner);
            GameFunctions.resetPlayerStamina(attacker);
            runner.setSprinting(true);
            attacker.setSprinting(true);

            // Drain 168 ticks -> 56 ticks left (25% > 20%): still full 0.10f sprint speed, no penalty yet
            for (int t = 0; t < 168; t++) {
                runner.aiStep();
                attacker.aiStep();
            }
            helper.assertTrue(runner.isSprinting() && attacker.isSprinting(), "Both players should still be sprinting at 25% stamina");
            helper.assertFalse(GameFunctions.isPlayerInExhaustionPenaltyZone(runner), "25% stamina should be above 20% penalty zone");
            helper.assertTrue(Math.abs(runner.getSpeed() - GameConstants.BASE_SPRINT_SPEED) < 0.001f,
                    "Sprint speed above 20% stamina should remain 0.10f");

            // Drain 34 more ticks -> 22 ticks left (~9.8% = halfway through bottom 20% penalty zone): speed decays linearly
            for (int t = 0; t < 34; t++) {
                runner.aiStep();
                attacker.aiStep();
            }
            helper.assertTrue(GameFunctions.isPlayerInExhaustionPenaltyZone(runner), "10% stamina must be in 20% exhaustion penalty zone");
            float midPenaltySpeed = runner.getSpeed();
            helper.assertTrue(midPenaltySpeed < GameConstants.BASE_SPRINT_SPEED - 0.01f
                            && midPenaltySpeed > GameConstants.EXHAUSTED_MIN_SPEED + 0.01f,
                    "Sprint speed at ~10% stamina should decay linearly between 0.10f and 0.056f, got " + midPenaltySpeed);

            // Drain remaining 22 ticks -> 0 stamina: both stop sprinting and enter exhaustion lock
            for (int t = 0; t < 24; t++) {
                runner.aiStep();
                attacker.aiStep();
            }
            helper.assertFalse(runner.isSprinting(), "Runner sprint should stop once 224-tick stamina drains");
            helper.assertFalse(attacker.isSprinting(), "Attacker sprint should also stop once unified 224-tick stamina drains");
            helper.assertTrue(GameFunctions.isPlayerSprintExhausted(runner) && GameFunctions.isPlayerSprintExhausted(attacker),
                    "Depleting stamina to 0 must engage 20% sprint exhaustion lock");

            // Recover 80 ticks (+20.0 stamina < 44.8 threshold): re-sprinting must remain blocked and walk speed penalized
            for (int t = 0; t < 80; t++) {
                runner.aiStep();
            }
            runner.setSprinting(true);
            helper.assertFalse(runner.isSprinting(), "Player must not be able to sprint before recovering to 20% stamina");
            helper.assertTrue(runner.getSpeed() < GameConstants.BASE_WALK_SPEED - 0.002f,
                    "Walk speed inside 0%->20% recovery zone should suffer decay penalty");

            // Recover remaining 100 ticks (>= 44.8 stamina = 20%): exhaustion lock clears and sprint can resume
            for (int t = 0; t < 100; t++) {
                runner.aiStep();
            }
            helper.assertFalse(GameFunctions.isPlayerSprintExhausted(runner), "Exhaustion lock should clear at >= 20% stamina");
            helper.assertTrue(Math.abs(runner.getSpeed() - GameConstants.BASE_WALK_SPEED) < 0.001f,
                    "Walk speed at >= 20% stamina should return to 0.07f");
            runner.setSprinting(true);
            helper.assertTrue(runner.isSprinting(), "Player should be able to sprint again once recovered to >= 20% stamina");
            runner.setSprinting(false);

            // 4. GrenadeEntity detonation downs then executes nearby alive survival player
            level.setBlock(target2.blockPosition().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            GrenadeEntity grenade = new GrenadeEntity(level);
            grenade.setOwner(attacker);
            grenade.setPos(target2.getX(), target2.getY(), target2.getZ());
            level.addFreshEntity(grenade);
            grenade.setDeltaMovement(0, -1, 0);
            for (int t = 0; t < 10 && !grenade.isRemoved(); t++) {
                grenade.tick();
            }
            helper.assertTrue(grenade.isRemoved(), "Grenade should detonate and discard on impact");
            helper.assertTrue(GameFunctions.isPlayerDowned(target2) && !target2.isSpectator(),
                    "First grenade blast should down nearby survival player");

            GrenadeEntity grenade2 = new GrenadeEntity(level);
            grenade2.setOwner(attacker);
            grenade2.setPos(target2.getX(), target2.getY(), target2.getZ());
            level.addFreshEntity(grenade2);
            grenade2.setDeltaMovement(0, -1, 0);
            for (int t = 0; t < 10 && !grenade2.isRemoved(); t++) {
                grenade2.tick();
            }
            helper.assertTrue(target2.isSpectator(), "Second grenade blast should execute downed player");

            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }
}
