package com.mike5321.appletrain.command;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.NotNull;

public final class UpdateDoorsCommand {
    private UpdateDoorsCommand() {
    }

    public static void register(@NotNull CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:updateDoors")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> {
                            CommandSourceStack source = context.getSource();
                            ServerPlayer player = source.getPlayerOrException();
                            ServerLevel level = source.getLevel();
                            BlockPos playerPos = player.blockPosition();
                            BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
                            int updated = 0;

                            for (int x = -250; x <= 250; x++) {
                                for (int y = -10; y <= 10; y++) {
                                    for (int z = -250; z <= 250; z++) {
                                        mutable.set(playerPos.getX() + x, playerPos.getY() + y, playerPos.getZ() + z);
                                        if (!level.isLoaded(mutable)) {
                                            continue;
                                        }
                                        BlockState blockState = level.getBlockState(mutable);
                                        if (blockState.getBlock() instanceof SmallDoorBlock
                                                && blockState.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.LOWER
                                                && level.getBlockEntity(mutable) instanceof SmallDoorBlockEntity entity) {
                                            SmallDoorBlock.toggleDoor(blockState, level, entity, mutable.immutable());
                                            updated++;
                                        }
                                    }
                                }
                            }
                            int total = updated;
                            source.sendSuccess(() -> Component.literal("Toggled " + total + " small door(s)."), true);
                            return total;
                        })
        );
    }
}
