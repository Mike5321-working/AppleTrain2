package com.mike5321.appletrain.item;

import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

public class GrenadeItem extends Item {
    public GrenadeItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(@NotNull Level level, @NotNull Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), ModSounds.ITEM_GRENADE_THROW.get(),
                SoundSource.NEUTRAL, 0.5F, 1.0F + (level.random.nextFloat() - 0.5f) / 10f);
        if (!level.isClientSide) {
            GrenadeEntity grenade = new GrenadeEntity(ModEntities.GRENADE.get(), level);
            grenade.setOwner(player);
            grenade.setPos(player.getX(), player.getEyeY() - 0.1, player.getZ());
            grenade.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 0.5F, 1.0F);
            level.addFreshEntity(grenade);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
        stack.consume(1, player);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
