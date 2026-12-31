package com.mike5321.appletrain.item;

import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;

import java.util.List;

public final class HeatSourceItem extends BlockItem {
    public HeatSourceItem(Block block, Properties properties) {
        super(block, properties);
    }

    // Run before cabinets, doors and seats can consume the click.
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return context.isSecondaryUseActive() ? InteractionResult.PASS : useOn(context);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.canUseGameMasterBlocks()) {
            return InteractionResult.FAIL;
        }
        if (context.isSecondaryUseActive()) {
            return super.useOn(context);
        }

        var level = context.getLevel();
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        if (state.isAir() || state.is(getBlock())) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            boolean added = level.getData(ModAttachments.HEAT_SOURCES)
                    .toggleEmbedded(pos, state, context.getClickedFace());
            player.displayClientMessage(Component.translatable(
                    added ? "heat.appletrain.embedded" : "heat.appletrain.removed"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("heat.appletrain.embed_tip").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("heat.appletrain.place_tip").withStyle(ChatFormatting.GRAY));
    }
}
