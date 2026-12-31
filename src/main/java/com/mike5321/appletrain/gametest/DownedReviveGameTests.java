package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.Luggage;
import com.mike5321.appletrain.network.AnnounceEndingPayload;
import com.mike5321.appletrain.network.AnnounceWelcomePayload;
import com.mike5321.appletrain.network.GunDropPayload;
import com.mike5321.appletrain.network.LuggagePayload;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.network.ShootMuzzleS2CPayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.GameTimeState;
import com.mike5321.appletrain.state.world.RoundEndState;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * End-to-end NeoForge GameTest verification suite for the downed / near-death,
 * automatic gasping, F-hold rescue (barehanded & Medkit), dragging, BodyBag execution,
 * downed player restrictions, and team-wipe win mechanics.
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DownedReviveGameTests {
    private DownedReviveGameTests() {
    }

    private static ServerPlayer spawnTestPlayer(ServerLevel level, String name, Vec3 pos, GameType mode) {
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
        player.setPos(pos.x, pos.y, pos.z);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(mode);
        player.teleportTo(level, pos.x, pos.y, pos.z, 0.0f, 0.0f);
        return player;
    }

    private static void removeTestPlayers(ServerLevel level, List<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            player.getData(ModAttachments.PLAYER_DOWNED).reset();
            level.getServer().getPlayerList().remove(player);
        }
        players.clear();
    }

    private static void resetWorldState(ServerLevel level) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
        level.getData(ModAttachments.ROUND_END).clear();
        level.getData(ModAttachments.GAME_TIME).reset();
        for (PlayerBodyEntity body : level.getEntities(ModEntities.PLAYER_BODY.get(), e -> true)) {
            body.discard();
        }
        for (ItemEntity item : level.getEntities(EntityType.ITEM, e -> true)) {
            item.discard();
        }
    }

    @GameTest(template = "empty", batch = "downed_bleedout")
    public static void downedBleedoutGaspAndInstantFallDeath(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer killer = spawnTestPlayer(level, "DownKiller", base, GameType.ADVENTURE);
            ServerPlayer victim = spawnTestPlayer(level, "BleedVictim", base.add(2, 0, 0), GameType.ADVENTURE);
            ServerPlayer faller = spawnTestPlayer(level, "TrainFaller", base.add(4, 0, 0), GameType.ADVENTURE);
            players.addAll(List.of(killer, victim, faller));

            GameState game = level.getData(ModAttachments.GAME_STATE);
            GameTimeState timeState = level.getData(ModAttachments.GAME_TIME);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killer, ModRoles.KILLER);
            game.addRole(victim, ModRoles.CIVILIAN);
            game.addRole(faller, ModRoles.CIVILIAN);
            timeState.setTime(1000);

            // 1. FELL_OUT_OF_TRAIN bypasses downed state and kills immediately
            GameFunctions.killPlayer(faller, true, null, GameConstants.DeathReasons.FELL_OUT_OF_TRAIN);
            helper.assertTrue(faller.isSpectator() && !GameFunctions.isPlayerDowned(faller),
                    "FELL_OUT_OF_TRAIN must bypass downed state and eliminate immediately");

            // 2. Equip killer with used Derringer & victim with Revolver
            ItemStack usedDerringer = new ItemStack(ModItems.DERRINGER.get());
            usedDerringer.set(ModDataComponents.USED.get(), true);
            killer.getInventory().setItem(0, usedDerringer);
            victim.getInventory().setItem(1, new ItemStack(ModItems.REVOLVER.get()));

            int timeBefore = timeState.getTime();
            victim.setYRot(72.0f);
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.KNIFE);

            PlayerDownedState state = victim.getData(ModAttachments.PLAYER_DOWNED);
            helper.assertTrue(state.isDowned() && !victim.isSpectator(), "Lethal hit must enter DOWNED phase");
            helper.assertFalse(state.canCrawl(), "Downed player cannot crawl during initial fall impact");
            helper.assertTrue(victim.getSpeed() <= 1e-4f, "Movement speed must be 0 during initial fall");

            // Verify prone dimensions and privacy of lastAttacker over sync wire
            EntityDimensions proneDims = victim.getDefaultDimensions(Pose.STANDING);
            helper.assertTrue(Math.abs(proneDims.height() - 0.6f) < 0.05f && Math.abs(proneDims.eyeHeight() - 0.24f) < 0.05f,
                    "Downed player should adopt prone 0.6x0.6 dimensions with low 0.24 eye height");
            helper.assertFalse(state.writeSyncTag().contains("lastAttacker"),
                    "lastAttacker must remain server-only and never be synced to clients");

            // Advance past fall animation (17 ticks) -> slow crawl enabled
            for (int t = 0; t < GameConstants.DOWNED_FALL_TICKS; t++) {
                state.serverTick();
            }
            helper.assertTrue(state.isProne() && state.canCrawl(), "After fall ticks, victim should be prone and able to crawl");
            helper.assertTrue(victim.getSpeed() > 0.005f && victim.getSpeed() < 0.03f,
                    "Downed crawl speed must be very slow (~0.018f)");

            // Advance past first auto-gasp (fall + 29 ticks) + one interval (80 ticks) -> gaspCounter >= 2
            for (int t = 0; t < 120; t++) {
                state.serverTick();
            }
            helper.assertTrue(state.getGaspCounter() >= 2,
                    "Downed player must automatically gasp periodically while prone (got " + state.getGaspCounter() + ")");
            helper.assertTrue(state.isDowned() && !victim.isSpectator(), "Victim should still be downed before 30s bleedout");

            // Tick remaining bleedout ticks until 30s (600 ticks total) expires
            int remaining = state.getBleedTicksRemaining();
            for (int t = 0; t < remaining; t++) {
                state.serverTick();
            }

            helper.assertTrue(victim.isSpectator(), "Bleedout timeout must transition victim to SPECTATOR");
            helper.assertFalse(GameFunctions.isPlayerDowned(victim), "Downed state must clear on bleedout death");
            helper.assertFalse(Boolean.TRUE.equals(usedDerringer.get(ModDataComponents.USED.get())),
                    "Bleedout death must credit original attacker and reload their Derringer");
            helper.assertTrue(timeState.getTime() == timeBefore + GameConstants.TIME_ON_CIVILIAN_KILL,
                    "Bleedout death of innocent must add TIME_ON_CIVILIAN_KILL");

            List<? extends PlayerBodyEntity> bodies = level.getEntities(ModEntities.PLAYER_BODY.get(),
                    e -> e.getPlayerUuid().equals(victim.getUUID()));
            helper.assertTrue(bodies.size() == 1 && bodies.getFirst().isAlreadyProne(),
                    "Bleedout death must spawn a seamless alreadyProne PlayerBodyEntity");
            boolean droppedRevolver = level.getEntities(EntityType.ITEM, e -> true).stream()
                    .anyMatch(e -> e.getItem().is(ModItems.REVOLVER.get()));
            helper.assertTrue(droppedRevolver, "Bleedout death must drop victim's Revolver");

            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "downed_revive")
    public static void reviveBarehandedMedkitMoveCancelAndRise(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer killer = spawnTestPlayer(level, "ReviveKiller", base, GameType.ADVENTURE);
            ServerPlayer victim = spawnTestPlayer(level, "ReviveVictim", base.add(1.2, 0, 0), GameType.ADVENTURE);
            ServerPlayer rescuer = spawnTestPlayer(level, "Rescuer", base.add(2.2, 0, 0), GameType.ADVENTURE);
            players.addAll(List.of(killer, victim, rescuer));

            GameState game = level.getData(ModAttachments.GAME_STATE);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killer, ModRoles.KILLER);
            game.addRole(victim, ModRoles.CIVILIAN);
            game.addRole(rescuer, ModRoles.CIVILIAN);

            // Down victim
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.KNIFE);
            PlayerDownedState victimState = victim.getData(ModAttachments.PLAYER_DOWNED);
            PlayerDownedState rescuerState = rescuer.getData(ModAttachments.PLAYER_DOWNED);
            helper.assertTrue(victimState.isDowned(), "Victim should be downed");

            // 1. Start barehanded rescue -> bleedout pauses during rescue, moving away cancels it
            helper.assertTrue(PlayerDownedState.startRescue(rescuer, victim), "Rescuer should start barehanded rescue");
            helper.assertTrue(victimState.isBeingRescued() && !victimState.isRescueUsingMedkit(),
                    "Barehanded rescue should set rescueTargetTicks to 100");
            helper.assertTrue(victimState.getRescueTargetTicks() == GameConstants.RESCUE_NORMAL_TICKS,
                    "Expected 100 ticks for barehanded rescue");

            int bleedBefore = victimState.getBleedTicksRemaining();
            for (int t = 0; t < 15; t++) {
                rescuerState.serverTick();
                victimState.serverTick();
            }
            helper.assertTrue(victimState.getBleedTicksRemaining() == bleedBefore,
                    "Bleedout timer must pause while victim is actively being rescued");
            helper.assertTrue(victimState.getRescueProgressTicks() == 15, "Rescue progress should advance while holding");

            // Move rescuer > 0.55 blocks away -> rescue cancels
            rescuer.teleportTo(base.x + 3.2, base.y, base.z);
            rescuerState.serverTick();
            victimState.serverTick();
            helper.assertFalse(victimState.isBeingRescued() || rescuerState.isRescuingSomeone(),
                    "Moving away from anchor must cancel rescue");

            // 2. Complete full 5.0s (100 ticks) barehanded rescue -> RISING (27) -> WEAK (80) -> NONE
            rescuer.teleportTo(base.x + 2.0, base.y, base.z);
            helper.assertTrue(PlayerDownedState.startRescue(rescuer, victim), "Rescuer should restart rescue");
            for (int t = 0; t < GameConstants.RESCUE_NORMAL_TICKS; t++) {
                rescuerState.serverTick();
                victimState.serverTick();
            }
            helper.assertTrue(victimState.isRising() && !rescuerState.isRescuingSomeone(),
                    "100 ticks barehanded must finish rescue and enter RISING");
            helper.assertTrue(rescuerState.isActorPullingSomeoneUp(),
                    "Rescuer must enter coordinated two-person pull-up follow-through upon completing rescue");

            for (int t = 0; t < GameConstants.RESCUE_RISE_TICKS; t++) {
                rescuerState.serverTick();
                victimState.serverTick();
            }
            helper.assertTrue(victimState.isWeak(), "After 27 rising ticks, victim must enter WEAK phase");
            helper.assertFalse(rescuerState.isActorPullingSomeoneUp(), "Pull-up follow-through must clear cleanly after rising");

            for (int t = 0; t < GameConstants.RESCUE_WEAKNESS_TICKS; t++) {
                victimState.serverTick();
            }
            helper.assertTrue(victimState.getPhase() == PlayerDownedState.Phase.NONE,
                    "After 80 weakness ticks, victim must return to NONE");
            helper.assertTrue(Math.abs(victim.getDefaultDimensions(Pose.STANDING).height() - 1.8f) < 0.05f,
                    "Revived standing player must regain full 1.8 block height");

            // 3. Unlimited revives + Medkit 2.0s (40 ticks) rescue by ANY standing player (including killer), consuming Medkit
            GameFunctions.killPlayer(victim, true, killer, GameConstants.DeathReasons.BAT);
            helper.assertTrue(victimState.isDowned(), "Previously revived player can be downed again");

            killer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.MEDKIT.get()));
            helper.assertTrue(PlayerDownedState.startRescue(killer, victim),
                    "Any standing player (including Killer) should be able to revive");
            helper.assertTrue(victimState.isRescueUsingMedkit()
                            && victimState.getRescueTargetTicks() == GameConstants.RESCUE_MEDKIT_TICKS,
                    "Holding Medkit must shorten rescue duration to 40 ticks (2.0s)");

            PlayerDownedState killerState = killer.getData(ModAttachments.PLAYER_DOWNED);
            for (int t = 0; t < GameConstants.RESCUE_MEDKIT_TICKS; t++) {
                killerState.serverTick();
                victimState.serverTick();
            }
            helper.assertTrue(victimState.isRising(), "40 ticks with Medkit must complete rescue");
            helper.assertTrue(killer.getMainHandItem().isEmpty(), "Medkit must be consumed upon rescue completion");

            // 4. Verify directional & wall-adaptive FallStyle resolution (Front -> BACK_SLUMP, Back -> KNEE_COLLAPSE_SIDE, Poison -> POISON_CLUTCH, Wall -> WALL_SLUMP)
            victim.setYRot(-90.0f); // Facing +X; killer at base (+0), victim at base + (1.2, 0, 0) -> killer is BEHIND (-X)
            helper.assertTrue(PlayerDownedState.resolveFallStyle(victim, killer, GameConstants.DeathReasons.KNIFE).style()
                            == PlayerDownedState.FallStyle.KNEE_COLLAPSE_SIDE,
                    "Backstab from behind must select KNEE_COLLAPSE_SIDE");
            victim.setYRot(90.0f); // Facing -X toward killer -> front shot
            helper.assertTrue(PlayerDownedState.resolveFallStyle(victim, killer, GameConstants.DeathReasons.GUN).style()
                            == PlayerDownedState.FallStyle.BACK_SLUMP,
                    "Front gunshot in open room must select BACK_SLUMP");
            helper.assertTrue(PlayerDownedState.resolveFallStyle(victim, killer, GameConstants.DeathReasons.POISON).style()
                            == PlayerDownedState.FallStyle.POISON_CLUTCH,
                    "Poison collapse in open room must select POISON_CLUTCH");
            BlockPos wallPos = BlockPos.containing(victim.getX() + 0.65, victim.getY() + 1.0, victim.getZ());
            level.setBlockAndUpdate(wallPos, net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState());
            try {
                helper.assertTrue(PlayerDownedState.resolveFallStyle(victim, killer, GameConstants.DeathReasons.GUN).style()
                                == PlayerDownedState.FallStyle.WALL_SLUMP,
                        "Front gunshot with train wall right behind victim must select WALL_SLUMP");
            } finally {
                level.setBlockAndUpdate(wallPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }

            // 5. Verify Luggage.MEDKIT cost (2), budget validation, and stack item
            helper.assertTrue(Luggage.MEDKIT.cost == 2, "Medkit luggage cost must be 2");
            helper.assertTrue(Luggage.valid(Luggage.MEDKIT.bit() | Luggage.NOTE.bit()),
                    "Medkit (2) + Note (1) should fit within 3 luggage energy");
            helper.assertFalse(Luggage.valid(Luggage.MEDKIT.bit() | Luggage.FIRECRACKER.bit()),
                    "Medkit (2) + Firecracker (2) must exceed 3 luggage energy");
            helper.assertTrue(Luggage.MEDKIT.stack().is(ModItems.MEDKIT.get()),
                    "Luggage.MEDKIT stack must yield Medkit item");

            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }

    @GameTest(template = "empty", batch = "downed_drag_and_wipe")
    public static void dragGripBodyBagRestrictionsAndTeamWipe(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            Vec3 base = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 2, 4)));
            ServerPlayer killer = spawnTestPlayer(level, "DragKiller", base, GameType.ADVENTURE);
            ServerPlayer civ1 = spawnTestPlayer(level, "DragCiv1", base.add(0, 0, 2), GameType.ADVENTURE);
            ServerPlayer civ2 = spawnTestPlayer(level, "DragCiv2", base.add(2, 0, 2), GameType.ADVENTURE);
            players.addAll(List.of(killer, civ1, civ2));
            players.forEach(p -> p.setNoGravity(true));

            GameState game = level.getData(ModAttachments.GAME_STATE);
            RoundEndState roundEnd = level.getData(ModAttachments.ROUND_END);
            level.getData(ModAttachments.GAME_TIME).setTime(1200);
            game.setGameMode(ModGameModes.MURDER);
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(killer, ModRoles.KILLER);
            game.addRole(civ1, ModRoles.CIVILIAN);
            game.addRole(civ2, ModRoles.CIVILIAN);

            // Down civ1 facing South (yaw = 0 -> forward +Z is head/shoulders, -Z is feet/boots)
            civ1.setYRot(0f);
            GameFunctions.killPlayer(civ1, true, killer, GameConstants.DeathReasons.KNIFE);
            PlayerDownedState civ1State = civ1.getData(ModAttachments.PLAYER_DOWNED);
            PlayerDownedState killerState = killer.getData(ModAttachments.PLAYER_DOWNED);
            helper.assertTrue(civ1State.isDowned(), "civ1 should be downed");

            // 1. Auto-select grip: approaching from head (+Z) -> collar grip; approaching from feet (-Z) -> ankle grip
            killer.teleportTo(base.x, base.y, base.z + 3.2);
            helper.assertTrue(PlayerDownedState.toggleDrag(killer, civ1), "Should start dragging from head end");
            helper.assertTrue(civ1State.isBeingDragged() && civ1State.isDragCollarGrip(),
                    "Approaching from head/shoulders end must select collar grip");
            helper.assertFalse(PlayerDownedState.toggleDrag(killer, civ1), "Re-toggling drag must release victim");
            helper.assertFalse(civ1State.isBeingDragged(), "Victim must be released after toggle off");

            killer.teleportTo(base.x, base.y, base.z + 0.8);
            helper.assertTrue(PlayerDownedState.toggleDrag(killer, civ1), "Should start dragging from feet end");
            helper.assertTrue(civ1State.isBeingDragged() && !civ1State.isDragCollarGrip(),
                    "Approaching from feet end must select ankle grip");

            // Move dragger back and tick -> victim follows dragger
            double zBefore = civ1.getZ();
            killer.teleportTo(base.x, base.y, base.z - 0.5);
            for (int t = 0; t < 10; t++) {
                killerState.serverTick();
                civ1State.serverTick();
            }
            helper.assertTrue(civ1.getZ() < zBefore - 0.3 && civ1State.getDragDistance() > 0.2f,
                    "Dragged victim must follow moving dragger");
            PlayerDownedState.stopDrag(killer);
            helper.assertFalse(civ1State.isBeingDragged(), "stopDrag must release victim");

            // 2. Downed player restrictions (attack, pickup, item use, toss, chat all blocked)
            AttackEntityEvent downedAttack = new AttackEntityEvent(civ1, killer);
            NeoForge.EVENT_BUS.post(downedAttack);
            helper.assertTrue(downedAttack.isCanceled(), "Downed player must not be able to attack");

            ItemEntity groundItem = new ItemEntity(level, civ1.getX(), civ1.getY(), civ1.getZ(), new ItemStack(ModItems.KEY.get()));
            ItemEntityPickupEvent.Pre pickupEvent = new ItemEntityPickupEvent.Pre(civ1, groundItem);
            NeoForge.EVENT_BUS.post(pickupEvent);
            helper.assertTrue(pickupEvent.canPickup() == TriState.FALSE, "Downed player must not pick up items");

            PlayerInteractEvent.RightClickItem useItemEvent = new PlayerInteractEvent.RightClickItem(civ1, InteractionHand.MAIN_HAND);
            NeoForge.EVENT_BUS.post(useItemEvent);
            helper.assertTrue(useItemEvent.isCanceled(), "Downed player must not use items");

            ItemTossEvent tossEvent = new ItemTossEvent(groundItem, civ1);
            NeoForge.EVENT_BUS.post(tossEvent);
            helper.assertTrue(tossEvent.isCanceled(), "Downed player must not toss items");

            ServerChatEvent chatEvent = new ServerChatEvent(civ1, "help", Component.literal("help"));
            NeoForge.EVENT_BUS.post(chatEvent);
            helper.assertTrue(chatEvent.isCanceled(), "Downed player must not send chat messages");

            // 3. Team-wipe win check: 1 of 2 civilians downed -> game stays ACTIVE; both downed -> KILLERS win immediately
            ModGameModes.MURDER.tickServerGameLoop(level, game);
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.ACTIVE,
                    "Game must remain ACTIVE while at least one civilian is still standing");

            GameFunctions.killPlayer(civ2, true, killer, GameConstants.DeathReasons.KNIFE);
            helper.assertTrue(GameFunctions.isPlayerDowned(civ2) && !civ2.isSpectator(), "civ2 should be downed");
            ModGameModes.MURDER.tickServerGameLoop(level, game);
            helper.assertTrue(game.getGameStatus() == GameState.GameStatus.STOPPING
                            && roundEnd.getWinStatus() == WinStatus.KILLERS,
                    "All civilians downed must immediately trigger KILLERS team-wipe victory");

            // 4. BodyBag executes a downed player immediately with zero corpse left behind
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            ItemStack bag = new ItemStack(ModItems.BODY_BAG.get());
            killer.setItemInHand(InteractionHand.MAIN_HAND, bag);
            InteractionResult bagResult = bag.getItem().interactLivingEntity(bag, killer, civ1, InteractionHand.MAIN_HAND);
            helper.assertTrue(bagResult == InteractionResult.SUCCESS, "BodyBag should succeed on downed player");
            helper.assertTrue(civ1.isSpectator(), "BodyBag must execute downed player to SPECTATOR");
            helper.assertTrue(killer.getMainHandItem().isEmpty(), "BodyBag must be consumed on use");
            helper.assertTrue(level.getEntities(ModEntities.PLAYER_BODY.get(), e -> e.getPlayerUuid().equals(civ1.getUUID())).isEmpty(),
                    "BodyBag execution must leave zero PlayerBodyEntity behind");

            helper.succeed();
        } finally {
            removeTestPlayers(level, players);
            resetWorldState(level);
        }
    }
}
