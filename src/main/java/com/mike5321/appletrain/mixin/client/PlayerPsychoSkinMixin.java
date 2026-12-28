package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;

/**
 * Handles player bat arm pose, note/psychosis arm pose substitution, and Psycho Mode skin/hand texture overrides.
 */
@Mixin(PlayerRenderer.class)
public class PlayerPsychoSkinMixin {
    @Unique
    private static final ResourceLocation PSYCHO_TEXTURE = AppleTrainMod.id("textures/entity/psycho.png");

    @Unique
    private static final ResourceLocation PSYCHO_THIN_TEXTURE = AppleTrainMod.id("textures/entity/psycho_thin.png");

    @Inject(method = "getArmPose", at = @At("TAIL"), cancellable = true)
    private static void appletrain$batArmPose(AbstractClientPlayer player, InteractionHand hand, CallbackInfoReturnable<HumanoidModel.ArmPose> cir) {
        if (player.getItemInHand(hand).is(ModItems.BAT.get())) {
            cir.setReturnValue(HumanoidModel.ArmPose.CROSSBOW_CHARGE);
        }
    }

    @ModifyExpressionValue(
            method = "getArmPose",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/player/AbstractClientPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"
            )
    )
    private static ItemStack appletrain$hideNoteAndApplyPsychosisPose(ItemStack original, AbstractClientPlayer player, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND) {
            if (original.is(ModItems.NOTE.get())) {
                return ItemStack.EMPTY;
            }
            PlayerMoodState mood = ClientStateCache.getLocalMood();
            if (mood != null && mood.isLowerThanMid()) {
                Map<UUID, ItemStack> psychosisItems = mood.getPsychosisItems();
                ItemStack fake = psychosisItems.get(player.getUUID());
                if (fake != null) {
                    return fake;
                }
            }
        }
        return original;
    }

    @Inject(
            method = "getTextureLocation(Lnet/minecraft/client/player/AbstractClientPlayer;)Lnet/minecraft/resources/ResourceLocation;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void appletrain$psychoSkinTexture(AbstractClientPlayer player, CallbackInfoReturnable<ResourceLocation> cir) {
        if (player.getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() > 0) {
            boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
            cir.setReturnValue(slim ? PSYCHO_THIN_TEXTURE : PSYCHO_TEXTURE);
        }
    }

    @ModifyVariable(method = "renderHand", at = @At("STORE"), ordinal = 0)
    private ResourceLocation appletrain$psychoArmTexture(ResourceLocation skinTexture, @Local(argsOnly = true) AbstractClientPlayer player) {
        if (player != null && player.getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() > 0) {
            boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
            return slim ? PSYCHO_THIN_TEXTURE : PSYCHO_TEXTURE;
        }
        return skinTexture;
    }
}
