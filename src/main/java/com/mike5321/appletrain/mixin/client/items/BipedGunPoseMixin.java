package com.mike5321.appletrain.mixin.client.items;

import com.mike5321.appletrain.registry.ModItemTags;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raises the player's main arm into a gun-aiming pose when holding a gun.
 */
@Mixin(HumanoidModel.class)
public class BipedGunPoseMixin<T extends LivingEntity> {
    @Shadow
    @Final
    public ModelPart leftArm;

    @Shadow
    @Final
    public ModelPart rightArm;

    @Shadow
    @Final
    public ModelPart head;

    @Inject(method = "poseRightArm", at = @At("TAIL"))
    private void appletrain$holdGunRightArm(T entity, CallbackInfo ci) {
        if (appletrain$isHoldingGun(entity) && entity.getMainArm() == HumanoidArm.RIGHT) {
            com.mike5321.appletrain.client.weapon.WeaponAnimationController.applyGunThirdPersonArmPose(
                    entity, this.rightArm, this.leftArm, this.head, true);
        }
    }

    @Inject(method = "poseLeftArm", at = @At("TAIL"))
    private void appletrain$holdGunLeftArm(T entity, CallbackInfo ci) {
        if (appletrain$isHoldingGun(entity) && entity.getMainArm() != HumanoidArm.RIGHT) {
            com.mike5321.appletrain.client.weapon.WeaponAnimationController.applyGunThirdPersonArmPose(
                    entity, this.rightArm, this.leftArm, this.head, false);
        }
    }

    @Unique
    private boolean appletrain$isHoldingGun(T entity) {
        return entity.getMainHandItem().is(ModItemTags.GUNS);
    }
}
