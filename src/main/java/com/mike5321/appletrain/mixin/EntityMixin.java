package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Entity.class)
public abstract class EntityMixin {
    @Shadow
    public abstract Level level();

    @WrapMethod(method = "canCollideWith")
    protected boolean appletrain$solidPlayersInGame(Entity other, Operation<Boolean> original) {
        Level level = this.level();
        if (level != null && level.getData(ModAttachments.GAME_STATE).isRunning()) {
            Entity self = (Entity) (Object) this;
            if (self instanceof Player selfPlayer && other instanceof Player otherPlayer
                    && GameFunctions.isPlayerAliveAndSurvival(selfPlayer)
                    && GameFunctions.isPlayerAliveAndSurvival(otherPlayer)) {
                return true;
            }
        }
        return original.call(other);
    }
}
