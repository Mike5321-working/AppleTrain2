package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces raw 0.08x mouse DPI division with responsive target accumulation fed into
 * {@code DownedClientController}'s spring-damper heavy head inertia solver.
 */
@Mixin(Entity.class)
public abstract class DownedEntityTurnMixin {
    @Inject(method = "turn(DD)V", at = @At("HEAD"), cancellable = true)
    private void appletrain$slowDownedTurn(double yRot, double xRot, CallbackInfo ci) {
        if ((Object) this instanceof Player player && player.level().isClientSide
                && player == Minecraft.getInstance().player) {
            PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
            if (downed.isDowned()) {
                if (!downed.clientSpringLookInit) {
                    downed.clientTargetLookYaw = 0f;
                    downed.clientTargetLookPitch = Mth.clamp(player.getXRot(), -28.0f, 44.0f);
                    downed.clientSpringLookYaw = 0f;
                    downed.clientSpringLookPitch = downed.clientTargetLookPitch;
                    downed.clientSpringYawVel = 0f;
                    downed.clientSpringPitchVel = 0f;
                    downed.clientSpringLookInit = true;
                }
                // Responsive mouse input (0.62x once settled) smoothed via physical head-mass spring-damper!
                float sens = downed.getDownedTicks() < 15 ? 0.16f : 0.62f;
                float dPitch = (float) (xRot * 0.15 * sens);
                float dYaw = (float) (yRot * 0.15 * sens);

                downed.clientTargetLookPitch = Mth.clamp(downed.clientTargetLookPitch + dPitch, -34.0F, 48.0F);
                if (downed.canCrawl() && downed.clientCrawlWeight > 0.15f) {
                    // Full 360 steering while actively crawling
                    downed.clientTargetLookYaw += dYaw;
                } else {
                    // Wide neck range (+/- 96 deg) while lying/sitting so player can scan both ends of corridor
                    float maxNeck = downed.getFallStyle().isReclined() ? 98.0F : 82.0F;
                    downed.clientTargetLookYaw = Mth.clamp(downed.clientTargetLookYaw + dYaw, -maxNeck, maxNeck);
                }
                ci.cancel();
            } else if (downed.isRising()) {
                double factor = 0.45;
                float dPitch = (float) (xRot * factor * 0.15);
                float dYaw = (float) (yRot * factor * 0.15);
                player.setXRot(Mth.clamp(player.getXRot() + dPitch, -55.0F, 55.0F));
                player.setYRot(player.getYRot() + dYaw);
                player.xRotO = Mth.clamp(player.xRotO + dPitch, -55.0F, 55.0F);
                player.yRotO += dYaw;
                ci.cancel();
            }
        }
    }
}
