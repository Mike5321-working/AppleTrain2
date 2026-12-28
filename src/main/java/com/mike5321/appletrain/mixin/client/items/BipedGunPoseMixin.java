package com.mike5321.appletrain.mixin.client.items;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raises the player's main arm into a gun-aiming pose when holding a gun (or hallucinated gun).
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
            appletrain$holdGun(this.rightArm, this.leftArm, this.head, true);
        }
    }

    @Inject(method = "poseLeftArm", at = @At("TAIL"))
    private void appletrain$holdGunLeftArm(T entity, CallbackInfo ci) {
        if (appletrain$isHoldingGun(entity) && entity.getMainArm() != HumanoidArm.RIGHT) {
            appletrain$holdGun(this.rightArm, this.leftArm, this.head, false);
        }
    }

    @Unique
    private boolean appletrain$isHoldingGun(T entity) {
        PlayerMoodState localMood = ClientStateCache.getLocalMood();
        if (localMood != null && localMood.isLowerThanMid()) {
            ItemStack psychosisItem = localMood.getPsychosisItems().get(entity.getUUID());
            if (psychosisItem != null) {
                return psychosisItem.is(ModItemTags.GUNS);
            }
        }
        return entity.getMainHandItem().is(ModItemTags.GUNS);
    }

    @Unique
    private static void appletrain$holdGun(ModelPart rightArm, ModelPart leftArm, ModelPart head, boolean rightArmed) {
        ModelPart arm = rightArmed ? rightArm : leftArm;
        arm.yRot = (rightArmed ? -0.3F : 0.3F) + head.yRot;
        arm.xRot = (float) (-Math.PI / 2.0) + head.xRot + 0.1F;
    }
}
