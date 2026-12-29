package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerMixin extends LivingEntity {
    @Unique
    private float appletrain$sprintingTicks = GameConstants.getInTicks(0, 10);

    protected PlayerMixin(EntityType<? extends LivingEntity> entityType, Level level) {
        super(entityType, level);
    }

    @ModifyReturnValue(method = "getSpeed", at = @At("RETURN"))
    private float appletrain$overrideMovementSpeed(float original) {
        Player self = (Player) (Object) this;
        if (GameFunctions.isPlayerAliveAndSurvival(self) && !com.mike5321.appletrain.train.TrainService.relaxed(self)) {
            return this.isSprinting() ? 0.1f : 0.07f;
        }
        return original;
    }

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void appletrain$limitSprint(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        GameState gameState = this.level().getData(ModAttachments.GAME_STATE);
        if (GameFunctions.isPlayerAliveAndSurvival(self) && gameState.isRunning()) {
            Role role = gameState.getRole(self);
            if (role != null && role.getMaxSprintTime() >= 0) {
                int maxSprint = role.getMaxSprintTime();
                if (this.appletrain$sprintingTicks > maxSprint) {
                    this.appletrain$sprintingTicks = maxSprint;
                }
                if (this.isSprinting()) {
                    this.appletrain$sprintingTicks = Math.max(this.appletrain$sprintingTicks - 1.0f, 0.0f);
                } else {
                    this.appletrain$sprintingTicks = Math.min(this.appletrain$sprintingTicks + 0.25f, maxSprint);
                }
                if (this.appletrain$sprintingTicks <= 0.0f) {
                    this.setSprinting(false);
                }
            }
        } else {
            this.appletrain$sprintingTicks = Math.min(this.appletrain$sprintingTicks + 1.0f, GameConstants.getInTicks(0, 10));
        }
    }

    @Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
    private void appletrain$allowEatingRegardlessOfHunger(boolean canAlwaysEat, CallbackInfoReturnable<Boolean> cir) {
        if (!com.mike5321.appletrain.train.TrainService.relaxed((Player) (Object) this)) cir.setReturnValue(true);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void appletrain$saveSprintData(CompoundTag compound, CallbackInfo ci) {
        compound.putFloat("sprintingTicks", this.appletrain$sprintingTicks);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void appletrain$readSprintData(CompoundTag compound, CallbackInfo ci) {
        if (compound.contains("sprintingTicks")) {
            this.appletrain$sprintingTicks = compound.getFloat("sprintingTicks");
        }
    }
}
