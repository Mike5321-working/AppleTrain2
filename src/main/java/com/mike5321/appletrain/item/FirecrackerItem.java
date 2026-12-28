package com.mike5321.appletrain.item;

import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.util.AdventureUsable;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

public class FirecrackerItem extends Item implements AdventureUsable {
    public FirecrackerItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResult useOn(@NotNull UseOnContext context) {
        if (context.getClickedFace().equals(Direction.UP)) {
            Player player = context.getPlayer();
            if (player == null) {
                return InteractionResult.PASS;
            }
            Level level = player.level();
            if (!level.isClientSide) {
                FirecrackerEntity firecracker = ModEntities.FIRECRACKER.get().create(level);
                if (firecracker != null) {
                    Vec3 spawnPos = context.getClickLocation();
                    firecracker.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
                    firecracker.setYRot(player.getYHeadRot());
                    level.addFreshEntity(firecracker);
                    if (!player.isCreative()) {
                        player.getItemInHand(context.getHand()).shrink(1);
                    }
                }
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
}
