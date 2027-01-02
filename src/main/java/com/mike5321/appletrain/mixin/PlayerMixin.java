package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.PlayerStaminaAccess;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Workshop;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerMixin extends LivingEntity implements PlayerStaminaAccess {
    @Unique
    private static final EntityDimensions APPLETRAIN$DOWNED_DIMENSIONS =
            EntityDimensions.scalable(0.6F, 0.6F).withEyeHeight(0.24F);

    @Unique
    private float appletrain$sprintingTicks = GameConstants.MAX_SPRINT_TICKS;

    @Unique
    private boolean appletrain$sprintExhausted = false;

    @Unique
    private int appletrain$syncedMaxSprintTicks = 0;

    @Unique
    private boolean appletrain$prevServerSprinting = false;

    @Unique
    private boolean appletrain$prevServerPantZone = false;

    @Unique
    private boolean appletrain$prevServerPenaltyZone = false;

    @Unique
    private boolean appletrain$prevServerExhausted = false;

    protected PlayerMixin(EntityType<? extends LivingEntity> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    public float appletrain$getStaminaTicks() {
        return this.appletrain$sprintingTicks;
    }

    @Override
    public int appletrain$getMaxStaminaTicks() {
        Player self = (Player) (Object) this;
        GameState gameState = this.level().getData(ModAttachments.GAME_STATE);
        Role role = gameState.getRole(self);
        if (role != null && role.getMaxSprintTime() > 0) {
            return role.getMaxSprintTime();
        }
        if (this.level().isClientSide && this.appletrain$syncedMaxSprintTicks > 0) {
            return this.appletrain$syncedMaxSprintTicks;
        }
        return GameConstants.MAX_SPRINT_TICKS;
    }

    @Override
    public float appletrain$getStaminaRatio() {
        int max = this.appletrain$getMaxStaminaTicks();
        return max > 0 ? Mth.clamp(this.appletrain$sprintingTicks / (float) max, 0.0f, 1.0f) : 1.0f;
    }

    @Override
    public boolean appletrain$isSprintExhausted() {
        return this.appletrain$sprintExhausted;
    }

    @Override
    public boolean appletrain$isInExhaustionPenaltyZone() {
        int max = this.appletrain$getMaxStaminaTicks();
        float threshold = max * GameConstants.SPRINT_EXHAUSTION_RATIO;
        return this.appletrain$sprintExhausted || (threshold > 0.0f && this.appletrain$sprintingTicks < threshold);
    }

    @Override
    public void appletrain$setStaminaTicks(float ticks) {
        int max = this.appletrain$getMaxStaminaTicks();
        this.appletrain$sprintingTicks = Mth.clamp(ticks, 0.0f, max);
        if (this.appletrain$sprintingTicks <= 0.0f) {
            this.appletrain$sprintExhausted = true;
        } else if (this.appletrain$sprintingTicks >= max * GameConstants.SPRINT_EXHAUSTION_RATIO) {
            this.appletrain$sprintExhausted = false;
        }
    }

    @Override
    public void appletrain$applySyncedStamina(float ticks, int maxTicks, boolean exhausted) {
        if (maxTicks > 0) {
            this.appletrain$syncedMaxSprintTicks = maxTicks;
        }
        int max = this.appletrain$getMaxStaminaTicks();
        this.appletrain$sprintingTicks = Mth.clamp(ticks, 0.0f, max);
        this.appletrain$sprintExhausted = exhausted || this.appletrain$sprintingTicks <= 0.0f;
        if (this.appletrain$sprintExhausted && this.isSprinting()) {
            super.setSprinting(false);
        }
    }

    @Override
    public void appletrain$resetStamina() {
        this.appletrain$syncedMaxSprintTicks = 0;
        int max = this.appletrain$getMaxStaminaTicks();
        boolean changed = Math.abs(this.appletrain$sprintingTicks - max) > 0.01f || this.appletrain$sprintExhausted;
        this.appletrain$sprintingTicks = max;
        this.appletrain$sprintExhausted = false;
        this.appletrain$prevServerSprinting = false;
        this.appletrain$prevServerPantZone = false;
        this.appletrain$prevServerPenaltyZone = false;
        this.appletrain$prevServerExhausted = false;
        if (changed && (Object) this instanceof ServerPlayer serverPlayer && serverPlayer.connection != null) {
            StateSyncManager.syncPlayerState(serverPlayer, PlayerStateKind.PLAYER_VARS);
        }
    }

    @Unique
    private boolean appletrain$isGameplayRelaxed(Player self) {
        if (this.level().isClientSide && !self.isLocalPlayer()) {
            // Remote passengers' roles are stripped on viewers' clients during active rounds,
            // so TrainService.relaxed(self) would falsely report true on modular trains.
            if (Workshop.is(this.level())) {
                return true;
            }
            if (!this.level().getData(ModAttachments.TRAIN_STATE).modular()) {
                return false;
            }
            return !this.level().getData(ModAttachments.GAME_STATE).isRunning()
                    || !this.level().getData(ModAttachments.MAP_VARIABLES).getPlayArea().contains(self.position());
        }
        return TrainService.relaxed(self);
    }

    @Unique
    private boolean appletrain$isStaminaActive(Player self) {
        GameState gameState = this.level().getData(ModAttachments.GAME_STATE);
        return GameFunctions.isPlayerAliveAndSurvival(self)
                && gameState.isRunning()
                && !this.appletrain$isGameplayRelaxed(self);
    }

    @Unique
    private boolean appletrain$shouldBlockSprint(Player self) {
        PlayerDownedState downed = self.getData(ModAttachments.PLAYER_DOWNED);
        if (downed.isIncapacitated()
                || downed.isWeak()
                || downed.isDraggingSomeone()
                || downed.isRescuingSomeone()
                || downed.isActorPullingSomeoneUp()) {
            return true;
        }
        return this.appletrain$isStaminaActive(self)
                && (this.appletrain$sprintExhausted || this.appletrain$sprintingTicks <= 0.0f);
    }

    @Override
    public void setSprinting(boolean sprinting) {
        Player self = (Player) (Object) this;
        if (sprinting && this.appletrain$shouldBlockSprint(self)) {
            super.setSprinting(false);
            return;
        }
        super.setSprinting(sprinting);
    }

    @ModifyReturnValue(method = "getDefaultDimensions", at = @At("RETURN"))
    private EntityDimensions appletrain$downedDimensions(EntityDimensions original, Pose pose) {
        Player self = (Player) (Object) this;
        if (GameFunctions.isPlayerDowned(self)) {
            return APPLETRAIN$DOWNED_DIMENSIONS;
        }
        return original;
    }

    @ModifyReturnValue(method = "getSpeed", at = @At("RETURN"))
    private float appletrain$overrideMovementSpeed(float original) {
        Player self = (Player) (Object) this;
        PlayerDownedState downed = self.getData(ModAttachments.PLAYER_DOWNED);
        if (downed.isDowned()) {
            if (!downed.canCrawl()) {
                return 0.0f;
            }
            // Hand-over-hand haul pulse: reach-out slow (0.011f) -> claw-pull surge (0.025f), mean 0.018f
            if (self.level().isClientSide && downed.clientCrawlWeight > 0.08f) {
                float pullPulse = Math.abs(Mth.sin(downed.clientCrawlPhase));
                return Mth.lerp(downed.clientCrawlWeight, 0.018f, 0.011f + 0.014f * pullPulse);
            }
            return 0.018f;
        }
        if (downed.isRising()) {
            return 0.0f;
        }
        if (downed.isDraggingSomeone()) {
            return 0.045f;
        }
        if (downed.isRescuingSomeone() || downed.getActorPullUpTicks() >= 7) {
            return 0.028f;
        }
        if (downed.isWeak()) {
            return 0.052f;
        }
        if (GameFunctions.isPlayerAliveAndSurvival(self) && !this.appletrain$isGameplayRelaxed(self)) {
            float baseSpeed = this.isSprinting() ? GameConstants.BASE_SPRINT_SPEED : GameConstants.BASE_WALK_SPEED;
            if (self.level().getData(ModAttachments.GAME_STATE).isRunning()) {
                int maxSprint = this.appletrain$getMaxStaminaTicks();
                float threshold = maxSprint * GameConstants.SPRINT_EXHAUSTION_RATIO;
                if (threshold > 0.0f && (this.appletrain$sprintingTicks < threshold || this.appletrain$sprintExhausted)) {
                    float ratio20 = Mth.clamp(this.appletrain$sprintingTicks / threshold, 0.0f, 1.0f);
                    return Mth.lerp(ratio20, GameConstants.EXHAUSTED_MIN_SPEED, baseSpeed);
                }
            }
            return baseSpeed;
        }
        return original;
    }

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void appletrain$limitSprint(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (this.appletrain$shouldBlockSprint(self) && this.isSprinting()) {
            this.setSprinting(false);
        }
        if (this.appletrain$isStaminaActive(self)) {
            int maxSprint = this.appletrain$getMaxStaminaTicks();
            float exhaustionThreshold = maxSprint * GameConstants.SPRINT_EXHAUSTION_RATIO;
            if (this.appletrain$sprintingTicks > maxSprint) {
                this.appletrain$sprintingTicks = maxSprint;
            }
            if (this.isSprinting() && !this.appletrain$sprintExhausted) {
                this.appletrain$sprintingTicks = Math.max(this.appletrain$sprintingTicks - 1.0f, 0.0f);
                if (this.appletrain$sprintingTicks <= 0.0f) {
                    this.appletrain$sprintExhausted = true;
                    this.setSprinting(false);
                }
            } else {
                this.appletrain$sprintingTicks = Math.min(
                        this.appletrain$sprintingTicks + GameConstants.SPRINT_REGEN_PER_TICK,
                        maxSprint
                );
                if (this.appletrain$sprintExhausted && this.appletrain$sprintingTicks >= exhaustionThreshold) {
                    this.appletrain$sprintExhausted = false;
                }
            }
            if (self instanceof ServerPlayer serverPlayer && serverPlayer.connection != null) {
                boolean sprintingNow = this.isSprinting() && !this.appletrain$sprintExhausted;
                boolean inPenalty = this.appletrain$isInExhaustionPenaltyZone();
                boolean inPant = this.appletrain$getStaminaRatio() < GameConstants.SPRINT_PANT_THRESHOLD_RATIO;
                boolean exhausted = this.appletrain$sprintExhausted;
                if (exhausted != this.appletrain$prevServerExhausted
                        || inPenalty != this.appletrain$prevServerPenaltyZone
                        || inPant != this.appletrain$prevServerPantZone
                        || (this.appletrain$prevServerSprinting && !sprintingNow)) {
                    StateSyncManager.syncPlayerState(serverPlayer, PlayerStateKind.PLAYER_VARS);
                }
                this.appletrain$prevServerSprinting = sprintingNow;
                this.appletrain$prevServerPantZone = inPant;
                this.appletrain$prevServerPenaltyZone = inPenalty;
                this.appletrain$prevServerExhausted = exhausted;
            }
        } else {
            this.appletrain$sprintExhausted = false;
            this.appletrain$sprintingTicks = Math.min(this.appletrain$sprintingTicks + 1.0f, GameConstants.MAX_SPRINT_TICKS);
            this.appletrain$prevServerSprinting = false;
            this.appletrain$prevServerPantZone = false;
            this.appletrain$prevServerPenaltyZone = false;
            this.appletrain$prevServerExhausted = false;
        }
    }

    @Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
    private void appletrain$allowEatingRegardlessOfHunger(boolean canAlwaysEat, CallbackInfoReturnable<Boolean> cir) {
        Player self = (Player) (Object) this;
        if (GameFunctions.isPlayerDowned(self)) {
            cir.setReturnValue(false);
            return;
        }
        if (!TrainService.relaxed(self)) cir.setReturnValue(true);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void appletrain$saveSprintData(CompoundTag compound, CallbackInfo ci) {
        compound.putFloat("sprintingTicks", this.appletrain$sprintingTicks);
        compound.putBoolean("sprintExhausted", this.appletrain$sprintExhausted);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void appletrain$readSprintData(CompoundTag compound, CallbackInfo ci) {
        if (compound.contains("sprintingTicks")) {
            this.appletrain$sprintingTicks = compound.getFloat("sprintingTicks");
        }
        if (compound.contains("sprintExhausted")) {
            this.appletrain$sprintExhausted = compound.getBoolean("sprintExhausted");
        }
    }
}
