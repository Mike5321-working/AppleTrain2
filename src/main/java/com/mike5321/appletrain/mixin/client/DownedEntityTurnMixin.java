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
 * Enforces ultra-slow heavy camera turning and floor-safe pitch bounds while the local player is downed.
 */
@Mixin(Entity.class)
public abstract class DownedEntityTurnMixin {
    @Inject(method = "turn(DD)V", at = @At("HEAD"), cancellable = true)
    private void appletrain$slowDownedTurn(double yRot, double xRot, CallbackInfo ci) {
        if ((Object) this instanceof Player player && player.level().isClientSide
                && player == Minecraft.getInstance().player) {
            PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
            if (downed.isDowned()) {
                // Nearly locked during initial 0.86s collapse; ultra-slow turning (0.08x) once prone
                double factor = downed.getDownedTicks() < 17 ? 0.025 : 0.08;
                float dPitch = (float) (xRot * factor * 0.15);
                float dYaw = (float) (yRot * factor * 0.15);
                player.setXRot(Mth.clamp(player.getXRot() + dPitch, -26.0F, 48.0F));
                player.setYRot(player.getYRot() + dYaw);
                player.xRotO = Mth.clamp(player.xRotO + dPitch, -26.0F, 48.0F);
                player.yRotO += dYaw;
                ci.cancel();
            } else if (downed.isRising()) {
                double factor = 0.22;
                float dPitch = (float) (xRot * factor * 0.15);
                float dYaw = (float) (yRot * factor * 0.15);
                player.setXRot(Mth.clamp(player.getXRot() + dPitch, -65.0F, 65.0F));
                player.setYRot(player.getYRot() + dYaw);
                player.xRotO = Mth.clamp(player.xRotO + dPitch, -65.0F, 65.0F);
                player.yRotO += dYaw;
                ci.cancel();
            }
        }
    }
}
