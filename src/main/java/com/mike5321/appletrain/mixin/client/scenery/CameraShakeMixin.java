package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds subtle train motion camera bobbing to camera position (rotational wind shake is handled
 * natively via ViewportEvent.ComputeCameraAngles in ClientEventHandler).
 */
@Mixin(Camera.class)
public class CameraShakeMixin {
    @Inject(method = "setup", at = @At("RETURN"))
    private void appletrain$applyTrainPositionShake(BlockGetter level, Entity entity, boolean detached, boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (!ClientStateCache.isTrainMoving() || ClientConfig.isScreenShakeDisabled()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        Camera camera = (Camera) (Object) this;
        PlayerMoodState moodState = ClientStateCache.getLocalMood();
        float mood = moodState != null ? moodState.getMood() : 1.0f;

        float v = (1f + (1f - mood)) * 2.5f;
        float amplitude = 0.0025f;
        float strength = 0.5f;
        if (AppleTrainMod.isSkyVisibleAdjacent(player)) {
            amplitude = 0.01f;
            strength = 1f;
        }
        amplitude *= v;

        double phase = (player.tickCount + partialTick) * strength;
        camera.setPosition(camera.getPosition().add(
                0.0,
                Math.sin(phase) / 2.0 * amplitude,
                Math.cos(phase) * amplitude
        ));
    }
}
