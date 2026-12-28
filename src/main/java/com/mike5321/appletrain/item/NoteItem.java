package com.mike5321.appletrain.item;

import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.util.AdventureUsable;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

public class NoteItem extends Item implements AdventureUsable {
    public NoteItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(@NotNull Level level, Player player, InteractionHand hand) {
        if (level.isClientSide && player.isShiftKeyDown()) {
            ClientHooks.openNoteScreen(player);
        }
        return super.use(level, player, hand);
    }

    @Override
    public @NotNull InteractionResult useOn(@NotNull UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (!GameplayHooks.isPlayerNoteSet(player)) {
            player.displayClientMessage(Component.literal("I should write something first")
                    .withColor(Mth.hsvToRgb(0F, 1.0F, 0.6F)), true);
            return InteractionResult.PASS;
        }
        Level level = player.level();
        if (level.isClientSide) {
            return InteractionResult.PASS;
        }
        NoteEntity note = ModEntities.NOTE.get().create(level);
        if (note == null) {
            return InteractionResult.PASS;
        }

        switch (context.getClickedFace()) {
            case DOWN -> {
                return InteractionResult.PASS;
            }
            case UP -> note.setYRot(player.getYHeadRot());
            case NORTH, SOUTH, WEST, EAST -> note.setYRot(180f + (level.random.nextFloat() - 0.5f) * 30f);
        }

        Direction side = context.getClickedFace();
        note.setDirection(side);
        note.setLines(GameplayHooks.getPlayerNoteLines(player));
        Vec3 hitPos = context.getClickLocation()
                .add(context.getClickLocation().subtract(player.getEyePosition()).normalize().scale(-0.01f))
                .subtract(0, note.getBbHeight() / 2f, 0);
        note.setPos(hitPos.x, hitPos.y, hitPos.z);
        level.addFreshEntity(note);
        if (!player.isCreative()) {
            player.getItemInHand(context.getHand()).shrink(1);
        }
        return InteractionResult.SUCCESS;
    }
}
