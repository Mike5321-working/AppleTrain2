package com.mike5321.appletrain.mixin.client.restrictions;

import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.api.ModGameModes;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mike5321.appletrain.client.event.PlayerInteractionInput;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.PassengerInventory;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Suppresses restricted vanilla keybindings (jump, chat, command, swap-hand, drop, F5, advancements)
 * for alive survival/adventure players when server gameplay restrictions are enabled.
 */
@Mixin(KeyMapping.class)
public abstract class KeyMappingRestrictionMixin {
    @Unique
    private boolean appletrain$shouldSuppressKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) {
            return false;
        }
        Options options = mc.options;
        Object self = this;

        // While downed: block inventory, item use/attack/drop/swap, jump, sprint, chat, commands
        if (ClientStateCache.isLocalPlayerDowned()) {
            if (self == options.keyInventory
                    || self == options.keyDrop
                    || self == options.keySwapOffhand
                    || self == options.keyAttack
                    || self == options.keyUse
                    || self == options.keyJump
                    || self == options.keySprint
                    || self == options.keyShift
                    || self == options.keyChat
                    || self == options.keyCommand) {
                return true;
            }
        }

        if (self == options.keySprint && com.mike5321.appletrain.game.GameFunctions.isPlayerSprintExhausted(mc.player)) {
            return true;
        }

        // Prevent vanilla offhand swap [F] from firing when hovering or actively rescuing a downed player
        if (self == options.keySwapOffhand) {
            var localDowned = ClientStateCache.getLocalDowned();
            if ((localDowned != null && localDowned.isRescuingSomeone())
                    || com.mike5321.appletrain.client.downed.DownedClientController.getHoveredDownedTarget() != null) {
                return true;
            }
        }

        if (PassengerInventory.active(mc.player)) {
            if (self == options.keySwapOffhand) return true;
            for (int i = PassengerInventory.SIZE; i < options.keyHotbarSlots.length; i++) {
                if (self == options.keyHotbarSlots[i]) return true;
            }
        }
        if (!ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            return false;
        }
        if (self == options.keyChat || self == options.keyCommand) {
            GameState game = ClientStateCache.getGameState();
            // Baiyu permits story commands. A lobby host must also be able to obtain the handbook.
            return game == null || (game.getGameMode() != ModGameModes.BAIYU
                    && !(game.getGameStatus() == GameState.GameStatus.INACTIVE && mc.player.hasPermissions(2)));
        }
        return self == options.keySwapOffhand
                || self == options.keyJump
                || self == options.keyTogglePerspective
                || self == options.keyDrop
                || self == options.keyAdvancements;
    }

    // Leave the vanilla swap queued for a tap. Opening a screen clears queued clicks.
    @Inject(method = "consumeClick", at = @At("HEAD"), cancellable = true)
    private void appletrain$deferOffhandSwap(CallbackInfoReturnable<Boolean> cir) {
        if (PlayerInteractionInput.shouldDeferSwap((KeyMapping) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @ModifyReturnValue(method = "consumeClick", at = @At("RETURN"))
    private boolean appletrain$restrainConsumeClick(boolean original) {
        return !this.appletrain$shouldSuppressKey() && original;
    }

    @ModifyReturnValue(method = "isDown", at = @At("RETURN"))
    private boolean appletrain$restrainIsDown(boolean original) {
        return !this.appletrain$shouldSuppressKey() && original;
    }

    @ModifyReturnValue(method = "matches", at = @At("RETURN"))
    private boolean appletrain$restrainMatches(boolean original) {
        return !this.appletrain$shouldSuppressKey() && original;
    }
}
