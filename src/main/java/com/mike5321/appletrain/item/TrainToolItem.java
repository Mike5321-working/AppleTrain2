package com.mike5321.appletrain.item;

import com.mike5321.appletrain.train.TrainConsole;
import com.mike5321.appletrain.train.Workshop;
import com.mike5321.appletrain.train.Yard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

/** Stage- and category-specific right-click tool that opens its dedicated train/map UI. */
public class TrainToolItem extends Item {
    private final String toolId;
    private final boolean workshopPicker;

    public TrainToolItem(String toolId, boolean workshopPicker, Properties properties) {
        super(properties);
        this.toolId = toolId;
        this.workshopPicker = workshopPicker;
    }

    public String toolId() {
        return toolId;
    }

    public boolean isWorkshopPicker() {
        return workshopPicker;
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(@NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (Yard.isolated(level)) {
            if (!level.isClientSide && player instanceof ServerPlayer sp && ("dispatch".equals(toolId) || "yard".equals(toolId))) {
                TrainConsole.openTool(sp, toolId, false);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            TrainConsole.openTool(sp, toolId, player.isShiftKeyDown());
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public @NotNull InteractionResult useOn(@NotNull UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (workshopPicker && Workshop.is(level)) {
            // In-workshop block picking is handled directly by Workshop's RightClickBlock listener.
            return InteractionResult.SUCCESS;
        }
        if (Yard.isolated(level)) {
            if (!level.isClientSide && player instanceof ServerPlayer sp && ("dispatch".equals(toolId) || "yard".equals(toolId))) {
                TrainConsole.openTool(sp, toolId, false);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            TrainConsole.openTool(sp, toolId, player.isShiftKeyDown());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
