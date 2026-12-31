package com.mike5321.appletrain.mixin;

import com.mike5321.appletrain.block.HeatSourceBlock;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class ServerLevelHeatSourceMixin {
    // Also catches commands, explosions and train resets. Keep markers on state-only changes.
    @Inject(method = "onBlockStateChange", at = @At("HEAD"))
    private void appletrain$updateHeatSource(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (!oldState.is(newState.getBlock())
                && (newState.getBlock() instanceof HeatSourceBlock || level.hasData(ModAttachments.HEAT_SOURCES))) {
            level.getData(ModAttachments.HEAT_SOURCES).blockReplaced(pos, newState);
        }
    }
}
