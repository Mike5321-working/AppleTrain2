package com.mike5321.appletrain.item;

import com.mike5321.appletrain.blockentity.DoorBlockEntity;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.util.AdventureUsable;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.NotNull;

public class CrowbarItem extends Item implements AdventureUsable {
    public CrowbarItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockEntity entity = level.getBlockEntity(context.getClickedPos());
        if (!(entity instanceof DoorBlockEntity)) {
            entity = level.getBlockEntity(context.getClickedPos().below());
        }
        Player player = context.getPlayer();
        if (entity instanceof DoorBlockEntity door && !door.isBlasted() && player != null) {
            if (!level.isClientSide) {
                level.playSound(null, context.getClickedPos(), ModSounds.ITEM_CROWBAR_PRY.get(), SoundSource.BLOCKS, 2.5f, 1f);
                player.swing(InteractionHand.MAIN_HAND, true);

                if (!player.isCreative()) {
                    int cooldown = GameplayHooks.getItemCooldownTicks(this);
                    player.getCooldowns().addCooldown(this, cooldown > 0 ? cooldown : 200);
                }

                door.blast();
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useOn(context);
    }
}
