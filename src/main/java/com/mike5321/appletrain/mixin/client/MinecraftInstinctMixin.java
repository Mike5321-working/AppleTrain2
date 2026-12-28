package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Core client hooks on Minecraft for Instinct entity glowing, suppressing gun re-equip reset
 * on right-click, and locking hotbar number keys to the Bat while Psycho Mode is active.
 */
@Mixin(Minecraft.class)
public class MinecraftInstinctMixin {
    @Shadow
    @Nullable
    public LocalPlayer player;

    @ModifyReturnValue(method = "shouldEntityAppearGlowing", at = @At("RETURN"))
    private boolean appletrain$hasInstinctOutline(boolean original, @Local(argsOnly = true) Entity entity) {
        if (ClientStateCache.getInstinctHighlight(entity) != -1) {
            return true;
        }
        return original;
    }

    @WrapWithCondition(
            method = "startUseItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;itemUsed(Lnet/minecraft/world/InteractionHand;)V"
            )
    )
    private boolean appletrain$cancelGunUseEquipReset(ItemInHandRenderer instance, InteractionHand hand) {
        return this.player == null || !this.player.getItemInHand(hand).is(ModItemTags.GUNS);
    }

    @WrapOperation(
            method = "handleKeybinds",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/player/Inventory;selected:I",
                    opcode = Opcodes.PUTFIELD
            )
    )
    private void appletrain$lockBatSlotDuringPsycho(@NotNull Inventory instance, int value, Operation<Void> original) {
        int oldSlot = instance.selected;
        PlayerPsychoState psycho = instance.player.getData(ModAttachments.PLAYER_PSYCHO);
        if (psycho.getPsychoTicks() > 0
                && instance.getItem(oldSlot).is(ModItems.BAT.get())
                && !instance.getItem(value).is(ModItems.BAT.get())) {
            return;
        }
        original.call(instance, value);
    }
}
