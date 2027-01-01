package com.mike5321.appletrain.game;

import com.mike5321.appletrain.network.ShoveEventS2CPayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerShoveState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Authoritative in-game shove mechanics:
 * <ul>
 *   <li>Active rounds only ({@link GameState.GameStatus#ACTIVE}) for standing, alive survival/adventure players</li>
 *   <li>2-second cooldown ({@link GameConstants#SHOVE_COOLDOWN_TICKS})</li>
 *   <li>Consumes 30% of max stamina ({@link GameConstants#SHOVE_STAMINA_COST_RATIO})</li>
 *   <li>Pushes the target ~1 block forward over 6 ticks with strict ledge/drop-off &amp; play-area guards
 *       so a shove can never knock a passenger off the train</li>
 * </ul>
 */
public final class ShoveSystem {
    /** Front-loaded deceleration weights summing to 1.00 across 6 ticks (~1 block total displacement). */
    private static final double[] SLIDE_WEIGHTS = {0.30, 0.25, 0.19, 0.13, 0.08, 0.05};
    private static final int MICRO_SUBSTEPS = 4;
    /** Maximum downward drop allowed under a shoved step (allows slabs/stairs <= 0.5m, blocks >= 1.0m ledges/void). */
    private static final double MAX_SAFE_DROP = 0.95;
    /** Leading-edge probe offset from player center (hitbox half-width is 0.30m -> stops right before any drop-off). */
    private static final double LEADING_PROBE_OFFSET = 0.33;
    private static final double PLAY_AREA_MARGIN = 0.15;

    public enum Result {
        SUCCESS,
        INVALID_STATE,
        INVALID_TARGET,
        ON_COOLDOWN,
        LOW_STAMINA
    }

    private ShoveSystem() {
    }

    public static boolean canShoveInGame(@Nullable Player actor) {
        if (actor == null || actor.isRemoved() || actor.isSleeping() || actor.isPassenger()) {
            return false;
        }
        if (!GameFunctions.isPlayerStandingAndAlive(actor) || TrainService.relaxed(actor)) {
            return false;
        }
        GameState game = actor.level().getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() != GameState.GameStatus.ACTIVE || game.getFade() > 0) {
            return false;
        }
        PlayerDownedState downed = actor.getData(ModAttachments.PLAYER_DOWNED);
        return !downed.isIncapacitated() && !downed.isRescuingSomeone() && !downed.isDraggingSomeone();
    }

    public static boolean canTargetBeShoved(@NotNull Player actor, @Nullable Player target, double maxRange) {
        if (target == null || target == actor || target.isRemoved() || target.level() != actor.level()) {
            return false;
        }
        if (!GameFunctions.isPlayerStandingAndAlive(target)
                || target.isSleeping()
                || target.isPassenger()
                || target.isInvisibleTo(actor)) {
            return false;
        }
        if (target.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()) {
            return false;
        }
        if (Math.abs(target.getY() - actor.getY()) > 1.35) {
            return false;
        }
        double distSq = actor.getEyePosition().distanceToSqr(target.getBoundingBox().getCenter());
        if (distSq > maxRange * maxRange) {
            return false;
        }
        Vec3 toTarget = new Vec3(target.getX() - actor.getX(), 0.0, target.getZ() - actor.getZ());
        double horizLenSq = toTarget.lengthSqr();
        if (horizLenSq > 0.09) {
            Vec3 lookHoriz = horizontalForward(actor);
            double dot = toTarget.normalize().dot(lookHoriz);
            if (dot < 0.25) {
                return false;
            }
        }
        return actor.hasLineOfSight(target);
    }

    public static boolean canContinueSlide(@Nullable Player target) {
        if (target == null || target.isRemoved() || target.isSleeping() || target.isPassenger()) {
            return false;
        }
        if (!GameFunctions.isPlayerStandingAndAlive(target)) {
            return false;
        }
        return !target.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated();
    }

    public static float getStaminaCostTicks(@NotNull Player actor) {
        if (actor instanceof PlayerStaminaAccess access) {
            return access.appletrain$getMaxStaminaTicks() * GameConstants.SHOVE_STAMINA_COST_RATIO;
        }
        return GameConstants.MAX_SPRINT_TICKS * GameConstants.SHOVE_STAMINA_COST_RATIO;
    }

    public static boolean hasEnoughStamina(@NotNull Player actor) {
        if (!(actor instanceof PlayerStaminaAccess access)) {
            return true;
        }
        return access.appletrain$getStaminaTicks() + 0.01f >= getStaminaCostTicks(actor);
    }

    /**
     * Server-authoritative shove execution. Validates round status, target reach/LOS,
     * 2-second cooldown, and 30% stamina cost, then launches the edge-safe slide and
     * broadcasts the synchronized animation/audio event to nearby players.
     */
    public static Result tryShove(@NotNull ServerPlayer actor, @Nullable ServerPlayer target) {
        if (!canShoveInGame(actor)) {
            return Result.INVALID_STATE;
        }
        // Small +0.35m server tolerance for network latency while keeping close-quarters feel
        if (!canTargetBeShoved(actor, target, GameConstants.SHOVE_RANGE + 0.35)) {
            return Result.INVALID_TARGET;
        }

        PlayerShoveState actorShove = actor.getData(ModAttachments.PLAYER_SHOVE);
        if (actorShove.isOnCooldown()) {
            float sec = Math.max(0.1f, actorShove.getCooldownTicks() / 20.0f);
            actor.displayClientMessage(
                    Component.translatable("appletrain.shove.cooldown", String.format("%.1f", sec)), true);
            return Result.ON_COOLDOWN;
        }

        if (!hasEnoughStamina(actor)) {
            actor.displayClientMessage(Component.translatable("appletrain.shove.low_stamina"), true);
            return Result.LOW_STAMINA;
        }

        // Deduct 30% max stamina cleanly via PlayerStaminaAccess
        float newStaminaTicks = GameConstants.MAX_SPRINT_TICKS;
        if (actor instanceof PlayerStaminaAccess access) {
            float cost = getStaminaCostTicks(actor);
            newStaminaTicks = Math.max(0.0f, access.appletrain$getStaminaTicks() - cost);
            access.appletrain$setStaminaTicks(newStaminaTicks);
            if (access.appletrain$isSprintExhausted() && actor.isSprinting()) {
                actor.setSprinting(false);
            }
        }

        Vec3 dir = computeShoveDirection(actor, target);
        float dirX = (float) dir.x;
        float dirZ = (float) dir.z;
        float pushYaw = (float) (Math.atan2(-dir.x, dir.z) * Mth.RAD_TO_DEG);

        AABB playArea = target.serverLevel().getData(ModAttachments.MAP_VARIABLES).getPlayArea();
        boolean enforcePlayArea = playArea.contains(target.position());

        actorShove.beginPush(pushYaw, GameConstants.SHOVE_COOLDOWN_TICKS);

        PlayerShoveState targetShove = target.getData(ModAttachments.PLAYER_SHOVE);
        targetShove.beginHit(dirX, dirZ, true, enforcePlayArea);

        // Zero any pre-existing upward/horizontal fling so push stays grounded and predictable
        target.setDeltaMovement(0.0, Math.min(target.getDeltaMovement().y, 0.0), 0.0);

        ShoveEventS2CPayload eventPayload = new ShoveEventS2CPayload(
                actor.getId(),
                target.getId(),
                dirX,
                dirZ,
                pushYaw,
                newStaminaTicks,
                GameConstants.SHOVE_COOLDOWN_TICKS,
                enforcePlayArea
        );
        broadcastShoveEvent(actor, target, eventPayload);
        return Result.SUCCESS;
    }

    private static void broadcastShoveEvent(
            @NotNull ServerPlayer actor,
            @NotNull ServerPlayer target,
            @NotNull ShoveEventS2CPayload payload) {
        Set<UUID> sent = new HashSet<>();
        sendIfSupported(actor, payload, sent);
        sendIfSupported(target, payload, sent);
        // Send to all players in the same dimension within 48 blocks (covers 3P animations + spatial audio)
        double maxDistSq = 48.0 * 48.0;
        for (ServerPlayer viewer : actor.serverLevel().players()) {
            if (sent.contains(viewer.getUUID())) {
                continue;
            }
            if (viewer.distanceToSqr(actor) <= maxDistSq || viewer.distanceToSqr(target) <= maxDistSq) {
                sendIfSupported(viewer, payload, sent);
            }
        }
    }

    private static void sendIfSupported(
            @NotNull ServerPlayer viewer,
            @NotNull ShoveEventS2CPayload payload,
            @NotNull Set<UUID> sent) {
        if (sent.add(viewer.getUUID())
                && viewer.connection != null
                && viewer.connection.hasChannel(ShoveEventS2CPayload.TYPE)) {
            PacketDistributor.sendToPlayer(viewer, payload);
        }
    }

    public static Vec3 computeShoveDirection(@NotNull Player actor, @NotNull Player target) {
        Vec3 look = horizontalForward(actor);
        Vec3 toTarget = new Vec3(target.getX() - actor.getX(), 0.0, target.getZ() - actor.getZ());
        if (toTarget.lengthSqr() > 0.01) {
            Vec3 blended = look.scale(0.75).add(toTarget.normalize().scale(0.25));
            if (blended.lengthSqr() > 1e-4) {
                return blended.normalize();
            }
        }
        return look;
    }

    private static Vec3 horizontalForward(@NotNull Player actor) {
        float yawRad = actor.getYRot() * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad)).normalize();
    }

    /**
     * Advances one tick of the 6-tick controlled shove slide using 4 micro-steps with strict
     * wall collision, play-area clamping, and leading-edge drop-off protection.
     *
     * @return {@code true} if the player moved along the safe floor; {@code false} if stopped by a wall or ledge.
     */
    public static boolean applySlideTick(
            @NotNull Player target,
            int stepIndex,
            float dirX,
            float dirZ,
            boolean enforcePlayArea) {
        if (stepIndex < 0 || stepIndex >= SLIDE_WEIGHTS.length) {
            return false;
        }
        Level level = target.level();
        AABB playArea = level.getData(ModAttachments.MAP_VARIABLES).getPlayArea();
        double tickDist = GameConstants.SHOVE_DISTANCE_BLOCKS * SLIDE_WEIGHTS[stepIndex];
        double subDist = tickDist / MICRO_SUBSTEPS;
        double stepX = dirX * subDist;
        double stepZ = dirZ * subDist;

        boolean movedAny = false;
        for (int i = 0; i < MICRO_SUBSTEPS; i++) {
            double mx = 0.0;
            double mz = 0.0;
            if (isSafeFloorStep(level, target, stepX, stepZ, enforcePlayArea, playArea)) {
                mx = stepX;
                mz = stepZ;
            } else if (Math.abs(stepX) > 1e-4 && isSafeFloorStep(level, target, stepX, 0.0, enforcePlayArea, playArea)) {
                mx = stepX;
            } else if (Math.abs(stepZ) > 1e-4 && isSafeFloorStep(level, target, 0.0, stepZ, enforcePlayArea, playArea)) {
                mz = stepZ;
            } else {
                // Reached an unsafe drop-off or train boundary — halt immediately with zero horizontal inertia.
                target.setDeltaMovement(0.0, Math.min(target.getDeltaMovement().y, 0.0), 0.0);
                break;
            }

            double prevX = target.getX();
            double prevZ = target.getZ();
            // Pure horizontal move (no upward hop over railings/fences)
            target.move(MoverType.SELF, new Vec3(mx, 0.0, mz));
            double actualMoved = Math.hypot(target.getX() - prevX, target.getZ() - prevZ);
            if (actualMoved > 1e-4) {
                movedAny = true;
            } else {
                // Hit a solid wall/door cleanly
                break;
            }
        }

        // Suppress leftover horizontal sliding velocity so displacement stays ~1 block and never coasts off an edge
        target.setDeltaMovement(0.0, Math.min(target.getDeltaMovement().y, 0.0), 0.0);

        if (movedAny && target instanceof ServerPlayer sp) {
            sp.hasImpulse = true;
            if (sp.connection != null) {
                sp.connection.resetPosition();
            }
            sp.serverLevel().getChunkSource().move(sp);
        }
        return movedAny;
    }

    /**
     * Checks whether shifting {@code target} horizontally by {@code (dx, dz)} remains strictly
     * inside the train play area and supported by solid ground under both center and leading edge
     * (within {@link #MAX_SAFE_DROP} blocks vertically). Prevents ever pushing a player off a train
     * roof, open doorway, balcony, or walkway edge.
     */
    static boolean isSafeFloorStep(
            @NotNull Level level,
            @NotNull Player target,
            double dx,
            double dz,
            boolean enforcePlayArea,
            @NotNull AABB playArea) {
        AABB cand = target.getBoundingBox().move(dx, 0.0, dz);
        if (enforcePlayArea) {
            if (cand.minX < playArea.minX + PLAY_AREA_MARGIN
                    || cand.maxX > playArea.maxX - PLAY_AREA_MARGIN
                    || cand.minZ < playArea.minZ + PLAY_AREA_MARGIN
                    || cand.maxZ > playArea.maxZ - PLAY_AREA_MARGIN
                    || cand.minY < playArea.minY + 0.5) {
                return false;
            }
        }

        double cx = (cand.minX + cand.maxX) * 0.5;
        double cz = (cand.minZ + cand.maxZ) * 0.5;
        double footY = cand.minY;

        // 1. Center foot column must have solid support within 0.95 blocks down
        AABB centerProbe = new AABB(cx - 0.14, footY - MAX_SAFE_DROP, cz - 0.14, cx + 0.14, footY + 0.02, cz + 0.14);
        if (level.noCollision(target, centerProbe)) {
            return false;
        }

        // 2. Leading-edge tight probe right beyond the front foot (0.33m ahead, half-width 0.03m)
        // Guarantees the victim's hitbox stops completely on solid floor before overhanging any drop >= 1 block.
        double stepLen = Math.hypot(dx, dz);
        if (stepLen > 1e-5) {
            double nx = dx / stepLen;
            double nz = dz / stepLen;
            double lx = cx + nx * LEADING_PROBE_OFFSET;
            double lz = cz + nz * LEADING_PROBE_OFFSET;
            AABB leadingProbe = new AABB(
                    lx - 0.03, footY - MAX_SAFE_DROP, lz - 0.03,
                    lx + 0.03, footY + 0.02, lz + 0.03
            );
            if (level.noCollision(target, leadingProbe)) {
                return false;
            }

            // 3. Also check left/right front corners (0.24m ahead, ±0.22m lateral) so diagonal ledges cannot be slipped off
            double px = -nz;
            double pz = nx;
            for (int side = -1; side <= 1; side += 2) {
                double sx = cx + nx * 0.24 + px * (side * 0.22);
                double sz = cz + nz * 0.24 + pz * (side * 0.22);
                AABB cornerProbe = new AABB(
                        sx - 0.03, footY - MAX_SAFE_DROP, sz - 0.03,
                        sx + 0.03, footY + 0.02, sz + 0.03
                );
                if (level.noCollision(target, cornerProbe)) {
                    return false;
                }
            }
        }
        return true;
    }
}
