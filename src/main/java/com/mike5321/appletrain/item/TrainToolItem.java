package com.mike5321.appletrain.item;

import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.train.TrainConsole;
import com.mike5321.appletrain.train.Workshop;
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

/** Unified train authoring item: Console UI opener or in-world Arena/Workshop Wand. */
public class TrainToolItem extends Item {
    public static final String MODE_READY_AREA = "ready_area";
    public static final String MODE_LOBBY = "lobby";
    public static final String MODE_TRAIN_ORIGIN = "train_origin";
    public static final String MODE_SELECT = "select";
    public static final String MODE_ANCHOR = "anchor";
    public static final String MODE_SPAWN = "spawn";
    public static final String MODE_MARKER = "marker";

    private final String toolId;
    private final boolean worldWand;

    public TrainToolItem(String toolId, boolean worldWand, Properties properties) {
        super(properties);
        this.toolId = toolId;
        this.worldWand = worldWand;
    }

    public String toolId() {
        return toolId;
    }

    public boolean isWorldWand() {
        return worldWand;
    }

    public static String overworldMode(ItemStack stack) {
        String raw = stack.get(ModDataComponents.WAND_MODE.get());
        if (MODE_LOBBY.equals(raw) || MODE_TRAIN_ORIGIN.equals(raw) || MODE_READY_AREA.equals(raw)) {
            return raw;
        }
        return MODE_READY_AREA;
    }

    public static void setOverworldMode(ItemStack stack, String mode) {
        stack.set(ModDataComponents.WAND_MODE.get(), mode);
    }

    public static String cycleOverworldMode(ItemStack stack, int delta) {
        String[] order = {MODE_READY_AREA, MODE_LOBBY, MODE_TRAIN_ORIGIN};
        String current = overworldMode(stack);
        int idx = 0;
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(current)) {
                idx = i;
                break;
            }
        }
        String next = order[Math.floorMod(idx + (delta >= 0 ? 1 : -1), order.length)];
        setOverworldMode(stack, next);
        return next;
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(@NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            TrainConsole.openTool(sp, toolId, player.isShiftKeyDown(), stack);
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
        if (worldWand && (Workshop.is(level) || level.dimension() == Level.OVERWORLD)) {
            // In-world block picking is handled directly by Workshop's RightClickBlock listener.
            return InteractionResult.SUCCESS;
        }
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            TrainConsole.openTool(sp, toolId, player.isShiftKeyDown(), context.getItemInHand());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
