package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Synced player state machine for downed / near-death collapse, auto-gasping,
 * crawling, dragging (ankle/collar), F-hold rescuing (barehanded 5s / medkit 2s),
 * rising transition, and post-revive brief weakness.
 */
public class PlayerDownedState implements INBTSerializable<CompoundTag> {
    public enum Phase {
        NONE(0),
        DOWNED(1),
        RISING(2),
        WEAK(3);

        private final int id;

        Phase(int id) {
            this.id = id;
        }

        public int id() {
            return this.id;
        }

        public static Phase byId(int id) {
            return switch (id) {
                case 1 -> DOWNED;
                case 2 -> RISING;
                case 3 -> WEAK;
                default -> NONE;
            };
        }
    }

    public static final double RESCUE_MAX_DIST = 3.0;
    public static final double DRAG_MAX_DIST = 3.6;
    public static final double RESCUE_MAX_MOVE_DIST = 0.55;

    private final Player player;

    // Victim state (synced publicly except lastAttacker)
    private volatile Phase phase = Phase.NONE;
    private int downedTicks = 0;
    private int bleedTicksRemaining = GameConstants.DOWNED_BLEEDOUT_TICKS;
    private int riseTicks = 0;
    private int weaknessTicks = 0;
    private float fallYaw = 0f;
    private double fallOriginX = 0.0;
    private double fallOriginY = 0.0;
    private double fallOriginZ = 0.0;
    private ResourceLocation downReason = GameConstants.DeathReasons.GENERIC;
    private @Nullable UUID lastAttacker; // Server-only: never sent over the wire!

    // Rescue state on victim
    private @Nullable UUID rescuerUuid;
    private int rescueProgressTicks = 0;
    private int rescueTargetTicks = GameConstants.RESCUE_NORMAL_TICKS;
    private boolean rescueUsingMedkit = false;

    // Drag state on victim
    private @Nullable UUID draggerUuid;
    private boolean dragCollarGrip = false;
    private int dragTicks = 0;
    private int dragDropTicks = 0;
    private float dragDistance = 0f;

    // Automatic breathing pulse counter (incremented server-side every ~4s once prone)
    private int gaspCounter = 0;
    private int gaspTicksSinceLast = 0;

    // Actor state (when THIS player is rescuing or dragging another player)
    private @Nullable UUID rescuingTargetUuid;
    private boolean actorUsingMedkit = false;
    private double rescueAnchorX = 0.0;
    private double rescueAnchorY = 0.0;
    private double rescueAnchorZ = 0.0;

    private @Nullable UUID draggingTargetUuid;
    private boolean actorDragCollar = false;
    private int actorDragTicks = 0;
    private float actorDragDistance = 0f;

    // Client-side interpolation / ephemeral feedback (not persisted)
    public float clientGaspBoost = 0f;
    public float clientDragSpeed = 0f;
    public int clientPrevGaspCounter = 0;
    public Phase clientPrevPhase = Phase.NONE;
    public boolean clientWasBeingDragged = false;
    public boolean clientWasBeingRescued = false;
    public double clientPrevX = 0.0;
    public double clientPrevZ = 0.0;
    public boolean clientPosInit = false;

    // Victim smooth V8 transition envelopes (prev + curr for crisp partialTick interpolation)
    public float clientPrevDragLift = 0f;
    public float clientDragLift = 0f;
    public float clientPrevDragPhase = 0f;
    public float clientDragPhase = 0f;
    public boolean clientLastDragCollar = false;
    public int clientRescueKneelTicks = 0;
    public float clientPrevRescueYawOffset = 0f;
    public float clientRescueYawOffset = 0f;
    public float clientPrevRescuePitchOffset = 0f;
    public float clientRescuePitchOffset = 0f;
    public float clientPrevRescueRollScale = 1.0f;
    public float clientRescueRollScale = 1.0f;
    public float clientRiseStartYawOffset = 0f;
    public float clientRiseStartPitchOffset = -18.0f;
    public float clientRiseStartRoll = 6.0f;
    public float clientWeakElapsedTicks = 0f;

    // Actor (Dragger / Rescuer) smooth V8 transition envelopes (zero 1-frame snaps!)
    public float clientPrevActorDragCrouch = 0f;
    public float clientActorDragCrouch = 0f;
    public float clientPrevActorDragLean = 0f;
    public float clientActorDragLean = 0f;
    public float clientPrevActorDragGripLock = 0f;
    public float clientActorDragGripLock = 0f;
    public float clientPrevActorDragLift = 0f;
    public float clientActorDragLift = 0f;
    public float clientPrevActorDragStepPhase = 0f;
    public float clientActorDragStepPhase = 0f;
    public @Nullable UUID clientActorLastDragTargetUuid = null;
    public boolean clientActorLastDragCollar = false;
    public int clientActorDragReleaseTicks = 0;
    public float clientActorDragStartCrouch = 0f;
    public float clientActorDragStartLean = 0f;
    public float clientActorDragStartGrip = 0f;
    public float clientActorDragStartLift = 0f;

    public int clientActorRescueTicks = 0;
    public float clientPrevActorRescueKneel = 0f;
    public float clientActorRescueKneel = 0f;
    public float clientPrevActorRescueContact = 0f;
    public float clientActorRescueContact = 0f;
    public @Nullable UUID clientActorLastRescueTargetUuid = null;
    public boolean clientActorLastRescueMedkit = false;
    public int clientActorRescueLiftTicks = 0;
    public int clientActorRescueLiftMax = 0;
    public boolean clientActorRescueSuccess = false;
    public float clientActorRescueStartKneel = 0f;
    public float clientActorRescueStartContact = 0f;
    public boolean clientWasDraggingSomeone = false;
    public boolean clientWasRescuingSomeone = false;

    public PlayerDownedState(Player player) {
        this.player = player;
    }

    public float getClientDragLift(float pt) {
        return Mth.lerp(pt, this.clientPrevDragLift, this.clientDragLift);
    }

    public float getClientDragCycles(float pt) {
        return Mth.lerp(pt, this.clientPrevDragPhase, this.clientDragPhase);
    }

    public float getClientRescueYawOffset(float pt) {
        return Mth.lerp(pt, this.clientPrevRescueYawOffset, this.clientRescueYawOffset);
    }

    public float getClientRescuePitchOffset(float pt) {
        return Mth.lerp(pt, this.clientPrevRescuePitchOffset, this.clientRescuePitchOffset);
    }

    public float getClientRescueRollScale(float pt) {
        return Mth.lerp(pt, this.clientPrevRescueRollScale, this.clientRescueRollScale);
    }

    public float getActorDragCrouch(float pt) {
        return Mth.lerp(pt, this.clientPrevActorDragCrouch, this.clientActorDragCrouch);
    }

    public float getActorDragLean(float pt) {
        return Mth.lerp(pt, this.clientPrevActorDragLean, this.clientActorDragLean);
    }

    public float getActorDragGripLock(float pt) {
        return Mth.lerp(pt, this.clientPrevActorDragGripLock, this.clientActorDragGripLock);
    }

    public float getActorDragLift(float pt) {
        return Mth.lerp(pt, this.clientPrevActorDragLift, this.clientActorDragLift);
    }

    public float getActorDragStepPhase(float pt) {
        return Mth.lerp(pt, this.clientPrevActorDragStepPhase, this.clientActorDragStepPhase);
    }

    public float getActorRescueKneel(float pt) {
        return Mth.lerp(pt, this.clientPrevActorRescueKneel, this.clientActorRescueKneel);
    }

    public float getActorRescueContact(float pt) {
        return Mth.lerp(pt, this.clientPrevActorRescueContact, this.clientActorRescueContact);
    }

    public boolean isActorInDragVisual() {
        return this.draggingTargetUuid != null || this.clientActorDragCrouch > 0.005f || this.clientActorDragGripLock > 0.005f;
    }

    public boolean isActorInRescueVisual() {
        return this.rescuingTargetUuid != null || this.clientActorRescueKneel > 0.005f || this.clientActorRescueContact > 0.005f;
    }

    public boolean isActorLiftingUp() {
        return this.rescuingTargetUuid == null && this.clientActorRescueSuccess && this.clientActorRescueLiftTicks < this.clientActorRescueLiftMax;
    }

    public @Nullable UUID getActorVisualDragTargetUuid() {
        return this.draggingTargetUuid != null ? this.draggingTargetUuid : this.clientActorLastDragTargetUuid;
    }

    public boolean isActorVisualDragCollar() {
        return this.draggingTargetUuid != null ? this.actorDragCollar : this.clientActorLastDragCollar;
    }

    public @Nullable UUID getActorVisualRescueTargetUuid() {
        return this.rescuingTargetUuid != null ? this.rescuingTargetUuid : this.clientActorLastRescueTargetUuid;
    }

    public boolean isActorVisualRescueMedkit() {
        return this.rescuingTargetUuid != null ? this.actorUsingMedkit : this.clientActorLastRescueMedkit;
    }

    public Phase getPhase() {
        return this.phase;
    }

    public boolean isDowned() {
        return this.phase == Phase.DOWNED;
    }

    public boolean isRising() {
        return this.phase == Phase.RISING;
    }

    public boolean isWeak() {
        return this.phase == Phase.WEAK;
    }

    public boolean isIncapacitated() {
        return this.phase == Phase.DOWNED || this.phase == Phase.RISING;
    }

    public int getDownedTicks() {
        return this.downedTicks;
    }

    public int getBleedTicksRemaining() {
        return this.bleedTicksRemaining;
    }

    public float getBleedSecondsRemaining() {
        return Math.max(0f, this.bleedTicksRemaining / 20.0f);
    }

    public float getBleedProgress() {
        return Mth.clamp(1.0f - (float) this.bleedTicksRemaining / (float) GameConstants.DOWNED_BLEEDOUT_TICKS, 0f, 1f);
    }

    public int getRiseTicks() {
        return this.riseTicks;
    }

    public float getRiseProgress(float partialTick) {
        if (this.phase != Phase.RISING) {
            return this.phase == Phase.DOWNED ? 0f : 1f;
        }
        return Mth.clamp((this.riseTicks + partialTick) / (float) GameConstants.RESCUE_RISE_TICKS, 0f, 1f);
    }

    public int getWeaknessTicks() {
        return this.weaknessTicks;
    }

    public float getFallProgress(float partialTick) {
        if (this.phase != Phase.DOWNED) {
            return 1f;
        }
        return Mth.clamp((this.downedTicks + partialTick) / (float) GameConstants.DOWNED_FALL_TICKS, 0f, 1f);
    }

    public boolean isProne() {
        return this.phase == Phase.DOWNED && this.downedTicks >= GameConstants.DOWNED_FALL_TICKS - 3;
    }

    public boolean canCrawl() {
        return this.phase == Phase.DOWNED
                && this.downedTicks >= GameConstants.DOWNED_FALL_TICKS
                && this.draggerUuid == null
                && this.rescuerUuid == null;
    }

    public float getFallYaw() {
        return this.fallYaw;
    }

    public void setFallYaw(float yaw) {
        this.fallYaw = yaw;
    }

    public Vec3 getFallOrigin() {
        return new Vec3(this.fallOriginX, this.fallOriginY, this.fallOriginZ);
    }

    public ResourceLocation getDownReason() {
        return this.downReason;
    }

    public @Nullable UUID getLastAttacker() {
        return this.lastAttacker;
    }

    public @Nullable UUID getRescuerUuid() {
        return this.rescuerUuid;
    }

    public boolean isBeingRescued() {
        return this.phase == Phase.DOWNED && this.rescuerUuid != null;
    }

    public int getRescueProgressTicks() {
        return this.rescueProgressTicks;
    }

    public int getRescueTargetTicks() {
        return Math.max(1, this.rescueTargetTicks);
    }

    public float getRescueProgress(float partialTick) {
        if (!isBeingRescued()) {
            return this.phase == Phase.RISING || this.phase == Phase.WEAK ? 1f : 0f;
        }
        return Mth.clamp((this.rescueProgressTicks + partialTick) / (float) getRescueTargetTicks(), 0f, 1f);
    }

    public boolean isRescueUsingMedkit() {
        return this.rescueUsingMedkit;
    }

    public @Nullable UUID getDraggerUuid() {
        return this.draggerUuid;
    }

    public boolean isBeingDragged() {
        return this.phase == Phase.DOWNED && this.draggerUuid != null;
    }

    public boolean isDragCollarGrip() {
        return this.dragCollarGrip;
    }

    public int getDragTicks() {
        return this.dragTicks;
    }

    public int getDragDropTicks() {
        return this.dragDropTicks;
    }

    public float getDragDistance() {
        return this.dragDistance;
    }

    public int getGaspCounter() {
        return this.gaspCounter;
    }

    public @Nullable UUID getRescuingTargetUuid() {
        return this.rescuingTargetUuid;
    }

    public boolean isRescuingSomeone() {
        return this.rescuingTargetUuid != null;
    }

    public boolean isActorUsingMedkit() {
        return this.actorUsingMedkit;
    }

    public @Nullable UUID getDraggingTargetUuid() {
        return this.draggingTargetUuid;
    }

    public boolean isDraggingSomeone() {
        return this.draggingTargetUuid != null;
    }

    public boolean isActorDragCollar() {
        return this.actorDragCollar;
    }

    public int getActorDragTicks() {
        return this.actorDragTicks;
    }

    public float getActorDragDistance() {
        return this.actorDragDistance;
    }

    public void sync() {
        if (!this.player.level().isClientSide) {
            StateSyncManager.syncPlayerState(this.player, PlayerStateKind.DOWNED);
        }
    }

    /**
     * Enters the downed state after a fatal hit.
     */
    public void enterDowned(@Nullable Player attacker, @NotNull ResourceLocation reason) {
        releaseAllInteractions();

        this.phase = Phase.DOWNED;
        this.downedTicks = 0;
        this.bleedTicksRemaining = GameConstants.DOWNED_BLEEDOUT_TICKS;
        this.riseTicks = 0;
        this.weaknessTicks = 0;
        this.fallYaw = this.player.getYRot();
        this.fallOriginX = this.player.getX();
        this.fallOriginY = this.player.getY();
        this.fallOriginZ = this.player.getZ();
        this.downReason = reason;
        this.lastAttacker = attacker != null ? attacker.getUUID() : null;
        this.rescuerUuid = null;
        this.rescueProgressTicks = 0;
        this.rescueTargetTicks = GameConstants.RESCUE_NORMAL_TICKS;
        this.rescueUsingMedkit = false;
        this.draggerUuid = null;
        this.dragCollarGrip = false;
        this.dragTicks = 0;
        this.dragDropTicks = 0;
        this.dragDistance = 0f;
        this.gaspCounter = 0;
        this.gaspTicksSinceLast = 0;

        this.player.setSprinting(false);
        this.player.setDeltaMovement(Vec3.ZERO);
        this.player.refreshDimensions();
        if (this.player.level() instanceof ServerLevel serverLevel) {
            serverLevel.broadcastDamageEvent(this.player, this.player.damageSources().generic());
        }
        this.sync();
    }

    public void reset() {
        boolean hadState = this.phase != Phase.NONE
                || this.rescuerUuid != null
                || this.draggerUuid != null
                || this.rescuingTargetUuid != null
                || this.draggingTargetUuid != null;
        releaseAllInteractions();

        this.phase = Phase.NONE;
        this.downedTicks = 0;
        this.bleedTicksRemaining = GameConstants.DOWNED_BLEEDOUT_TICKS;
        this.riseTicks = 0;
        this.weaknessTicks = 0;
        this.fallYaw = 0f;
        this.fallOriginX = 0.0;
        this.fallOriginY = 0.0;
        this.fallOriginZ = 0.0;
        this.downReason = GameConstants.DeathReasons.GENERIC;
        this.lastAttacker = null;
        this.rescuerUuid = null;
        this.rescueProgressTicks = 0;
        this.rescueTargetTicks = GameConstants.RESCUE_NORMAL_TICKS;
        this.rescueUsingMedkit = false;
        this.draggerUuid = null;
        this.dragCollarGrip = false;
        this.dragTicks = 0;
        this.dragDropTicks = 0;
        this.dragDistance = 0f;
        this.gaspCounter = 0;
        this.gaspTicksSinceLast = 0;
        this.rescuingTargetUuid = null;
        this.actorUsingMedkit = false;
        this.draggingTargetUuid = null;
        this.actorDragCollar = false;
        this.actorDragTicks = 0;
        this.actorDragDistance = 0f;

        if (hadState) {
            this.player.refreshDimensions();
            this.sync();
        }
    }

    /**
     * Cleanly terminates any rescue or drag session involving this player (either as victim or as actor).
     */
    public void releaseAllInteractions() {
        if (this.player.level().isClientSide) {
            return;
        }
        if (this.rescuerUuid != null) {
            Player rescuer = this.player.level().getPlayerByUUID(this.rescuerUuid);
            if (rescuer != null) {
                PlayerDownedState rs = rescuer.getData(ModAttachments.PLAYER_DOWNED);
                if (this.player.getUUID().equals(rs.rescuingTargetUuid)) {
                    rs.rescuingTargetUuid = null;
                    rs.actorUsingMedkit = false;
                    rs.sync();
                }
            }
            this.rescuerUuid = null;
            this.rescueProgressTicks = 0;
            this.rescueUsingMedkit = false;
        }
        if (this.draggerUuid != null) {
            Player dragger = this.player.level().getPlayerByUUID(this.draggerUuid);
            if (dragger != null) {
                PlayerDownedState ds = dragger.getData(ModAttachments.PLAYER_DOWNED);
                if (this.player.getUUID().equals(ds.draggingTargetUuid)) {
                    ds.draggingTargetUuid = null;
                    ds.actorDragCollar = false;
                    ds.actorDragTicks = 0;
                    ds.actorDragDistance = 0f;
                    ds.sync();
                }
            }
            this.draggerUuid = null;
            this.dragTicks = 0;
            this.dragDropTicks = 12;
        }
        if (this.rescuingTargetUuid != null) {
            Player target = this.player.level().getPlayerByUUID(this.rescuingTargetUuid);
            if (target != null) {
                PlayerDownedState ts = target.getData(ModAttachments.PLAYER_DOWNED);
                if (this.player.getUUID().equals(ts.rescuerUuid)) {
                    ts.rescuerUuid = null;
                    ts.rescueProgressTicks = 0;
                    ts.rescueUsingMedkit = false;
                    ts.sync();
                }
            }
            this.rescuingTargetUuid = null;
            this.actorUsingMedkit = false;
        }
        if (this.draggingTargetUuid != null) {
            Player target = this.player.level().getPlayerByUUID(this.draggingTargetUuid);
            if (target != null) {
                PlayerDownedState ts = target.getData(ModAttachments.PLAYER_DOWNED);
                if (this.player.getUUID().equals(ts.draggerUuid)) {
                    ts.draggerUuid = null;
                    ts.dragTicks = 0;
                    ts.dragDropTicks = 12;
                    ts.sync();
                }
            }
            this.draggingTargetUuid = null;
            this.actorDragCollar = false;
            this.actorDragTicks = 0;
            this.actorDragDistance = 0f;
        }
    }

    public static boolean hasMedkitInHands(@NotNull Player actor) {
        return actor.getMainHandItem().is(ModItems.MEDKIT.get()) || actor.getOffhandItem().is(ModItems.MEDKIT.get());
    }

    private static void consumeMedkit(@NotNull Player actor) {
        if (actor.isCreative()) {
            return;
        }
        ItemStack main = actor.getMainHandItem();
        if (main.is(ModItems.MEDKIT.get())) {
            main.shrink(1);
            actor.setItemInHand(InteractionHand.MAIN_HAND, main);
            return;
        }
        ItemStack off = actor.getOffhandItem();
        if (off.is(ModItems.MEDKIT.get())) {
            off.shrink(1);
            actor.setItemInHand(InteractionHand.OFF_HAND, off);
        }
    }

    /**
     * Server-side request by {@code rescuer} to start reviving {@code victim}.
     */
    public static boolean startRescue(@NotNull ServerPlayer rescuer, @NotNull ServerPlayer victim) {
        if (rescuer.equals(victim) || !GameFunctions.isPlayerStandingAndAlive(rescuer)) {
            return false;
        }
        PlayerDownedState rescuerState = rescuer.getData(ModAttachments.PLAYER_DOWNED);
        PlayerDownedState victimState = victim.getData(ModAttachments.PLAYER_DOWNED);
        if (!victimState.isDowned() || rescuerState.isIncapacitated()) {
            return false;
        }
        if (rescuer.distanceToSqr(victim) > RESCUE_MAX_DIST * RESCUE_MAX_DIST) {
            return false;
        }
        if (victimState.rescuerUuid != null && !victimState.rescuerUuid.equals(rescuer.getUUID())) {
            return false; // Already being rescued by someone else
        }
        if (rescuerState.isDraggingSomeone()) {
            stopDrag(rescuer);
        }
        if (victimState.draggerUuid != null) {
            Player oldDragger = victim.level().getPlayerByUUID(victimState.draggerUuid);
            if (oldDragger instanceof ServerPlayer sd) {
                stopDrag(sd);
            }
        }
        if (rescuer.getUUID().equals(victimState.rescuerUuid)) {
            return true;
        }

        boolean usingMedkit = hasMedkitInHands(rescuer);
        victimState.rescuerUuid = rescuer.getUUID();
        victimState.rescueProgressTicks = 0;
        victimState.rescueTargetTicks = usingMedkit ? GameConstants.RESCUE_MEDKIT_TICKS : GameConstants.RESCUE_NORMAL_TICKS;
        victimState.rescueUsingMedkit = usingMedkit;

        rescuerState.rescuingTargetUuid = victim.getUUID();
        rescuerState.actorUsingMedkit = usingMedkit;
        rescuerState.rescueAnchorX = rescuer.getX();
        rescuerState.rescueAnchorY = rescuer.getY();
        rescuerState.rescueAnchorZ = rescuer.getZ();

        victimState.sync();
        rescuerState.sync();
        return true;
    }

    public static void stopRescue(@NotNull ServerPlayer rescuer) {
        PlayerDownedState rs = rescuer.getData(ModAttachments.PLAYER_DOWNED);
        if (rs.rescuingTargetUuid == null) {
            return;
        }
        Player target = rescuer.level().getPlayerByUUID(rs.rescuingTargetUuid);
        if (target != null) {
            PlayerDownedState ts = target.getData(ModAttachments.PLAYER_DOWNED);
            if (rescuer.getUUID().equals(ts.rescuerUuid)) {
                ts.rescuerUuid = null;
                ts.rescueProgressTicks = 0;
                ts.rescueUsingMedkit = false;
                ts.sync();
            }
        }
        rs.rescuingTargetUuid = null;
        rs.actorUsingMedkit = false;
        rs.sync();
    }

    /**
     * Server-side request by {@code dragger} to start/toggle dragging {@code victim}.
     */
    public static boolean toggleDrag(@NotNull ServerPlayer dragger, @NotNull ServerPlayer victim) {
        PlayerDownedState draggerState = dragger.getData(ModAttachments.PLAYER_DOWNED);
        if (draggerState.draggingTargetUuid != null) {
            boolean wasSame = draggerState.draggingTargetUuid.equals(victim.getUUID());
            stopDrag(dragger);
            if (wasSame) {
                return false;
            }
        }
        return startDrag(dragger, victim);
    }

    public static boolean startDrag(@NotNull ServerPlayer dragger, @NotNull ServerPlayer victim) {
        if (dragger.equals(victim) || !GameFunctions.isPlayerStandingAndAlive(dragger)) {
            return false;
        }
        PlayerDownedState draggerState = dragger.getData(ModAttachments.PLAYER_DOWNED);
        PlayerDownedState victimState = victim.getData(ModAttachments.PLAYER_DOWNED);
        if (!victimState.isDowned() || draggerState.isIncapacitated()) {
            return false;
        }
        if (dragger.distanceToSqr(victim) > DRAG_MAX_DIST * DRAG_MAX_DIST) {
            return false;
        }
        if (victimState.isBeingRescued()) {
            return false;
        }
        if (victimState.draggerUuid != null && !victimState.draggerUuid.equals(dragger.getUUID())) {
            return false;
        }
        if (draggerState.isRescuingSomeone()) {
            stopRescue(dragger);
        }

        // Auto-select grip based on which end of the prone victim the dragger approached:
        // Victim's forward look direction (fallYaw) points toward head/shoulders; opposite points toward feet/boots.
        float yawRad = victimState.fallYaw * Mth.DEG_TO_RAD;
        double fwdX = -Mth.sin(yawRad);
        double fwdZ = Mth.cos(yawRad);
        double toDraggerX = dragger.getX() - victim.getX();
        double toDraggerZ = dragger.getZ() - victim.getZ();
        boolean collarGrip = (toDraggerX * fwdX + toDraggerZ * fwdZ) >= 0.0;

        victimState.draggerUuid = dragger.getUUID();
        victimState.dragCollarGrip = collarGrip;
        victimState.dragTicks = 0;
        victimState.dragDropTicks = 0;

        draggerState.draggingTargetUuid = victim.getUUID();
        draggerState.actorDragCollar = collarGrip;
        draggerState.actorDragTicks = 0;
        draggerState.actorDragDistance = 0f;
        dragger.setSprinting(false);

        victimState.sync();
        draggerState.sync();
        return true;
    }

    public static void stopDrag(@NotNull ServerPlayer dragger) {
        PlayerDownedState ds = dragger.getData(ModAttachments.PLAYER_DOWNED);
        if (ds.draggingTargetUuid == null) {
            return;
        }
        Player target = dragger.level().getPlayerByUUID(ds.draggingTargetUuid);
        if (target != null) {
            PlayerDownedState ts = target.getData(ModAttachments.PLAYER_DOWNED);
            if (dragger.getUUID().equals(ts.draggerUuid)) {
                ts.draggerUuid = null;
                ts.dragTicks = 0;
                ts.dragDropTicks = 12;
                ts.sync();
            }
        }
        ds.draggingTargetUuid = null;
        ds.actorDragCollar = false;
        ds.actorDragTicks = 0;
        ds.actorDragDistance = 0f;
        ds.sync();
    }

    public void serverTick() {
        if (!(this.player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        // Validate actor-side rescue / drag links
        if (this.rescuingTargetUuid != null) {
            tickAsRescuer(serverPlayer);
        }
        if (this.draggingTargetUuid != null) {
            tickAsDragger(serverPlayer);
        }

        // Victim-side state machine
        switch (this.phase) {
            case NONE -> {
                if (this.dragDropTicks > 0) {
                    this.dragDropTicks--;
                }
            }
            case DOWNED -> tickDownedServer(serverPlayer);
            case RISING -> {
                this.riseTicks++;
                this.player.setSprinting(false);
                if (this.riseTicks >= GameConstants.RESCUE_RISE_TICKS) {
                    this.phase = Phase.WEAK;
                    this.weaknessTicks = GameConstants.RESCUE_WEAKNESS_TICKS;
                    this.riseTicks = 0;
                    this.player.refreshDimensions();
                    this.sync();
                }
            }
            case WEAK -> {
                this.player.setSprinting(false);
                this.weaknessTicks--;
                if (this.weaknessTicks <= 0) {
                    this.phase = Phase.NONE;
                    this.weaknessTicks = 0;
                    this.sync();
                }
            }
        }
    }

    private void tickDownedServer(ServerPlayer victim) {
        if (!GameFunctions.isPlayerAliveAndSurvival(victim)) {
            reset();
            return;
        }

        this.downedTicks++;
        if (this.dragDropTicks > 0) {
            this.dragDropTicks--;
        }
        victim.setSprinting(false);

        // Keep horizontal facing synced gently when crawling
        if (canCrawl() && victim.getDeltaMovement().horizontalDistanceSqr() > 1.0e-5) {
            this.fallYaw = Mth.rotLerp(0.15f, this.fallYaw, victim.getYRot());
        }

        // Validate rescuer link if present
        boolean activeRescue = false;
        if (this.rescuerUuid != null) {
            Player r = victim.level().getPlayerByUUID(this.rescuerUuid);
            if (r instanceof ServerPlayer rescuer
                    && GameFunctions.isPlayerStandingAndAlive(rescuer)
                    && victim.getUUID().equals(rescuer.getData(ModAttachments.PLAYER_DOWNED).rescuingTargetUuid)) {
                activeRescue = true;
            } else {
                this.rescuerUuid = null;
                this.rescueProgressTicks = 0;
                this.rescueUsingMedkit = false;
                this.sync();
            }
        }

        // Validate dragger link if present
        if (this.draggerUuid != null) {
            Player d = victim.level().getPlayerByUUID(this.draggerUuid);
            if (!(d instanceof ServerPlayer dragger)
                    || !GameFunctions.isPlayerStandingAndAlive(dragger)
                    || !victim.getUUID().equals(dragger.getData(ModAttachments.PLAYER_DOWNED).draggingTargetUuid)) {
                this.draggerUuid = null;
                this.dragTicks = 0;
                this.dragDropTicks = 12;
                this.sync();
            }
        }

        // Automatic subtle breathing pulse (first gasp ~1.45s after landing, then every ~4.0s)
        if (this.downedTicks >= GameConstants.DOWNED_FALL_TICKS + 29) {
            this.gaspTicksSinceLast++;
            if (this.gaspCounter == 0 || this.gaspTicksSinceLast >= GameConstants.DOWNED_GASP_INTERVAL_TICKS) {
                this.gaspCounter++;
                this.gaspTicksSinceLast = 0;
                this.sync();
            }
        }

        // Bleedout timer (pauses while actively being rescued so teammate doesn't lose victim mid-bandage)
        if (!activeRescue) {
            this.bleedTicksRemaining--;
            if (this.bleedTicksRemaining <= 0) {
                Player killer = this.lastAttacker != null ? victim.level().getPlayerByUUID(this.lastAttacker) : null;
                ResourceLocation reason = this.downReason != null ? this.downReason : GameConstants.DeathReasons.GENERIC;
                GameFunctions.finishKillPlayer(victim, true, killer, reason);
                return;
            }
        }

        // Periodic sync every 5 ticks so bleedout/rescue/drag stays smooth across clients
        if (this.downedTicks % 5 == 0) {
            this.sync();
        }
    }

    private void tickAsRescuer(ServerPlayer rescuer) {
        if (!GameFunctions.isPlayerStandingAndAlive(rescuer)) {
            stopRescue(rescuer);
            return;
        }
        Player target = rescuer.level().getPlayerByUUID(this.rescuingTargetUuid);
        if (!(target instanceof ServerPlayer victim)) {
            stopRescue(rescuer);
            return;
        }
        PlayerDownedState victimState = victim.getData(ModAttachments.PLAYER_DOWNED);
        if (!victimState.isDowned() || !rescuer.getUUID().equals(victimState.rescuerUuid)) {
            stopRescue(rescuer);
            return;
        }

        // Cancel if rescuer moved away from anchor or out of range
        double movedSq = rescuer.distanceToSqr(this.rescueAnchorX, this.rescueAnchorY, this.rescueAnchorZ);
        if (movedSq > RESCUE_MAX_MOVE_DIST * RESCUE_MAX_MOVE_DIST
                || rescuer.distanceToSqr(victim) > RESCUE_MAX_DIST * RESCUE_MAX_DIST) {
            stopRescue(rescuer);
            return;
        }

        // If medkit was put away mid-rescue, switch target duration to normal 5s
        boolean hasMedkit = hasMedkitInHands(rescuer);
        if (this.actorUsingMedkit && !hasMedkit) {
            this.actorUsingMedkit = false;
            victimState.rescueUsingMedkit = false;
            victimState.rescueTargetTicks = GameConstants.RESCUE_NORMAL_TICKS;
            this.sync();
            victimState.sync();
        }

        victimState.rescueProgressTicks++;
        if (victimState.rescueProgressTicks >= victimState.rescueTargetTicks) {
            if (victimState.rescueUsingMedkit) {
                consumeMedkit(rescuer);
            }
            // Complete rescue -> smooth stand-up animation (RISING -> WEAK -> NONE)
            this.rescuingTargetUuid = null;
            this.actorUsingMedkit = false;

            victimState.rescuerUuid = null;
            victimState.rescueProgressTicks = 0;
            victimState.rescueUsingMedkit = false;
            victimState.draggerUuid = null;
            victimState.phase = Phase.RISING;
            victimState.riseTicks = 0;
            victimState.bleedTicksRemaining = GameConstants.DOWNED_BLEEDOUT_TICKS;
            victimState.lastAttacker = null;
            victim.refreshDimensions();

            victimState.sync();
            this.sync();
        } else if (victimState.rescueProgressTicks % 4 == 0) {
            victimState.sync();
        }
    }

    private void tickAsDragger(ServerPlayer dragger) {
        if (!GameFunctions.isPlayerStandingAndAlive(dragger)) {
            stopDrag(dragger);
            return;
        }
        Player target = dragger.level().getPlayerByUUID(this.draggingTargetUuid);
        if (!(target instanceof ServerPlayer victim)) {
            stopDrag(dragger);
            return;
        }
        PlayerDownedState victimState = victim.getData(ModAttachments.PLAYER_DOWNED);
        if (!victimState.isDowned() || !dragger.getUUID().equals(victimState.draggerUuid)) {
            stopDrag(dragger);
            return;
        }
        double distSq = dragger.distanceToSqr(victim);
        if (distSq > DRAG_MAX_DIST * DRAG_MAX_DIST || !dragger.level().equals(victim.level())) {
            stopDrag(dragger);
            return;
        }

        dragger.setSprinting(false);
        this.actorDragTicks++;
        victimState.dragTicks = this.actorDragTicks;

        // Wait ~0.4s (8 ticks = V8 reachEnd 0.38s) for reach/grab lock before pulling body smoothly along floor
        if (this.actorDragTicks >= 8) {
            Vec3 draggerPos = dragger.position();
            Vec3 victimPos = victim.position();
            Vec3 toVictim = victimPos.subtract(draggerPos);
            Vec3 horiz = new Vec3(toVictim.x, 0.0, toVictim.z);
            double horizLen = horiz.length();

            // Calibrated to V8 straight-arm reach: ankle boots sit at -0.82 along fallYaw; shoulders at +0.47
            double desiredSpacing = victimState.dragCollarGrip ? 1.14 : 1.32;
            Vec3 desiredDir;
            if (horizLen > 0.05) {
                desiredDir = horiz.scale(1.0 / horizLen);
            } else {
                float dYaw = dragger.getYRot() * Mth.DEG_TO_RAD;
                desiredDir = new Vec3(Mth.sin(dYaw), 0.0, -Mth.cos(dYaw));
            }

            Vec3 desiredPos = new Vec3(
                    draggerPos.x + desiredDir.x * desiredSpacing,
                    victimPos.y,
                    draggerPos.z + desiredDir.z * desiredSpacing
            );
            Vec3 delta = desiredPos.subtract(victimPos);
            double dy = Mth.clamp(draggerPos.y - victimPos.y, -0.35, 0.35);

            // Pull smoothly with block-collision safe movement
            double pullFactor = 0.42;
            Vec3 step = new Vec3(delta.x * pullFactor, dy * 0.35, delta.z * pullFactor);
            if (step.horizontalDistanceSqr() > 0.0001 || Math.abs(step.y) > 0.001) {
                double prevX = victim.getX();
                double prevZ = victim.getZ();
                victim.move(MoverType.SELF, step);
                victim.connection.teleport(victim.getX(), victim.getY(), victim.getZ(), victim.getYRot(), victim.getXRot());
                float moved = (float) Math.hypot(victim.getX() - prevX, victim.getZ() - prevZ);
                if (moved > 0.002f) {
                    victimState.dragDistance += moved;
                    this.actorDragDistance = victimState.dragDistance;

                    // Orient victim's prone body smoothly along drag axis
                    float dragAxisYaw = (float) (Math.atan2(-desiredDir.x, desiredDir.z) * Mth.RAD_TO_DEG);
                    float targetBodyYaw = victimState.dragCollarGrip ? (dragAxisYaw + 180f) : dragAxisYaw;
                    victimState.fallYaw = Mth.rotLerp(0.22f, victimState.fallYaw, targetBodyYaw);
                }
            }
        }

        if (this.actorDragTicks % 4 == 0) {
            victimState.sync();
            this.sync();
        }
    }

    public void clientTick() {
        // Snapshot previous-tick envelopes for silky partialTick interpolation
        this.clientPrevDragLift = this.clientDragLift;
        this.clientPrevDragPhase = this.clientDragPhase;
        this.clientPrevRescueYawOffset = this.clientRescueYawOffset;
        this.clientPrevRescuePitchOffset = this.clientRescuePitchOffset;
        this.clientPrevRescueRollScale = this.clientRescueRollScale;

        this.clientPrevActorDragCrouch = this.clientActorDragCrouch;
        this.clientPrevActorDragLean = this.clientActorDragLean;
        this.clientPrevActorDragGripLock = this.clientActorDragGripLock;
        this.clientPrevActorDragLift = this.clientActorDragLift;
        this.clientPrevActorDragStepPhase = this.clientActorDragStepPhase;

        this.clientPrevActorRescueKneel = this.clientActorRescueKneel;
        this.clientPrevActorRescueContact = this.clientActorRescueContact;

        // Decay visual gasp boost smoothly (V8: 0.55/s -> 0.0275/tick)
        this.clientGaspBoost = Math.max(0f, this.clientGaspBoost - 0.032f);

        // Estimate smooth horizontal velocity for drag cadence / dust / audio / 1P motion lines
        if (!this.clientPosInit) {
            this.clientPrevX = this.player.getX();
            this.clientPrevZ = this.player.getZ();
            this.clientPosInit = true;
        }
        double dx = this.player.getX() - this.clientPrevX;
        double dz = this.player.getZ() - this.clientPrevZ;
        this.clientPrevX = this.player.getX();
        this.clientPrevZ = this.player.getZ();
        float instSpeed = (float) Math.hypot(dx, dz) * 20.0f; // blocks/sec
        this.clientDragSpeed = Mth.lerp(0.28f, this.clientDragSpeed, isBeingDragged() ? instSpeed : 0f);

        // Advance client-side local counters smoothly between server sync ticks
        if (this.phase == Phase.DOWNED) {
            this.downedTicks++;
            if (!isBeingRescued() && this.bleedTicksRemaining > 0) {
                this.bleedTicksRemaining--;
            }
            if (isBeingRescued() && this.rescueProgressTicks < this.rescueTargetTicks) {
                this.rescueProgressTicks++;
            }
            if (isBeingDragged()) {
                this.dragTicks++;
                this.clientLastDragCollar = this.dragCollarGrip;
                float tDragSec = this.dragTicks / 20.0f;
                // Exact V8 dragLift: smoothstep(0.42, 0.78, t)
                float targetLift = smoothstep(0.42f, 0.78f, tDragSec);
                this.clientDragLift = Mth.lerp(0.45f, this.clientDragLift, targetLift);
                if (this.dragTicks >= 8 && this.clientDragSpeed > 0.10f) {
                    float rateNorm = Mth.clamp(this.clientDragSpeed / 1.45f, 0.50f, 1.35f);
                    this.clientDragPhase += (0.05f / 0.88f) * rateNorm;
                }
            } else {
                if (this.dragDropTicks > 0) {
                    this.dragDropTicks--;
                    float dr = 1.0f - (this.dragDropTicks / 12.0f);
                    this.clientDragLift = Mth.lerp(smoothstep(0f, 0.65f, dr), this.clientDragLift, 0f);
                } else {
                    this.clientDragLift = Mth.lerp(0.35f, this.clientDragLift, 0f);
                }
            }

            // V8 Victim 1P smooth head turn toward rescuer during kneel_in (0..0.55s) and treating (0..100%)
            if (isBeingRescued()) {
                this.clientRescueKneelTicks = Math.min(20, this.clientRescueKneelTicks + 1);
                float kneelK = smoothstep(0f, 1f, this.clientRescueKneelTicks / 11.0f);
                float relief = smoothstep(0f, 1f, getRescueProgress(0f));

                float desiredYawOff = 48.0f;
                if (this.rescuerUuid != null) {
                    Player rescuer = this.player.level().getPlayerByUUID(this.rescuerUuid);
                    if (rescuer != null) {
                        // Compute direction from victim's prone head/camera position (~0.62m forward of entity origin)
                        float fyRad = this.fallYaw * Mth.DEG_TO_RAD;
                        double headX = this.player.getX() - Mth.sin(fyRad) * 0.62;
                        double headZ = this.player.getZ() + Mth.cos(fyRad) * 0.62;
                        double rx = rescuer.getX() - headX;
                        double rz = rescuer.getZ() - headZ;
                        if (rx * rx + rz * rz > 0.01) {
                            float toRescuerYaw = (float) (Math.atan2(-rx, rz) * Mth.RAD_TO_DEG);
                            float rel = Mth.wrapDegrees(toRescuerYaw - this.fallYaw);
                            desiredYawOff = Mth.clamp(rel, -86.0f, 86.0f);
                        }
                    }
                }
                float targetYaw = Mth.lerp(relief, desiredYawOff * 0.65f * kneelK, desiredYawOff);
                float targetPitch = Mth.lerp(relief, Mth.lerp(kneelK, 0f, -10.0f), -22.5f);
                float targetRollScale = Mth.lerp(relief, Mth.lerp(kneelK, 1.0f, 0.70f), 0.32f);

                this.clientRescueYawOffset = Mth.lerp(0.28f, this.clientRescueYawOffset, targetYaw);
                this.clientRescuePitchOffset = Mth.lerp(0.28f, this.clientRescuePitchOffset, targetPitch);
                this.clientRescueRollScale = Mth.lerp(0.28f, this.clientRescueRollScale, targetRollScale);
            } else {
                this.clientRescueKneelTicks = 0;
                this.clientRescueYawOffset = Mth.lerp(0.22f, this.clientRescueYawOffset, 0f);
                this.clientRescuePitchOffset = Mth.lerp(0.22f, this.clientRescuePitchOffset, 0f);
                this.clientRescueRollScale = Mth.lerp(0.22f, this.clientRescueRollScale, 1.0f);
            }

            if (this.gaspCounter != this.clientPrevGaspCounter) {
                this.clientPrevGaspCounter = this.gaspCounter;
                this.clientGaspBoost = 0.65f;
            }
        } else if (this.phase == Phase.RISING) {
            this.riseTicks = Math.min(GameConstants.RESCUE_RISE_TICKS, this.riseTicks + 1);
            this.clientDragLift = 0f;
            this.clientRescueKneelTicks = 0;
        } else if (this.phase == Phase.WEAK) {
            this.weaknessTicks = Math.max(0, this.weaknessTicks - 1);
            this.clientWeakElapsedTicks += 1.0f;
            this.clientDragLift = 0f;
            this.clientRescueKneelTicks = 0;
            this.clientRescueYawOffset = 0f;
            this.clientRescuePitchOffset = 0f;
            this.clientRescueRollScale = 1.0f;
        } else {
            this.clientDragLift = 0f;
            this.clientRescueKneelTicks = 0;
            this.clientRescueYawOffset = 0f;
            this.clientRescuePitchOffset = 0f;
            this.clientRescueRollScale = 1.0f;
            this.clientWeakElapsedTicks = 0f;
        }

        // Actor-side smooth V8 DRAG transition envelopes (REACH -> HOIST -> DRAG -> DROP stand-out 0.65s)
        if (this.draggingTargetUuid != null) {
            this.actorDragTicks++;
            this.clientActorLastDragTargetUuid = this.draggingTargetUuid;
            this.clientActorLastDragCollar = this.actorDragCollar;
            this.clientActorDragReleaseTicks = 0;
            this.clientWasDraggingSomeone = true;

            float tSec = this.actorDragTicks / 20.0f;
            float crouchIn = smoothstep(0.0f, 0.38f, tSec);
            float grip = smoothstep(0.06f, 0.38f, tSec);
            float lift = smoothstep(0.42f, 0.78f, tSec);
            float crouch = Mth.clamp(Mth.lerp(crouchIn, 0.16f, 0.92f) - lift * 0.38f, 0f, 1f);
            float lean = Mth.clamp(Mth.lerp(crouchIn, 0.18f, 0.90f) - lift * 0.26f, 0f, 1f);

            this.clientActorDragCrouch = Mth.lerp(0.45f, this.clientActorDragCrouch, crouch);
            this.clientActorDragLean = Mth.lerp(0.45f, this.clientActorDragLean, lean);
            this.clientActorDragGripLock = Mth.lerp(0.50f, this.clientActorDragGripLock, grip);
            this.clientActorDragLift = Mth.lerp(0.45f, this.clientActorDragLift, lift);

            if (this.actorDragTicks >= 8 && instSpeed > 0.12f) {
                float rateNorm = Mth.clamp(instSpeed / 1.45f, 0.50f, 1.35f);
                this.clientActorDragStepPhase += (0.05f / 0.88f) * Mth.TWO_PI * rateNorm;
            }
        } else if (this.clientWasDraggingSomeone || this.clientActorDragCrouch > 0.002f || this.clientActorDragGripLock > 0.002f) {
            if (this.clientWasDraggingSomeone) {
                this.clientWasDraggingSomeone = false;
                this.clientActorDragReleaseTicks = 0;
                this.clientActorDragStartCrouch = this.clientActorDragCrouch;
                this.clientActorDragStartLean = this.clientActorDragLean;
                this.clientActorDragStartGrip = this.clientActorDragGripLock;
                this.clientActorDragStartLift = this.clientActorDragLift;
            }
            this.clientActorDragReleaseTicks++;
            float relSec = this.clientActorDragReleaseTicks / 20.0f;
            float standOut = smoothstep(0.0f, 0.65f, relSec);
            float gripOut = smoothstep(0.0f, 0.42f, relSec);
            float liftOut = smoothstep(0.0f, 0.50f, relSec);

            this.clientActorDragCrouch = this.clientActorDragStartCrouch * (1.0f - standOut);
            this.clientActorDragLean = this.clientActorDragStartLean * (1.0f - standOut);
            this.clientActorDragGripLock = this.clientActorDragStartGrip * (1.0f - gripOut);
            this.clientActorDragLift = this.clientActorDragStartLift * (1.0f - liftOut);
            if (standOut >= 0.999f) {
                this.clientActorDragCrouch = 0f;
                this.clientActorDragLean = 0f;
                this.clientActorDragGripLock = 0f;
                this.clientActorDragLift = 0f;
                this.clientActorLastDragTargetUuid = null;
            }
        }

        // Actor-side smooth V8 RESCUE transition envelopes (kneel_in 0.55s -> treating -> lift_up 1.35s / cancel 0.45s)
        if (this.rescuingTargetUuid != null) {
            this.clientActorRescueTicks++;
            this.clientActorLastRescueTargetUuid = this.rescuingTargetUuid;
            this.clientActorLastRescueMedkit = this.actorUsingMedkit;
            this.clientActorRescueSuccess = false;
            this.clientActorRescueLiftTicks = 0;
            this.clientActorRescueLiftMax = 0;
            this.clientWasRescuingSomeone = true;

            float k = smoothstep(0.0f, 1.0f, (this.clientActorRescueTicks / 20.0f) / 0.55f);
            float contact = smoothstep(0.15f, 1.0f, k);
            this.clientActorRescueKneel = Mth.lerp(0.50f, this.clientActorRescueKneel, k);
            this.clientActorRescueContact = Mth.lerp(0.50f, this.clientActorRescueContact, contact);
        } else if (this.clientWasRescuingSomeone || this.clientActorRescueKneel > 0.002f || this.clientActorRescueContact > 0.002f) {
            if (this.clientWasRescuingSomeone) {
                beginClientRescueRelease(this.clientActorLastRescueTargetUuid);
            }
            this.clientActorRescueLiftTicks++;
            int maxT = Math.max(1, this.clientActorRescueLiftMax);
            float s = smoothstep(0.0f, 1.0f, this.clientActorRescueLiftTicks / (float) maxT);
            if (this.clientActorRescueSuccess) {
                // V8 lift_up: kneel eases 1 -> 0 over 1.35s; hands hold rising victim shoulders until 65% then release!
                this.clientActorRescueKneel = this.clientActorRescueStartKneel * (1.0f - s);
                this.clientActorRescueContact = this.clientActorRescueStartContact * (1.0f - smoothstep(0.65f, 1.0f, s));
            } else {
                this.clientActorRescueKneel = this.clientActorRescueStartKneel * (1.0f - s);
                this.clientActorRescueContact = this.clientActorRescueStartContact * (1.0f - s);
            }
            if (this.clientActorRescueLiftTicks >= maxT) {
                this.clientActorRescueKneel = 0f;
                this.clientActorRescueContact = 0f;
                this.clientActorRescueSuccess = false;
                this.clientActorLastRescueTargetUuid = null;
            }
        } else {
            this.clientActorRescueTicks = 0;
        }
    }

    private void beginClientRescueRelease(@Nullable UUID targetUuid) {
        this.clientWasRescuingSomeone = false;
        this.clientActorRescueTicks = 0;
        this.clientActorRescueLiftTicks = 0;
        this.clientActorRescueStartKneel = this.clientActorRescueKneel;
        this.clientActorRescueStartContact = this.clientActorRescueContact;

        boolean succeeded = false;
        if (targetUuid != null && this.player.level() != null) {
            Player t = this.player.level().getPlayerByUUID(targetUuid);
            if (t != null) {
                PlayerDownedState ts = t.getData(ModAttachments.PLAYER_DOWNED);
                succeeded = ts.isRising() || ts.isWeak();
            }
        }
        this.clientActorRescueSuccess = succeeded;
        this.clientActorRescueLiftMax = succeeded ? GameConstants.RESCUE_RISE_TICKS : 9;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    public CompoundTag writeSyncTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("phase", this.phase.id());
        if (this.phase != Phase.NONE) {
            tag.putInt("downedTicks", this.downedTicks);
            tag.putInt("bleedTicks", this.bleedTicksRemaining);
            tag.putInt("riseTicks", this.riseTicks);
            tag.putInt("weakTicks", this.weaknessTicks);
            tag.putFloat("fallYaw", this.fallYaw);
            tag.putDouble("ox", this.fallOriginX);
            tag.putDouble("oy", this.fallOriginY);
            tag.putDouble("oz", this.fallOriginZ);
            tag.putString("reason", this.downReason.toString());
            tag.putInt("gasp", this.gaspCounter);
            if (this.rescuerUuid != null) {
                tag.putUUID("rescuer", this.rescuerUuid);
                tag.putInt("rescueProg", this.rescueProgressTicks);
                tag.putInt("rescueTarget", this.rescueTargetTicks);
                tag.putBoolean("rescueMedkit", this.rescueUsingMedkit);
            }
            if (this.draggerUuid != null) {
                tag.putUUID("dragger", this.draggerUuid);
                tag.putBoolean("dragCollar", this.dragCollarGrip);
                tag.putInt("dragTicks", this.dragTicks);
            }
            tag.putInt("dragDrop", this.dragDropTicks);
            tag.putFloat("dragDist", this.dragDistance);
        }
        if (this.rescuingTargetUuid != null) {
            tag.putUUID("rescuingTarget", this.rescuingTargetUuid);
            tag.putBoolean("actorMedkit", this.actorUsingMedkit);
        }
        if (this.draggingTargetUuid != null) {
            tag.putUUID("draggingTarget", this.draggingTargetUuid);
            tag.putBoolean("actorDragCollar", this.actorDragCollar);
            tag.putInt("actorDragTicks", this.actorDragTicks);
            tag.putFloat("actorDragDist", this.actorDragDistance);
        }
        return tag;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = writeSyncTag();
        if (this.lastAttacker != null) {
            tag.putUUID("lastAttacker", this.lastAttacker);
        }
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        Phase oldPhase = this.phase;
        UUID oldRescuing = this.rescuingTargetUuid;
        UUID oldDragging = this.draggingTargetUuid;
        boolean oldDragCollar = this.actorDragCollar;

        this.phase = Phase.byId(tag.getInt("phase"));
        this.downedTicks = tag.getInt("downedTicks");
        this.bleedTicksRemaining = tag.contains("bleedTicks") ? tag.getInt("bleedTicks") : GameConstants.DOWNED_BLEEDOUT_TICKS;
        this.riseTicks = tag.getInt("riseTicks");
        this.weaknessTicks = tag.getInt("weakTicks");
        this.fallYaw = tag.getFloat("fallYaw");
        this.fallOriginX = tag.getDouble("ox");
        this.fallOriginY = tag.getDouble("oy");
        this.fallOriginZ = tag.getDouble("oz");
        String reasonRaw = tag.getString("reason");
        ResourceLocation parsed = reasonRaw.isEmpty() ? null : ResourceLocation.tryParse(reasonRaw);
        this.downReason = parsed != null ? parsed : GameConstants.DeathReasons.GENERIC;
        this.lastAttacker = tag.hasUUID("lastAttacker") ? tag.getUUID("lastAttacker") : null;
        this.gaspCounter = tag.getInt("gasp");

        this.rescuerUuid = tag.hasUUID("rescuer") ? tag.getUUID("rescuer") : null;
        this.rescueProgressTicks = tag.getInt("rescueProg");
        this.rescueTargetTicks = tag.contains("rescueTarget") ? Math.max(1, tag.getInt("rescueTarget")) : GameConstants.RESCUE_NORMAL_TICKS;
        this.rescueUsingMedkit = tag.getBoolean("rescueMedkit");

        this.draggerUuid = tag.hasUUID("dragger") ? tag.getUUID("dragger") : null;
        this.dragCollarGrip = tag.getBoolean("dragCollar");
        this.dragTicks = tag.getInt("dragTicks");
        this.dragDropTicks = tag.getInt("dragDrop");
        this.dragDistance = tag.getFloat("dragDist");

        this.rescuingTargetUuid = tag.hasUUID("rescuingTarget") ? tag.getUUID("rescuingTarget") : null;
        this.actorUsingMedkit = tag.getBoolean("actorMedkit");
        this.draggingTargetUuid = tag.hasUUID("draggingTarget") ? tag.getUUID("draggingTarget") : null;
        this.actorDragCollar = tag.getBoolean("actorDragCollar");
        this.actorDragTicks = tag.getInt("actorDragTicks");
        this.actorDragDistance = tag.getFloat("actorDragDist");

        if (this.player.level() != null && this.player.level().isClientSide) {
            if (oldPhase == Phase.DOWNED && this.phase == Phase.RISING) {
                this.clientRiseStartYawOffset = this.clientRescueYawOffset;
                this.clientRiseStartPitchOffset = 3.0f + this.clientRescuePitchOffset;
                this.clientRiseStartRoll = 17.0f * this.clientRescueRollScale;
            } else if (oldPhase != Phase.WEAK && this.phase == Phase.WEAK) {
                this.clientWeakElapsedTicks = 0f;
            } else if (oldPhase != Phase.DOWNED && this.phase == Phase.DOWNED) {
                this.clientDragLift = 0f;
                this.clientPrevDragLift = 0f;
                this.clientDragPhase = 0f;
                this.clientPrevDragPhase = 0f;
                this.clientRescueKneelTicks = 0;
                this.clientRescueYawOffset = 0f;
                this.clientPrevRescueYawOffset = 0f;
                this.clientRescuePitchOffset = 0f;
                this.clientPrevRescuePitchOffset = 0f;
                this.clientRescueRollScale = 1.0f;
                this.clientPrevRescueRollScale = 1.0f;
            }

            if (oldDragging != null && this.draggingTargetUuid == null && this.clientWasDraggingSomeone) {
                this.clientWasDraggingSomeone = false;
                this.clientActorLastDragTargetUuid = oldDragging;
                this.clientActorLastDragCollar = oldDragCollar;
                this.clientActorDragReleaseTicks = 0;
                this.clientActorDragStartCrouch = this.clientActorDragCrouch;
                this.clientActorDragStartLean = this.clientActorDragLean;
                this.clientActorDragStartGrip = this.clientActorDragGripLock;
                this.clientActorDragStartLift = this.clientActorDragLift;
            }
            if (oldRescuing != null && this.rescuingTargetUuid == null && this.clientWasRescuingSomeone) {
                this.clientActorLastRescueTargetUuid = oldRescuing;
                beginClientRescueRelease(oldRescuing);
            }
        }

        if (oldPhase != this.phase) {
            this.player.refreshDimensions();
        }
    }
}
