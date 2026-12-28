package com.mike5321.appletrain.item;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.util.AdventureUsable;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.NotNull;

public class LockpickItem extends Item implements AdventureUsable {
    public LockpickItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return super.useOn(context);
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);

        if (state.getBlock() instanceof SmallDoorBlock) {
            BlockPos lowerPos = state.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
            if (level.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity entity) {
                if (player.isShiftKeyDown()) {
                    if (!level.isClientSide) {
                        entity.jam();
                        SmallDoorBlockEntity neighborDoorEntity = SmallDoorBlock.getNeighborDoorEntity(state, level, lowerPos);
                        if (neighborDoorEntity != null) {
                            neighborDoorEntity.jam();
                        }

                        if (!player.isCreative()) {
                            int cooldown = GameplayHooks.getItemCooldownTicks(this);
                            if (cooldown > 0) {
                                player.getCooldowns().addCooldown(this, cooldown);
                            }
                        }

                        level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                ModSounds.ITEM_LOCKPICK_DOOR.get(), SoundSource.BLOCKS, 1f, 1f);
                    }
                    return InteractionResult.sidedSuccess(level.isClientSide);
                }
            }
            return InteractionResult.PASS;
        }
        return super.useOn(context);
    }
}
