package com.mike5321.appletrain.block;

import com.mike5321.appletrain.state.ModAttachments;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class TelephoneBlock extends HorizontalDirectionalBlock implements CrosshairEnabling {
    public static final MapCodec<TelephoneBlock> CODEC = simpleCodec(TelephoneBlock::new);
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    private static final VoxelShape NORTH = Shapes.or(
            box(2, 0, 2, 14, 1, 14), box(1, 1, 1, 15, 5, 15),
            box(4, 5, 2, 12, 6, 9), box(2, 5, 9, 14, 7, 15),
            box(0, 7, 10, 5, 12, 15), box(11, 7, 10, 16, 12, 15),
            box(3, 10, 11, 13, 13, 14), box(0, 1, 11, 1, 7, 12),
            box(0, 1, 5, 1, 2, 11), box(0, 2, 5, 1, 4, 6));
    private static final VoxelShape EAST = clockwise(NORTH);
    private static final VoxelShape SOUTH = clockwise(EAST);
    private static final VoxelShape WEST = clockwise(SOUTH);

    private static VoxelShape clockwise(VoxelShape shape) {
        VoxelShape result = Shapes.empty();
        for (var part : shape.toAabbs()) {
            result = Shapes.or(result, Shapes.box(1 - part.maxZ, part.minY, part.minX,
                    1 - part.minZ, part.maxY, part.maxX));
        }
        return result;
    }

    public TelephoneBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(LIT, false));
    }

    @Override
    protected MapCodec<TelephoneBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> NORTH;
            case EAST -> EAST;
            case WEST -> WEST;
            default -> SOUTH;
        };
    }

    @Override
    public boolean shouldShowCrosshair(Level level, BlockState state, BlockHitResult hit) {
        return true;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (level instanceof ServerLevel server && !old.is(this)) {
            server.getData(ModAttachments.TELEPHONES).numberAt(pos);
            if (state.getValue(LIT)) {
                server.scheduleTick(pos, this, 1);
            }
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (level instanceof ServerLevel server && !next.is(this)) {
            server.getData(ModAttachments.TELEPHONES).remove(pos);
        }
        super.onRemove(state, level, pos, next, moved);
    }

    // A saved chunk may be reloaded after its call has ended (or the server restarted).
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(LIT)) {
            if (level.getData(ModAttachments.TELEPHONES).isBusy(pos)) {
                level.scheduleTick(pos, this, 20);
            } else {
                level.setBlock(pos, state.setValue(LIT, false), UPDATE_CLIENTS);
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer user) {
            level.getData(ModAttachments.TELEPHONES).use(user, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
