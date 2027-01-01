package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.ColdExposure;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Synced player state machine for downed / near-death collapse (directional & wall-adaptive),
 * auto-gasping, hand-over-hand pulse crawling, dragging (ankle/collar), multi-stage F-hold rescuing
 * (barehanded 5s / floor-medkit 2s), two-person pull-up rising, and post-revive brief weakness.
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

    /**
     * Vanilla 6-part biomechanical collapse & downed rest variants selected from hit direction,
     * lethal reason, and nearby train wall/furniture geometry (without exposing attacker identity).
     */
    public enum FallStyle {
        /** Hit from front / gunshot / blast -> staggers back onto hip & elbow, clutching chest/ribs semi-supine. */
        BACK_SLUMP(0, true),
        /** Hit from behind / knife / lateral bat -> knees buckle first, pauses on knees, rolls onto side curled in pain. */
        KNEE_COLLAPSE_SIDE(1, false),
        /** Hit near a train corridor wall / compartment bulkhead -> thuds against wall and slides down into seated slump. */
        WALL_SLUMP(2, true),
        /** Poisoned -> clutches throat in convulsion, drops to knees, slumps onto side gasping. */
        POISON_CLUTCH(3, false);

        private final int id;
        private final boolean reclined;

        FallStyle(int id, boolean reclined) {
            this.id = id;
            this.reclined = reclined;
        }

        public int id() {
            return this.id;
        }

        /**
         * True when torso reclines backward (-forward of fallYaw) with legs extended toward +forward(fallYaw).
         * False when torso pitches forward/sideways (+forward of fallYaw) with legs trailing toward -forward(fallYaw).
         */
        public boolean isReclined() {
            return this.reclined;
        }

        public static FallStyle byId(int id) {
            return switch (id) {
                case 1 -> KNEE_COLLAPSE_SIDE;
                case 2 -> WALL_SLUMP;
                case 3 -> POISON_CLUTCH;
                default -> BACK_SLUMP;
            };
        }
    }

    public static final double RESCUE_MAX_DIST = 3.0;
    public static final double DRAG_MAX_DIST = 3.6;
    public static final double RESCUE_MAX_MOVE_DIST = 0.55;
    public static final int ACTOR_PULL_UP_MAX_TICKS = 18;

    private final Player player;

    // Victim state (synced publicly except lastAttacker)
    private volatile Phase phase = Phase.NONE;
    private FallStyle fallStyle = FallStyle.BACK_SLUMP;
    private int fallSide = 1; // +1 right-leaning curl/roll, -1 left-leaning curl/roll
    private float wallBackDist = 0.65f;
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

    // Automatic breathing pulse counter (incremented server-side every ~4s once downed)
    private int gaspCounter = 0;
    private int gaspTicksSinceLast = 0;

    // Actor state (when THIS player is rescuing, pulling up, or dragging another player)
    private @Nullable UUID rescuingTargetUuid;
    private boolean actorUsingMedkit = false;
    private int actorRescueAlignTicks = 0;
    private double rescueAnchorX = 0.0;
    private double rescueAnchorY = 0.0;
    private double rescueAnchorZ = 0.0;
    private @Nullable UUID actorPullUpTargetUuid;
    private int actorPullUpTicks = 0;

    private @Nullable UUID draggingTargetUuid;
    private boolean actorDragCollar = false;
    private int actorDragTicks = 0;
    private float actorDragDistance = 0f;

    // Client-side interpolation / ephemeral feedback (not persisted)
    private int clientDownedPoseTicks;
    private int clientDragPoseTicks;
    private int clientActorDragPoseTicks;
    private int clientDragDropPoseTicks;
    private float clientPrevFallYaw = 0f;
    private float clientFallYaw = 0f;
    private boolean clientFallYawInit = false;
    private double clientServerDragX = 0.0;
    private double clientServerDragY = 0.0;
    private double clientServerDragZ = 0.0;
    private boolean clientHasServerDragPos = false;
    public float clientGaspBoost = 0f;
    public float clientPrevDragSpeed = 0f;
    public float clientDragSpeed = 0f;
    public float clientActorDragSpeed = 0f;
    public float clientCrawlSpeed = 0f;
    public boolean clientDrag1PHandFlipped = false;
    public boolean clientDrag3PHandFlipped = false;
    public int clientPrevGaspCounter = 0;
    public Phase clientPrevPhase = Phase.NONE;
    public boolean clientWasBeingDragged = false;
    public boolean clientWasBeingRescued = false;
    public double clientPrevX = 0.0;
    public double clientPrevZ = 0.0;
    public boolean clientPosInit = false;

    // Client hand-over-hand pulse crawl envelopes
    public float clientPrevCrawlWeight = 0f;
    public float clientCrawlWeight = 0f;
    public float clientPrevCrawlPhase = 0f;
    public float clientCrawlPhase = 0f;

    // Client 1P spring-damper heavy head turn state (replaces raw 0.08x mouse DPI multiplier)
    public float clientTargetLookYaw = 0f;
    public float clientTargetLookPitch = 0f;
    public float clientSpringLookYaw = 0f;
    public float clientSpringLookPitch = 0f;
    public float clientSpringYawVel = 0f;
    public float clientSpringPitchVel = 0f;
    public boolean clientSpringLookInit = false;

    // Victim smooth transition envelopes (prev + curr for crisp partialTick interpolation)
    public float clientPrevDragLift = 0f;
    public float clientDragLift = 0f;
    public float clientPrevDragPhase = 0f;
    public float clientDragPhase = 0f;
    public boolean clientLastDragCollar = false;
    public int clientRescueKneelTicks = 0;
    public float clientPrevRescueTreatWeight = 0f;
    public float clientRescueTreatWeight = 0f;
    public float clientPrevRescueYawOffset = 0f;
    public float clientRescueYawOffset = 0f;
    public float clientPrevRescuePitchOffset = 0f;
    public float clientRescuePitchOffset = 0f;
    public float clientPrevRescueRollScale = 1.0f;
    public float clientRescueRollScale = 1.0f;
    public float clientRiseStartYawOffset = 0f;
    public float clientRiseStartPitchOffset = -12.0f;
    public float clientRiseStartRoll = 6.0f;
    public float clientWeakElapsedTicks = 0f;

    // Actor (Dragger / Rescuer) smooth transition envelopes (zero 1-frame snaps!)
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

    public FallStyle getFallStyle() {
        return this.fallStyle;
    }

    public void setFallStyle(FallStyle style) {
        this.fallStyle = style;
    }

    public int getFallSide() {
        return this.fallSide >= 0 ? 1 : -1;
    }

    public float getWallBackDist() {
        return this.wallBackDist;
    }

    public float getClientCrawlWeight(float pt) {
        return Mth.lerp(pt, this.clientPrevCrawlWeight, this.clientCrawlWeight);
    }

    public float getClientCrawlPhase(float pt) {
        return Mth.lerp(pt, this.clientPrevCrawlPhase, this.clientCrawlPhase);
    }

    public float getClientRescueTreatWeight(float pt) {
        return Mth.lerp(pt, this.clientPrevRescueTreatWeight, this.clientRescueTreatWeight);
    }

    public float getClientDragLift(float pt) {
        return Mth.lerp(pt, this.clientPrevDragLift, this.clientDragLift);
    }

    public float getClientDragCycles(float pt) {
        return Mth.lerp(pt, this.clientPrevDragPhase, this.clientDragPhase);
    }

    public float getClientDragSpeed(float pt) {
        return Mth.lerp(pt, this.clientPrevDragSpeed, this.clientDragSpeed);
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
        return this.rescuingTargetUuid != null
                || this.actorPullUpTicks > 0
                || this.clientActorRescueKneel > 0.005f
                || this.clientActorRescueContact > 0.005f;
    }

    public boolean isActorLiftingUp() {
        return this.rescuingTargetUuid == null
                && (this.actorPullUpTicks > 0
                || (this.clientActorRescueSuccess && this.clientActorRescueLiftTicks < this.clientActorRescueLiftMax));
    }

    public float getActorLiftProgress(float pt) {
        if (this.clientActorRescueLiftMax > 0 && this.clientActorRescueSuccess) {
            return Mth.clamp((this.clientActorRescueLiftTicks + pt) / (float) this.clientActorRescueLiftMax, 0f, 1f);
        }
        if (this.actorPullUpTicks > 0) {
            return Mth.clamp(1.0f - (this.actorPullUpTicks - pt) / (float) ACTOR_PULL_UP_MAX_TICKS, 0f, 1f);
        }
        return 0f;
    }

    public boolean isActorPullingSomeoneUp() {
        return this.actorPullUpTicks > 0 && this.actorPullUpTargetUuid != null;
    }

    public int getActorPullUpTicks() {
        return this.actorPullUpTicks;
    }

    public @Nullable UUID getActorVisualDragTargetUuid() {
        return this.draggingTargetUuid != null ? this.draggingTargetUuid : this.clientActorLastDragTargetUuid;
    }

    public boolean isActorVisualDragCollar() {
        return this.draggingTargetUuid != null ? this.actorDragCollar : this.clientActorLastDragCollar;
    }

    public @Nullable UUID getActorVisualRescueTargetUuid() {
        if (this.rescuingTargetUuid != null) {
            return this.rescuingTargetUuid;
        }
        if (this.actorPullUpTargetUuid != null) {
            return this.actorPullUpTargetUuid;
        }
        return this.clientActorLastRescueTargetUuid;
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

    /** Remote presentation only. Late snapshots must not rewind an ongoing fall. */
    public int getDownedPoseTicks() {
        return this.player.level().isClientSide && !this.player.isLocalPlayer() && isDowned()
                ? this.clientDownedPoseTicks : this.downedTicks;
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

    /** Client presentation yaw interpolated across ticks so periodic drag/crawl syncs never snap. */
    public float getRenderFallYaw(float partialTick) {
        if (this.player.level() != null && this.player.level().isClientSide && this.clientFallYawInit) {
            return Mth.rotLerp(partialTick, this.clientPrevFallYaw, this.clientFallYaw);
        }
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

    public boolean isHypothermia() {
        return GameConstants.DeathReasons.HYPOTHERMIA.equals(this.downReason);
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

    /** Client presentation clock for victim drag lift/heave; periodic sync snapshots must not rewind it. */
    public int getDragPoseTicks() {
        return this.player.level() != null && this.player.level().isClientSide && isBeingDragged()
                ? this.clientDragPoseTicks : this.dragTicks;
    }

    public int getDragDropTicks() {
        return this.dragDropTicks;
    }

    /** Client presentation countdown for post-drag drop bounce; periodic snapshots must not rewind it. */
    public int getDragDropPoseTicks() {
        return this.player.level() != null && this.player.level().isClientSide
                ? this.clientDragDropPoseTicks : this.dragDropTicks;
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

    /** Client presentation clock for dragger reach/crouch/hoist; periodic sync snapshots must not rewind it. */
    public int getActorDragPoseTicks() {
        return this.player.level() != null && this.player.level().isClientSide && isDraggingSomeone()
                ? this.clientActorDragPoseTicks : this.actorDragTicks;
    }

    public float getActorDragDistance() {
        return this.actorDragDistance;
    }

    public void sync() {
        if (!this.player.level().isClientSide) {
            StateSyncManager.syncPlayerState(this.player, PlayerStateKind.DOWNED);
        }
    }

    public record FallResolution(FallStyle style, float fallYaw, int fallSide, float wallBackDist) {
    }

    /**
     * Resolves biomechanical collapse style, body axis yaw, lateral curl side, and wall-lean distance
     * from damage reason, relative hit angle, and nearby horizontal wall/bulkhead geometry.
     */
    public static FallResolution resolveFallStyle(
            @NotNull Player victim, @Nullable Player attacker, @NotNull ResourceLocation reason) {
        float baseYaw = victim.getYRot();
        float yawRad = baseYaw * Mth.DEG_TO_RAD;
        Vec3 vFwd = new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad));
        Vec3 vRight = new Vec3(-Mth.cos(yawRad), 0.0, -Mth.sin(yawRad));

        boolean hitFromBehind = false;
        boolean lateralSwing = false;
        int side = ((victim.getId() & 1) == 0) ? 1 : -1;
        Vec3 knockDir = vFwd.scale(-1.0); // Default knockback: backward

        if (attacker != null && !attacker.equals(victim)) {
            Vec3 toAtt = new Vec3(attacker.getX() - victim.getX(), 0.0, attacker.getZ() - victim.getZ());
            double len = toAtt.length();
            if (len > 0.02) {
                Vec3 toAttNorm = toAtt.scale(1.0 / len);
                double frontDot = toAttNorm.dot(vFwd);
                double rightDot = toAttNorm.dot(vRight);
                hitFromBehind = frontDot < -0.15;
                lateralSwing = Math.abs(frontDot) < 0.38 && GameConstants.DeathReasons.BAT.equals(reason);
                side = rightDot >= 0.0 ? -1 : 1;
                knockDir = toAttNorm.scale(-1.0);
            }
        }

        // Probe horizontal train walls/bulkheads in knockback direction (and side walls in tight 1-block corridors)
        FallResolution wallHit = probeHorizontalWall(victim, knockDir, 0.92);
        if (wallHit == null && !hitFromBehind) {
            wallHit = probeHorizontalWall(victim, vFwd.scale(-1.0), 0.88);
        }
        if (wallHit == null) {
            // In narrow train corridors, check if forward fall would slam into a wall -> turn & slump against it
            Vec3 checkDir = hitFromBehind ? vFwd : vRight.scale(side);
            wallHit = probeHorizontalWall(victim, checkDir, 0.72);
        }
        if (wallHit != null && !GameConstants.DeathReasons.POISON.equals(reason)) {
            return new FallResolution(FallStyle.WALL_SLUMP, wallHit.fallYaw(), side, wallHit.wallBackDist());
        }

        if (GameConstants.DeathReasons.POISON.equals(reason)) {
            if (wallHit != null && wallHit.wallBackDist() <= 0.75f) {
                return new FallResolution(FallStyle.WALL_SLUMP, wallHit.fallYaw(), side, wallHit.wallBackDist());
            }
            return new FallResolution(FallStyle.POISON_CLUTCH, baseYaw, side, 0.65f);
        }

        if (hitFromBehind || lateralSwing || GameConstants.DeathReasons.HYPOTHERMIA.equals(reason)) {
            float collapseYaw = lateralSwing ? (baseYaw + side * 28.0f) : baseYaw;
            return new FallResolution(FallStyle.KNEE_COLLAPSE_SIDE, collapseYaw, side, 0.65f);
        }

        // Front gunshot, grenade blast, front melee, or generic hit -> backward hip/elbow semi-supine slump
        float faceThreatYaw = baseYaw;
        if (attacker != null && !attacker.equals(victim)) {
            double dx = attacker.getX() - victim.getX();
            double dz = attacker.getZ() - victim.getZ();
            if (dx * dx + dz * dz > 0.04) {
                float toAttYaw = (float) (Math.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                faceThreatYaw = Mth.rotLerp(0.65f, baseYaw, toAttYaw);
            }
        }
        return new FallResolution(FallStyle.BACK_SLUMP, faceThreatYaw, side, 0.65f);
    }

    private static @Nullable FallResolution probeHorizontalWall(Player victim, Vec3 horizDir, double maxRange) {
        double len = Math.hypot(horizDir.x, horizDir.z);
        if (len < 1e-4 || victim.level() == null) {
            return null;
        }
        Vec3 dir = new Vec3(horizDir.x / len, 0.0, horizDir.z / len);
        double[] heights = {0.55, 1.15};
        BlockHitResult bestHit = null;
        double bestDist = Double.MAX_VALUE;

        for (double h : heights) {
            Vec3 start = new Vec3(victim.getX(), victim.getY() + h, victim.getZ());
            Vec3 end = start.add(dir.scale(maxRange));
            BlockHitResult hit = victim.level().clip(
                    new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, victim));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getDirection().getAxis().isHorizontal()) {
                double dist = Math.hypot(hit.getLocation().x - start.x, hit.getLocation().z - start.z);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestHit = hit;
                }
            }
        }
        if (bestHit == null) {
            return null;
        }
        // Outward wall normal defines fallYaw so victim's back leans squarely against the wall
        int nx = bestHit.getDirection().getStepX();
        int nz = bestHit.getDirection().getStepZ();
        float outwardYaw = (float) (Math.atan2(-nx, nz) * Mth.RAD_TO_DEG);
        float safeWallDist = Mth.clamp((float) bestDist, 0.24f, 0.82f);
        return new FallResolution(FallStyle.WALL_SLUMP, outwardYaw, 1, safeWallDist);
    }

    /**
     * Enters the downed state after a fatal hit.
     */
    public void enterDowned(@Nullable Player attacker, @NotNull ResourceLocation reason) {
        releaseAllInteractions();

        FallResolution resolved = resolveFallStyle(this.player, attacker, reason);
        this.phase = Phase.DOWNED;
        this.fallStyle = resolved.style();
        this.fallYaw = resolved.fallYaw();
        this.fallSide = resolved.fallSide();
        this.wallBackDist = resolved.wallBackDist();
        this.downedTicks = 0;
        this.bleedTicksRemaining = GameConstants.DOWNED_BLEEDOUT_TICKS;
        this.riseTicks = 0;
        this.weaknessTicks = 0;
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
                || this.actorPullUpTicks > 0
                || this.draggingTargetUuid != null;
        releaseAllInteractions();

        this.phase = Phase.NONE;
        this.fallStyle = FallStyle.BACK_SLUMP;
        this.fallSide = 1;
        this.wallBackDist = 0.65f;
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
        this.actorRescueAlignTicks = 0;
        this.actorPullUpTargetUuid = null;
        this.actorPullUpTicks = 0;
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
                    rs.actorRescueAlignTicks = 0;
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
            syncReleasedVictimPosition(this.player);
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
            this.actorRescueAlignTicks = 0;
        }
        this.actorPullUpTargetUuid = null;
        this.actorPullUpTicks = 0;
        if (this.draggingTargetUuid != null) {
            Player target = this.player.level().getPlayerByUUID(this.draggingTargetUuid);
            if (target != null) {
                PlayerDownedState ts = target.getData(ModAttachments.PLAYER_DOWNED);
                if (this.player.getUUID().equals(ts.draggerUuid)) {
                    ts.draggerUuid = null;
                    ts.dragTicks = 0;
                    ts.dragDropTicks = 12;
                    ts.sync();
                    syncReleasedVictimPosition(target);
                }
            }
            this.draggingTargetUuid = null;
            this.actorDragCollar = false;
            this.actorDragTicks = 0;
            this.actorDragDistance = 0f;
        }
    }

    private static void syncReleasedVictimPosition(@Nullable Player target) {
        if (target instanceof ServerPlayer sp && sp.connection != null && sp.isAlive()
                && !sp.hasDisconnected() && !sp.isSpectator()) {
            sp.connection.teleport(sp.getX(), sp.getY(), sp.getZ(), sp.getYRot(), sp.getXRot());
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
        rescuerState.actorRescueAlignTicks = 7;
        rescuerState.actorPullUpTargetUuid = null;
        rescuerState.actorPullUpTicks = 0;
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
        rs.actorRescueAlignTicks = 0;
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

        // Auto-select grip based on which end of the downed victim the dragger approached:
        // For forward/side-collapsed poses, +forward(fallYaw) points toward head/shoulders;
        // for reclined poses (BACK_SLUMP / WALL_SLUMP), -forward(fallYaw) points toward head/shoulders.
        float yawRad = victimState.fallYaw * Mth.DEG_TO_RAD;
        double headSign = victimState.fallStyle.isReclined() ? -1.0 : 1.0;
        double headDirX = -Mth.sin(yawRad) * headSign;
        double headDirZ = Mth.cos(yawRad) * headSign;
        double toDraggerX = dragger.getX() - victim.getX();
        double toDraggerZ = dragger.getZ() - victim.getZ();
        boolean collarGrip = (toDraggerX * headDirX + toDraggerZ * headDirZ) >= 0.0;

        victimState.draggerUuid = dragger.getUUID();
        victimState.dragCollarGrip = collarGrip;
        victimState.dragTicks = 0;
        victimState.dragDropTicks = 0;

        draggerState.draggingTargetUuid = victim.getUUID();
        draggerState.actorDragCollar = collarGrip;
        draggerState.actorDragTicks = 0;
        draggerState.actorDragDistance = 0f;
        draggerState.actorPullUpTargetUuid = null;
        draggerState.actorPullUpTicks = 0;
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
                syncReleasedVictimPosition(target);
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

        // Validate actor-side rescue / pull-up / drag links
        if (this.rescuingTargetUuid != null) {
            tickAsRescuer(serverPlayer);
        } else if (this.actorPullUpTicks > 0) {
            tickActorPullUp(serverPlayer);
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

    private void tickActorPullUp(ServerPlayer rescuer) {
        this.actorPullUpTicks--;
        if (this.actorPullUpTargetUuid != null) {
            Player victim = rescuer.level().getPlayerByUUID(this.actorPullUpTargetUuid);
            if (victim == null || rescuer.distanceToSqr(victim) > 2.25 * 2.25) {
                this.actorPullUpTicks = 0;
                this.actorPullUpTargetUuid = null;
                this.sync();
                return;
            }
        }
        if (this.actorPullUpTicks <= 0) {
            this.actorPullUpTicks = 0;
            this.actorPullUpTargetUuid = null;
            this.sync();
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

        // Keep horizontal body axis synced smoothly when actively crawling
        if (canCrawl() && victim.getDeltaMovement().horizontalDistanceSqr() > 1.0e-5) {
            if (this.fallStyle == FallStyle.WALL_SLUMP) {
                this.fallStyle = FallStyle.BACK_SLUMP;
            }
            this.fallYaw = Mth.rotLerp(0.16f, this.fallYaw, victim.getYRot());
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
                syncReleasedVictimPosition(victim);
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

        // Gentle bedside soft-alignment during first 7 ticks when starting from afar (> 1.05m)
        if (this.actorRescueAlignTicks > 0) {
            this.actorRescueAlignTicks--;
            double dx = victim.getX() - rescuer.getX();
            double dz = victim.getZ() - rescuer.getZ();
            double horizDist = Math.hypot(dx, dz);
            if (horizDist > 1.05) {
                double stepLen = Math.min(0.075, (horizDist - 0.94) * 0.35);
                Vec3 step = new Vec3((dx / horizDist) * stepLen, 0.0, (dz / horizDist) * stepLen);
                double prevX = rescuer.getX();
                double prevZ = rescuer.getZ();
                rescuer.move(MoverType.SELF, step);
                double dAx = rescuer.getX() - prevX;
                double dAz = rescuer.getZ() - prevZ;
                if (Math.hypot(dAx, dAz) > 1e-4) {
                    this.rescueAnchorX += dAx;
                    this.rescueAnchorZ += dAz;
                    rescuer.connection.teleport(rescuer.getX(), rescuer.getY(), rescuer.getZ(), rescuer.getYRot(), rescuer.getXRot());
                }
            }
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
            // Complete rescue -> coordinated two-person pull-up heave & 4-beat RISING stand-up!
            this.rescuingTargetUuid = null;
            this.actorUsingMedkit = false;
            this.actorRescueAlignTicks = 0;
            this.actorPullUpTargetUuid = victim.getUUID();
            this.actorPullUpTicks = ACTOR_PULL_UP_MAX_TICKS;

            // Align victim's rising facing smoothly toward/beside rescuer so hand-clasp pull-up locks naturally
            double toRescX = rescuer.getX() - victim.getX();
            double toRescZ = rescuer.getZ() - victim.getZ();
            if (toRescX * toRescX + toRescZ * toRescZ > 0.02) {
                float faceRescuerYaw = (float) (Math.atan2(-toRescX, toRescZ) * Mth.RAD_TO_DEG);
                victimState.fallYaw = Mth.rotLerp(0.75f, victimState.fallYaw, faceRescuerYaw);
            }

            victimState.rescuerUuid = null;
            victimState.rescueProgressTicks = 0;
            victimState.rescueUsingMedkit = false;
            victimState.draggerUuid = null;
            victimState.phase = Phase.RISING;
            if (victimState.isHypothermia() && victim.getHealth() < ColdExposure.RESCUE_HEALTH) {
                victim.setHealth(ColdExposure.RESCUE_HEALTH);
            }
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

        boolean styleChanged = false;
        boolean victimMoved = false;

        // Wait ~0.4s (8 ticks) for reach/grab lock before pulling body smoothly along floor
        if (this.actorDragTicks >= 8) {
            Vec3 draggerPos = dragger.position();
            Vec3 victimPos = victim.position();
            Vec3 toVictim = victimPos.subtract(draggerPos);
            Vec3 horiz = new Vec3(toVictim.x, 0.0, toVictim.z);
            double horizLen = horiz.length();

            double desiredSpacing = victimState.dragCollarGrip ? 1.12 : 1.28;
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
                double prevY = victim.getY();
                double prevZ = victim.getZ();
                // Keep ground contact stable on flat surfaces while still allowing slab/stair step-ups
                double stepY = dy > 0.001
                        ? dy * 0.35
                        : (victim.isNoGravity() ? dy * 0.35 : Math.min(dy * 0.35, -0.08));
                victim.move(MoverType.SELF, new Vec3(step.x, stepY, step.z));
                float moved = (float) Math.hypot(victim.getX() - prevX, victim.getZ() - prevZ);
                victimMoved = moved > 0.0005f || Math.abs(victim.getY() - prevY) > 0.0005;
                if (victimMoved) {
                    // Push 20Hz position deltas to dragger & bystanders instead of vanilla's 10Hz player interval
                    victim.hasImpulse = true;
                    if (victim.connection != null) {
                        victim.connection.resetPosition();
                    }
                    victim.serverLevel().getChunkSource().move(victim);
                }
                if (moved > 0.002f) {
                    victimState.dragDistance += moved;
                    this.actorDragDistance = victimState.dragDistance;

                    // Transition dragged victim smoothly onto supine back-drag alignment (no wall-slump floating!)
                    if (victimState.fallStyle != FallStyle.BACK_SLUMP) {
                        if (!victimState.fallStyle.isReclined()) {
                            victimState.fallYaw = Mth.wrapDegrees(victimState.fallYaw + 180.0f);
                        }
                        victimState.fallStyle = FallStyle.BACK_SLUMP;
                        styleChanged = true;
                    }
                    // For supine BACK_SLUMP (+forward = legs/boots, -forward = head/shoulders):
                    // Collar drag pulls shoulders toward dragger (-desiredDir) -> +forward points along +desiredDir (dragAxisYaw).
                    // Ankle drag pulls boots toward dragger (-desiredDir) -> +forward points along -desiredDir (dragAxisYaw + 180).
                    float dragAxisYaw = (float) (Math.atan2(-desiredDir.x, desiredDir.z) * Mth.RAD_TO_DEG);
                    float targetBodyYaw = victimState.dragCollarGrip ? dragAxisYaw : (dragAxisYaw + 180f);
                    victimState.fallYaw = Mth.rotLerp(0.24f, victimState.fallYaw, targetBodyYaw);
                }
            }
        }

        if (this.actorDragTicks % 4 == 0 || styleChanged) {
            victimState.sync();
            this.sync();
        } else if (victimMoved) {
            StateSyncManager.syncPlayerStateToSelf(victim, PlayerStateKind.DOWNED);
        }
    }

    public void clientTick() {
        // Snapshot previous-tick envelopes for silky partialTick interpolation
        this.clientPrevCrawlWeight = this.clientCrawlWeight;
        this.clientPrevCrawlPhase = this.clientCrawlPhase;
        this.clientPrevDragLift = this.clientDragLift;
        this.clientPrevDragPhase = this.clientDragPhase;
        this.clientPrevDragSpeed = this.clientDragSpeed;
        this.clientPrevFallYaw = this.clientFallYawInit ? this.clientFallYaw : this.fallYaw;
        this.clientPrevRescueTreatWeight = this.clientRescueTreatWeight;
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

        // Smoothly glide local dragged victim toward authoritative server position without resetting xo/xOld
        if (this.player.isLocalPlayer() && isBeingDragged() && this.clientHasServerDragPos) {
            double gx = this.player.getX();
            double gy = this.player.getY();
            double gz = this.player.getZ();
            double ddx = this.clientServerDragX - gx;
            double ddy = this.clientServerDragY - gy;
            double ddz = this.clientServerDragZ - gz;
            double distSq = ddx * ddx + ddy * ddy + ddz * ddz;
            if (distSq > 6.25) {
                this.player.setPos(this.clientServerDragX, this.clientServerDragY, this.clientServerDragZ);
            } else if (distSq > 1.0e-6) {
                double alpha = 0.55;
                this.player.setPos(
                        Mth.lerp(alpha, gx, this.clientServerDragX),
                        Mth.lerp(alpha, gy, this.clientServerDragY),
                        Mth.lerp(alpha, gz, this.clientServerDragZ)
                );
            }
            this.player.setDeltaMovement(Vec3.ZERO);
            this.player.fallDistance = 0f;
        }

        // Decay visual gasp boost smoothly
        this.clientGaspBoost = Math.max(0f, this.clientGaspBoost - 0.032f);

        // Estimate smooth horizontal velocity for drag & pulse crawl cadence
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
        this.clientActorDragSpeed = Mth.lerp(0.28f, this.clientActorDragSpeed, this.draggingTargetUuid != null ? instSpeed : 0f);

        // Smoothly interpolate & predict victim body yaw so periodic 4-tick sync snapshots never snap
        if (!this.clientFallYawInit) {
            this.clientFallYaw = this.fallYaw;
            this.clientPrevFallYaw = this.fallYaw;
            this.clientFallYawInit = true;
        } else if (this.phase == Phase.DOWNED && isBeingDragged() && this.clientDragPoseTicks >= 8 && this.fallStyle == FallStyle.BACK_SLUMP) {
            Player dragger = this.draggerUuid != null ? this.player.level().getPlayerByUUID(this.draggerUuid) : null;
            boolean moving = this.clientDragSpeed > 0.05f
                    || (dragger != null && dragger.hasData(ModAttachments.PLAYER_DOWNED)
                    && dragger.getData(ModAttachments.PLAYER_DOWNED).clientActorDragSpeed > 0.08f);
            if (dragger != null && moving) {
                double hx = this.player.getX() - dragger.getX();
                double hz = this.player.getZ() - dragger.getZ();
                if (hx * hx + hz * hz > 0.0025) {
                    float dragAxisYaw = (float) (Math.atan2(-hx, hz) * Mth.RAD_TO_DEG);
                    float targetBodyYaw = this.dragCollarGrip ? dragAxisYaw : (dragAxisYaw + 180f);
                    this.clientFallYaw = Mth.rotLerp(0.24f, this.clientFallYaw, targetBodyYaw);
                    this.clientFallYaw = Mth.rotLerp(0.06f, this.clientFallYaw, this.fallYaw);
                } else {
                    this.clientFallYaw = Mth.rotLerp(0.35f, this.clientFallYaw, this.fallYaw);
                }
            } else {
                this.clientFallYaw = Mth.rotLerp(0.35f, this.clientFallYaw, this.fallYaw);
            }
        } else {
            this.clientFallYaw = Mth.rotLerp(0.35f, this.clientFallYaw, this.fallYaw);
        }

        boolean crawlingNow = this.phase == Phase.DOWNED
                && canCrawl()
                && (instSpeed > 0.05f || this.player.getDeltaMovement().horizontalDistanceSqr() > 4.0e-5);
        this.clientCrawlSpeed = Mth.lerp(0.30f, this.clientCrawlSpeed, crawlingNow ? instSpeed : 0f);
        this.clientCrawlWeight = Mth.lerp(crawlingNow ? 0.28f : 0.18f, this.clientCrawlWeight, crawlingNow ? 1.0f : 0.0f);
        if (crawlingNow || this.clientCrawlWeight > 0.08f) {
            float crawlRate = crawlingNow ? Mth.clamp(0.75f + this.clientCrawlSpeed * 1.35f, 0.75f, 1.55f) : 0.25f;
            this.clientCrawlPhase += 0.16f * crawlRate;
        }

        if (this.actorPullUpTicks > 0) {
            this.actorPullUpTicks--;
        }

        // Advance client-side local counters smoothly between server sync ticks
        if (this.phase == Phase.DOWNED) {
            this.downedTicks++;
            this.clientDownedPoseTicks++;
            if (!isBeingRescued() && this.bleedTicksRemaining > 0) {
                this.bleedTicksRemaining--;
            }
            if (isBeingRescued() && this.rescueProgressTicks < this.rescueTargetTicks) {
                this.rescueProgressTicks++;
            }
            if (isBeingDragged()) {
                this.dragTicks++;
                this.clientDragPoseTicks++;
                this.clientDragDropPoseTicks = 0;
                this.clientLastDragCollar = this.dragCollarGrip;
                float tDragSec = this.clientDragPoseTicks / 20.0f;
                float targetLift = smoothstep(0.34f, 0.74f, tDragSec);
                this.clientDragLift = Mth.lerp(0.45f, this.clientDragLift, targetLift);
                if (this.clientDragPoseTicks >= 8 && this.clientDragSpeed > 0.04f) {
                    float moveWeight = smoothstep(0.04f, 0.25f, this.clientDragSpeed);
                    float rateNorm = Mth.clamp(this.clientDragSpeed / 1.45f, 0.45f, 1.35f);
                    this.clientDragPhase += (0.05f / 0.88f) * rateNorm * moveWeight;
                }
            } else {
                this.clientDragPoseTicks = 0;
                this.clientHasServerDragPos = false;
                if (this.dragDropTicks > 0) {
                    this.dragDropTicks--;
                }
                if (this.clientDragDropPoseTicks > 0) {
                    this.clientDragDropPoseTicks--;
                    float dr = 1.0f - (this.clientDragDropPoseTicks / 12.0f);
                    this.clientDragLift = Mth.lerp(smoothstep(0f, 0.65f, dr), this.clientDragLift, 0f);
                } else {
                    this.clientDragLift = Mth.lerp(0.35f, this.clientDragLift, 0f);
                }
            }

            // Victim smooth posture opening & head turn toward rescuer during treatment
            if (isBeingRescued()) {
                this.clientRescueKneelTicks = Math.min(24, this.clientRescueKneelTicks + 1);
                float kneelK = smoothstep(0f, 1f, this.clientRescueKneelTicks / 10.0f);
                float relief = smoothstep(0f, 1f, getRescueProgress(0f));
                this.clientRescueTreatWeight = Mth.lerp(0.32f, this.clientRescueTreatWeight, kneelK);

                float desiredYawOff = 34.0f;
                if (this.rescuerUuid != null) {
                    Player rescuer = this.player.level().getPlayerByUUID(this.rescuerUuid);
                    if (rescuer != null) {
                        double rx = rescuer.getX() - this.player.getX();
                        double rz = rescuer.getZ() - this.player.getZ();
                        if (rx * rx + rz * rz > 0.01) {
                            float toRescuerYaw = (float) (Math.atan2(-rx, rz) * Mth.RAD_TO_DEG);
                            float baseLookYaw = this.fallStyle.isReclined() ? this.clientFallYaw : (this.clientFallYaw + this.fallSide * 45.0f);
                            float rel = Mth.wrapDegrees(toRescuerYaw - baseLookYaw);
                            desiredYawOff = Mth.clamp(rel, -78.0f, 78.0f);
                        }
                    }
                }
                float targetYaw = Mth.lerp(relief, desiredYawOff * 0.70f * kneelK, desiredYawOff);
                float targetPitch = Mth.lerp(relief, Mth.lerp(kneelK, 0f, -12.0f), -24.0f);
                float targetRollScale = Mth.lerp(relief, Mth.lerp(kneelK, 1.0f, 0.45f), 0.15f);

                this.clientRescueYawOffset = Mth.lerp(0.28f, this.clientRescueYawOffset, targetYaw);
                this.clientRescuePitchOffset = Mth.lerp(0.28f, this.clientRescuePitchOffset, targetPitch);
                this.clientRescueRollScale = Mth.lerp(0.28f, this.clientRescueRollScale, targetRollScale);
            } else {
                this.clientRescueKneelTicks = 0;
                this.clientRescueTreatWeight = Mth.lerp(0.22f, this.clientRescueTreatWeight, 0f);
                this.clientRescueYawOffset = Mth.lerp(0.22f, this.clientRescueYawOffset, 0f);
                this.clientRescuePitchOffset = Mth.lerp(0.22f, this.clientRescuePitchOffset, 0f);
                this.clientRescueRollScale = Mth.lerp(0.22f, this.clientRescueRollScale, 1.0f);
            }

            if (this.gaspCounter != this.clientPrevGaspCounter) {
                this.clientPrevGaspCounter = this.gaspCounter;
                this.clientGaspBoost = 0.72f;
            }
        } else if (this.phase == Phase.RISING) {
            this.riseTicks = Math.min(GameConstants.RESCUE_RISE_TICKS, this.riseTicks + 1);
            this.clientDragPoseTicks = 0;
            this.clientDragDropPoseTicks = 0;
            this.clientHasServerDragPos = false;
            this.clientDragLift = 0f;
            this.clientCrawlWeight = 0f;
            this.clientRescueTreatWeight = 0f;
            this.clientRescueKneelTicks = 0;
            this.clientSpringLookInit = false;
        } else if (this.phase == Phase.WEAK) {
            this.weaknessTicks = Math.max(0, this.weaknessTicks - 1);
            this.clientWeakElapsedTicks += 1.0f;
            this.clientDragPoseTicks = 0;
            this.clientDragDropPoseTicks = 0;
            this.clientHasServerDragPos = false;
            this.clientDragLift = 0f;
            this.clientCrawlWeight = 0f;
            this.clientRescueTreatWeight = 0f;
            this.clientRescueKneelTicks = 0;
            this.clientRescueYawOffset = 0f;
            this.clientRescuePitchOffset = 0f;
            this.clientRescueRollScale = 1.0f;
            this.clientSpringLookInit = false;
        } else {
            this.clientDragPoseTicks = 0;
            this.clientDragDropPoseTicks = 0;
            this.clientHasServerDragPos = false;
            this.clientDragLift = 0f;
            this.clientCrawlWeight = 0f;
            this.clientRescueTreatWeight = 0f;
            this.clientRescueKneelTicks = 0;
            this.clientRescueYawOffset = 0f;
            this.clientRescuePitchOffset = 0f;
            this.clientRescueRollScale = 1.0f;
            this.clientWeakElapsedTicks = 0f;
            this.clientSpringLookInit = false;
        }

        // Actor-side smooth DRAG transition envelopes (REACH -> HOIST -> DRAG -> DROP stand-out 0.65s)
        if (this.draggingTargetUuid != null) {
            this.actorDragTicks++;
            this.clientActorDragPoseTicks++;
            this.clientActorLastDragTargetUuid = this.draggingTargetUuid;
            this.clientActorLastDragCollar = this.actorDragCollar;
            this.clientActorDragReleaseTicks = 0;
            this.clientWasDraggingSomeone = true;

            float tSec = this.clientActorDragPoseTicks / 20.0f;
            float crouchIn = smoothstep(0.0f, 0.38f, tSec);
            float grip = smoothstep(0.06f, 0.38f, tSec);
            float lift = smoothstep(0.42f, 0.78f, tSec);
            float crouch = Mth.clamp(Mth.lerp(crouchIn, 0.16f, 0.92f) - lift * 0.38f, 0f, 1f);
            float lean = Mth.clamp(Mth.lerp(crouchIn, 0.18f, 0.90f) - lift * 0.26f, 0f, 1f);

            this.clientActorDragCrouch = Mth.lerp(0.45f, this.clientActorDragCrouch, crouch);
            this.clientActorDragLean = Mth.lerp(0.45f, this.clientActorDragLean, lean);
            this.clientActorDragGripLock = Mth.lerp(0.50f, this.clientActorDragGripLock, grip);
            this.clientActorDragLift = Mth.lerp(0.45f, this.clientActorDragLift, lift);

            if (this.clientActorDragPoseTicks >= 8 && this.clientActorDragSpeed > 0.04f) {
                float moveWeight = smoothstep(0.04f, 0.25f, this.clientActorDragSpeed);
                float rateNorm = Mth.clamp(this.clientActorDragSpeed / 1.45f, 0.45f, 1.35f);
                this.clientActorDragStepPhase += (0.05f / 0.88f) * Mth.TWO_PI * rateNorm * moveWeight;
            }
        } else if (this.clientWasDraggingSomeone || this.clientActorDragCrouch > 0.002f || this.clientActorDragGripLock > 0.002f) {
            this.clientActorDragPoseTicks = 0;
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
        } else {
            this.clientActorDragPoseTicks = 0;
        }

        // Actor-side smooth RESCUE transition envelopes (one-knee kneel_in -> staged treating -> hand-clasp pull-up!)
        if (this.rescuingTargetUuid != null) {
            this.clientActorRescueTicks++;
            this.clientActorLastRescueTargetUuid = this.rescuingTargetUuid;
            this.clientActorLastRescueMedkit = this.actorUsingMedkit;
            this.clientActorRescueSuccess = false;
            this.clientActorRescueLiftTicks = 0;
            this.clientActorRescueLiftMax = 0;
            this.clientWasRescuingSomeone = true;

            float k = smoothstep(0.0f, 1.0f, (this.clientActorRescueTicks / 20.0f) / 0.48f);
            float contact = smoothstep(0.12f, 1.0f, k);
            this.clientActorRescueKneel = Mth.lerp(0.52f, this.clientActorRescueKneel, k);
            this.clientActorRescueContact = Mth.lerp(0.52f, this.clientActorRescueContact, contact);
        } else if (this.clientWasRescuingSomeone
                || this.actorPullUpTicks > 0
                || this.clientActorRescueKneel > 0.002f
                || this.clientActorRescueContact > 0.002f) {
            if (this.clientWasRescuingSomeone) {
                beginClientRescueRelease(this.actorPullUpTargetUuid != null
                        ? this.actorPullUpTargetUuid
                        : this.clientActorLastRescueTargetUuid);
            }
            this.clientActorRescueLiftTicks++;
            int maxT = Math.max(1, this.clientActorRescueLiftMax);
            float s = smoothstep(0.0f, 1.0f, this.clientActorRescueLiftTicks / (float) maxT);
            if (this.clientActorRescueSuccess) {
                // Coordinated hand-clasp pull-up: rescuer drives up from one-knee kneel while holding clasped wrist until 72%
                this.clientActorRescueKneel = this.clientActorRescueStartKneel * (1.0f - smoothstep(0.05f, 0.78f, s));
                this.clientActorRescueContact = this.clientActorRescueStartContact * (1.0f - smoothstep(0.68f, 0.98f, s));
            } else {
                this.clientActorRescueKneel = this.clientActorRescueStartKneel * (1.0f - s);
                this.clientActorRescueContact = this.clientActorRescueStartContact * (1.0f - s);
            }
            if (this.clientActorRescueLiftTicks >= maxT && this.actorPullUpTicks <= 0) {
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
        this.clientActorRescueStartKneel = Math.max(0.65f, this.clientActorRescueKneel);
        this.clientActorRescueStartContact = Math.max(0.65f, this.clientActorRescueContact);

        boolean succeeded = this.actorPullUpTicks > 0;
        if (!succeeded && targetUuid != null && this.player.level() != null) {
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
            tag.putInt("fallStyle", this.fallStyle.id());
            tag.putInt("fallSide", this.fallSide);
            tag.putFloat("wallDist", this.wallBackDist);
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
                tag.putDouble("dragX", this.player.getX());
                tag.putDouble("dragY", this.player.getY());
                tag.putDouble("dragZ", this.player.getZ());
            }
            tag.putInt("dragDrop", this.dragDropTicks);
            tag.putFloat("dragDist", this.dragDistance);
        }
        if (this.rescuingTargetUuid != null) {
            tag.putUUID("rescuingTarget", this.rescuingTargetUuid);
            tag.putBoolean("actorMedkit", this.actorUsingMedkit);
        }
        if (this.actorPullUpTicks > 0 && this.actorPullUpTargetUuid != null) {
            tag.putUUID("pullUpTarget", this.actorPullUpTargetUuid);
            tag.putInt("pullUpTicks", this.actorPullUpTicks);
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
        FallStyle oldFallStyle = this.fallStyle;
        UUID oldDragger = this.draggerUuid;
        int oldDragDropTicks = this.dragDropTicks;
        UUID oldRescuing = this.rescuingTargetUuid;
        UUID oldDragging = this.draggingTargetUuid;
        boolean oldDragCollar = this.actorDragCollar;

        this.phase = Phase.byId(tag.getInt("phase"));
        this.fallStyle = FallStyle.byId(tag.getInt("fallStyle"));
        this.fallSide = tag.contains("fallSide") ? (tag.getInt("fallSide") >= 0 ? 1 : -1) : 1;
        this.wallBackDist = tag.contains("wallDist") ? tag.getFloat("wallDist") : 0.65f;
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
        if (this.draggerUuid != null && tag.contains("dragX")) {
            this.clientServerDragX = tag.getDouble("dragX");
            this.clientServerDragY = tag.getDouble("dragY");
            this.clientServerDragZ = tag.getDouble("dragZ");
            this.clientHasServerDragPos = true;
        } else {
            this.clientHasServerDragPos = false;
        }

        this.rescuingTargetUuid = tag.hasUUID("rescuingTarget") ? tag.getUUID("rescuingTarget") : null;
        this.actorUsingMedkit = tag.getBoolean("actorMedkit");
        this.actorPullUpTargetUuid = tag.hasUUID("pullUpTarget") ? tag.getUUID("pullUpTarget") : null;
        this.actorPullUpTicks = tag.getInt("pullUpTicks");
        this.draggingTargetUuid = tag.hasUUID("draggingTarget") ? tag.getUUID("draggingTarget") : null;
        this.actorDragCollar = tag.getBoolean("actorDragCollar");
        this.actorDragTicks = tag.getInt("actorDragTicks");
        this.actorDragDistance = tag.getFloat("actorDragDist");

        if (this.player.level() != null && this.player.level().isClientSide) {
            if (!this.clientFallYawInit || (oldPhase != Phase.DOWNED && this.phase == Phase.DOWNED)) {
                this.clientFallYaw = this.fallYaw;
                this.clientPrevFallYaw = this.fallYaw;
                this.clientFallYawInit = true;
            } else if (oldPhase == Phase.DOWNED && this.phase == Phase.DOWNED
                    && oldFallStyle.isReclined() != this.fallStyle.isReclined()) {
                // Keep visual head/foot world direction continuous when flipping from prone/side collapse to supine drag
                this.clientPrevFallYaw = Mth.wrapDegrees(this.clientPrevFallYaw + 180.0f);
                this.clientFallYaw = Mth.wrapDegrees(this.clientFallYaw + 180.0f);
            }

            if (oldPhase == Phase.DOWNED && this.phase == Phase.RISING) {
                this.clientRiseStartYawOffset = this.clientRescueYawOffset + this.clientSpringLookYaw * 0.5f;
                this.clientRiseStartPitchOffset = 8.0f + this.clientRescuePitchOffset * 0.6f;
                this.clientRiseStartRoll = 12.0f * this.clientRescueRollScale;
                this.clientSpringLookInit = false;
            } else if (oldPhase != Phase.WEAK && this.phase == Phase.WEAK) {
                this.clientWeakElapsedTicks = 0f;
            } else if (oldPhase != Phase.DOWNED && this.phase == Phase.DOWNED) {
                // A newly tracked player may already be on the floor.
                this.clientDownedPoseTicks = this.downedTicks;
                this.clientDragLift = 0f;
                this.clientPrevDragLift = 0f;
                this.clientDragPhase = 0f;
                this.clientPrevDragPhase = 0f;
                this.clientDragSpeed = 0f;
                this.clientPrevDragSpeed = 0f;
                this.clientCrawlWeight = 0f;
                this.clientPrevCrawlWeight = 0f;
                this.clientRescueTreatWeight = 0f;
                this.clientPrevRescueTreatWeight = 0f;
                this.clientRescueKneelTicks = 0;
                this.clientRescueYawOffset = 0f;
                this.clientPrevRescueYawOffset = 0f;
                this.clientRescuePitchOffset = 0f;
                this.clientPrevRescuePitchOffset = 0f;
                this.clientRescueRollScale = 1.0f;
                this.clientPrevRescueRollScale = 1.0f;
                this.clientTargetLookYaw = 0f;
                this.clientTargetLookPitch = 0f;
                this.clientSpringLookYaw = 0f;
                this.clientSpringLookPitch = 0f;
                this.clientSpringYawVel = 0f;
                this.clientSpringPitchVel = 0f;
                this.clientSpringLookInit = true;
            }

            if (this.phase == Phase.DOWNED && this.draggerUuid != null) {
                if (oldPhase != Phase.DOWNED || !Objects.equals(oldDragger, this.draggerUuid)) {
                    this.clientDragPoseTicks = this.dragTicks;
                    this.clientDragDropPoseTicks = 0;
                }
            } else {
                this.clientDragPoseTicks = 0;
                if (oldDragger != null && this.draggerUuid == null) {
                    this.clientDragDropPoseTicks = this.dragDropTicks;
                } else if (oldDragDropTicks == 0 && this.dragDropTicks > 0 && this.clientDragDropPoseTicks == 0) {
                    this.clientDragDropPoseTicks = this.dragDropTicks;
                }
            }

            if (this.draggingTargetUuid != null) {
                if (!Objects.equals(oldDragging, this.draggingTargetUuid)) {
                    this.clientActorDragPoseTicks = this.actorDragTicks;
                    this.clientDrag1PHandFlipped = false;
                    this.clientDrag3PHandFlipped = false;
                }
            } else {
                this.clientActorDragPoseTicks = 0;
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
                UUID pullTarget = this.actorPullUpTargetUuid != null ? this.actorPullUpTargetUuid : oldRescuing;
                this.clientActorLastRescueTargetUuid = pullTarget;
                beginClientRescueRelease(pullTarget);
            }
        }

        if (oldPhase != this.phase) {
            this.player.refreshDimensions();
        }
    }
}
