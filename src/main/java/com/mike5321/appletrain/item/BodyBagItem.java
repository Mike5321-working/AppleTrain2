package com.mike5321.appletrain.item;

import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.game.GameplayHooks;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

public class BodyBagItem extends Item {
    public BodyBagItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity interactionTarget, InteractionHand usedHand) {
        if (com.mike5321.appletrain.game.GameFunctions.isPlayerDowned(player)) {
            return InteractionResult.PASS;
        }
        if (interactionTarget instanceof PlayerBodyEntity body) {
            body.discard();
            if (!player.level().isClientSide) {
                player.level().playSound(null, body.getX(), body.getY() + 0.1f, body.getZ(),
                        SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.5f,
                        1f + player.level().random.nextFloat() * 0.1f - 0.05f);
            }
            if (!player.isCreative()) {
                player.getItemInHand(usedHand).shrink(1);
                int cooldown = GameplayHooks.getItemCooldownTicks(this);
                if (cooldown > 0) {
                    player.getCooldowns().addCooldown(this, cooldown);
                }
            }
            return InteractionResult.SUCCESS;
        }
        if (interactionTarget instanceof Player downedVictim
                && com.mike5321.appletrain.game.GameFunctions.isPlayerDowned(downedVictim)) {
            if (!player.level().isClientSide) {
                com.mike5321.appletrain.game.GameFunctions.finishKillPlayer(
                        downedVictim, false, player, com.mike5321.appletrain.game.GameConstants.DeathReasons.GENERIC);
                player.level().playSound(null, downedVictim.getX(), downedVictim.getY() + 0.1f, downedVictim.getZ(),
                        SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.65f,
                        0.95f + player.level().random.nextFloat() * 0.1f);
            }
            if (!player.isCreative()) {
                player.getItemInHand(usedHand).shrink(1);
                int cooldown = GameplayHooks.getItemCooldownTicks(this);
                if (cooldown > 0) {
                    player.getCooldowns().addCooldown(this, cooldown);
                }
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
}
