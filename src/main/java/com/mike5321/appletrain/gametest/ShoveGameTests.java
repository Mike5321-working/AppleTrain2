package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.PlayerStaminaAccess;
import com.mike5321.appletrain.game.ShoveSystem;
import com.mike5321.appletrain.network.LuggagePayload;
import com.mike5321.appletrain.network.PoisonOverlayPayload;
import com.mike5321.appletrain.network.ShootMuzzleS2CPayload;
import com.mike5321.appletrain.network.ShoveEventS2CPayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerShoveState;
import com.mike5321.appletrain.state.sync.SyncPlayerStatePayload;
import com.mike5321.appletrain.state.sync.SyncServerConfigPayload;
import com.mike5321.appletrain.state.sync.SyncWorldStatePayload;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * End-to-end NeoForge GameTest verification suite for the in-game tap-F shove system:
 * active-round gating, ~1 block displacement, 2s cooldown, 30% stamina cost, and train-edge safety.
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShoveGameTests {
    private ShoveGameTests() {
    }

    private static ServerPlayer spawnTestPlayer(ServerLevel level, String name, Vec3 pos, GameType mode, float yaw) {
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
                LuggagePayload.TYPE.id(),
                ShoveEventS2CPayload.TYPE.id()
        ));
        player.setPos(pos.x, pos.y, pos.z);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(mode);
        player.teleportTo(level, pos.x, pos.y, pos.z, yaw, 0.0f);
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.yBodyRot = yaw;
        return player;
    }

    private static void removeTestPlayers(ServerLevel level, List<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            player.getData(ModAttachments.PLAYER_SHOVE).reset();
            player.getData(ModAttachments.PLAYER_DOWNED).reset();
            level.getServer().getPlayerList().remove(player);
        }
        players.clear();
    }

    @GameTest(template = "empty", batch = "shove_core")
    public static void shoveDistanceCooldownAndStamina(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        MapVariablesState mapVars = level.getData(ModAttachments.MAP_VARIABLES);
        AABB originalPlayArea = mapVars.getPlayArea();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        try {
            // Build a flat 5x7 stone corridor floor at relative y=2
            for (int x = 1; x <= 5; x++) {
                for (int z = 1; z <= 7; z++) {
                    helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
                    for (int y = 3; y <= 5; y++) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                    }
                }
            }

            BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
            mapVars.setPlayArea(new AABB(origin.getX(), origin.getY(), origin.getZ(),
                    origin.getX() + 12, origin.getY() + 12, origin.getZ() + 12));

            Vec3 pusherPos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 3, 2)));
            Vec3 targetPos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 3, 3))).add(0, 0, 0.25);

            // yaw = 0 faces +Z directly toward target
            ServerPlayer pusher = spawnTestPlayer(level, "ShovePusher", pusherPos, GameType.ADVENTURE, 0.0f);
            ServerPlayer target = spawnTestPlayer(level, "ShoveTarget", targetPos, GameType.ADVENTURE, 180.0f);
            players.addAll(List.of(pusher, target));

            // 1. Must not work outside an active round
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            helper.assertTrue(ShoveSystem.tryShove(pusher, target) == ShoveSystem.Result.INVALID_STATE,
                    "Shove must be blocked when no game round is ACTIVE");

            // 2. Activate round and verify full shove execution
            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(pusher, ModRoles.TRAVELER);
            game.addRole(target, ModRoles.TRAVELER);
            GameFunctions.resetPlayerStamina(pusher);
            GameFunctions.resetPlayerStamina(target);

            PlayerStaminaAccess stamina = (PlayerStaminaAccess) pusher;
            float maxStamina = stamina.appletrain$getMaxStaminaTicks();
            double startZ = target.getZ();
            double startY = target.getY();

            ShoveSystem.Result res = ShoveSystem.tryShove(pusher, target);
            helper.assertTrue(res == ShoveSystem.Result.SUCCESS, "Shove in active round should succeed, got " + res);

            PlayerShoveState pusherState = pusher.getData(ModAttachments.PLAYER_SHOVE);
            PlayerShoveState targetState = target.getData(ModAttachments.PLAYER_SHOVE);
            helper.assertTrue(pusherState.getCooldownTicks() == GameConstants.SHOVE_COOLDOWN_TICKS,
                    "Shove must start 40-tick (2s) cooldown, got " + pusherState.getCooldownTicks());
            helper.assertTrue(pusherState.isPushing(), "Pusher shove animation must start");
            helper.assertTrue(targetState.isHitStaggering(), "Target hit stagger animation must start");

            float expectedAfterCost = maxStamina * (1.0f - GameConstants.SHOVE_STAMINA_COST_RATIO);
            helper.assertTrue(Math.abs(stamina.appletrain$getStaminaTicks() - expectedAfterCost) < 0.25f,
                    "Shove must consume 30% max stamina (expected " + expectedAfterCost + ", got " + stamina.appletrain$getStaminaTicks() + ")");

            // 3. Immediate second shove must be rejected by 2s cooldown without losing extra stamina
            ShoveSystem.Result cdRes = ShoveSystem.tryShove(pusher, target);
            helper.assertTrue(cdRes == ShoveSystem.Result.ON_COOLDOWN,
                    "Second shove during 2s cooldown must return ON_COOLDOWN, got " + cdRes);
            helper.assertTrue(Math.abs(stamina.appletrain$getStaminaTicks() - expectedAfterCost) < 0.25f,
                    "Cooldown-blocked shove must not consume stamina");

            // 4. Advance the 6-tick controlled slide and verify ~1.0 block horizontal displacement with no upward hop
            for (int t = 0; t < GameConstants.SHOVE_SLIDE_TICKS; t++) {
                pusherState.serverTick();
                targetState.serverTick();
            }
            double pushedDist = target.getZ() - startZ;
            helper.assertTrue(pushedDist >= 0.90 && pushedDist <= 1.08,
                    "Shove should push target ~1.0 block forward, got " + pushedDist);
            helper.assertTrue(Math.abs(target.getY() - startY) < 0.05,
                    "Shove must keep target grounded without upward fling, got dY=" + (target.getY() - startY));

            // 5. Advance remaining 34 ticks so 40-tick cooldown expires completely
            for (int t = GameConstants.SHOVE_SLIDE_TICKS; t < GameConstants.SHOVE_COOLDOWN_TICKS; t++) {
                pusherState.serverTick();
                targetState.serverTick();
            }
            helper.assertFalse(pusherState.isOnCooldown(), "Cooldown must expire after 40 ticks (2 seconds)");

            // 6. Move pusher back within range and test low-stamina (< 30%) rejection
            pusher.teleportTo(level, target.getX(), target.getY(), target.getZ() - 1.3, 0.0f, 0.0f);
            stamina.appletrain$setStaminaTicks(maxStamina * 0.25f);
            helper.assertTrue(ShoveSystem.tryShove(pusher, target) == ShoveSystem.Result.LOW_STAMINA,
                    "Shove with < 30% stamina must return LOW_STAMINA");

            // 7. At 40% stamina, shove succeeds and drains to 10% (entering 20% exhaustion penalty zone)
            stamina.appletrain$setStaminaTicks(maxStamina * 0.40f);
            helper.assertTrue(ShoveSystem.tryShove(pusher, target) == ShoveSystem.Result.SUCCESS,
                    "Shove with 40% stamina after cooldown should succeed");
            helper.assertTrue(GameFunctions.isPlayerInExhaustionPenaltyZone(pusher),
                    "Draining from 40% to 10% stamina must engage the 20% exhaustion penalty zone");

            helper.succeed();
        } finally {
            game.clearRoleMap();
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            mapVars.setPlayArea(originalPlayArea);
            removeTestPlayers(level, players);
        }
    }

    @GameTest(template = "empty", batch = "shove_edge_safety")
    public static void shoveNeverPushesOffTrainEdge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> players = new ArrayList<>();
        MapVariablesState mapVars = level.getData(ModAttachments.MAP_VARIABLES);
        AABB originalPlayArea = mapVars.getPlayArea();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        try {
            // Build an elevated train platform ending sharply at relative z=3 (y=5),
            // with an open 4-block drop at z=4..7 simulating an open train doorway / roof edge.
            for (int x = 1; x <= 5; x++) {
                for (int z = 1; z <= 7; z++) {
                    for (int y = 2; y <= 8; y++) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                    }
                    if (z <= 3) {
                        helper.setBlock(new BlockPos(x, 5, z), Blocks.STONE);
                    }
                }
            }

            BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
            mapVars.setPlayArea(new AABB(origin.getX(), origin.getY() + 3, origin.getZ(),
                    origin.getX() + 12, origin.getY() + 12, origin.getZ() + 12));

            double edgeWorldZ = helper.absolutePos(new BlockPos(3, 6, 4)).getZ(); // solid floor ends at this Z
            double floorTopY = helper.absolutePos(new BlockPos(3, 6, 3)).getY();
            Vec3 pusherPos = new Vec3(helper.absolutePos(new BlockPos(3, 6, 2)).getX() + 0.5, floorTopY, edgeWorldZ - 1.75);
            Vec3 targetPos = new Vec3(helper.absolutePos(new BlockPos(3, 6, 3)).getX() + 0.5, floorTopY, edgeWorldZ - 0.55);

            ServerPlayer pusher = spawnTestPlayer(level, "EdgePusher", pusherPos, GameType.ADVENTURE, 0.0f);
            ServerPlayer target = spawnTestPlayer(level, "EdgeTarget", targetPos, GameType.ADVENTURE, 180.0f);
            players.addAll(List.of(pusher, target));

            game.setGameStatus(GameState.GameStatus.ACTIVE);
            game.addRole(pusher, ModRoles.TRAVELER);
            game.addRole(target, ModRoles.TRAVELER);
            GameFunctions.resetPlayerStamina(pusher);

            ShoveSystem.Result res = ShoveSystem.tryShove(pusher, target);
            helper.assertTrue(res == ShoveSystem.Result.SUCCESS, "Edge shove should trigger, got " + res);

            PlayerShoveState pusherState = pusher.getData(ModAttachments.PLAYER_SHOVE);
            PlayerShoveState targetState = target.getData(ModAttachments.PLAYER_SHOVE);
            for (int t = 0; t < 10; t++) {
                pusherState.serverTick();
                targetState.serverTick();
            }

            // Target must stop cleanly on the solid platform BEFORE the drop-off at edgeWorldZ
            helper.assertTrue(target.getZ() <= edgeWorldZ - 0.25,
                    "Target must stop safely before the train ledge (z=" + target.getZ() + ", edge=" + edgeWorldZ + ")");
            helper.assertTrue(target.getY() >= floorTopY - 0.05,
                    "Target must never fall off the platform edge (y=" + target.getY() + ", floor=" + floorTopY + ")");
            helper.assertTrue(target.getDeltaMovement().horizontalDistance() <= 1e-4,
                    "Target must have zero residual horizontal drift at the ledge");

            helper.succeed();
        } finally {
            game.clearRoleMap();
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            mapVars.setPlayArea(originalPlayArea);
            removeTestPlayers(level, players);
        }
    }
}
