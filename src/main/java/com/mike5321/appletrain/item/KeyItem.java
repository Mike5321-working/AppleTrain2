package com.mike5321.appletrain.item;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.util.AdventureUsable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public class KeyItem extends Item implements AdventureUsable {
    public KeyItem(Properties properties) {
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
                ItemStack mainHandStack = player.getMainHandItem();
                ItemLore loreComponent = mainHandStack.get(DataComponents.LORE);
                if (loreComponent != null) {
                    List<Component> lines = loreComponent.lines();
                    if (lines == null || lines.isEmpty()) {
                        return InteractionResult.PASS;
                    }
                    // Sneaking creative player with key sets the door to require a key with the same name
                    if (player.isCreative() && player.isShiftKeyDown()) {
                        String roomName = lines.getFirst().getString();
                        entity.setKeyName(roomName);
                        entity.sync();
                        return InteractionResult.SUCCESS;
                    }
                }
            }
            return InteractionResult.PASS;
        }
        return super.useOn(context);
    }
}
