package com.mike5321.appletrain.block;

import com.mike5321.appletrain.block.property.RailingShape;
import com.mike5321.appletrain.registry.ModProperties;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class DiagonalRailingBlock extends AbstractRailingBlock {
    public static final MapCodec<DiagonalRailingBlock> CODEC = simpleCodec(DiagonalRailingBlock::new);

    public static final BooleanProperty LEFT = ModProperties.LEFT;
    public static final EnumProperty<RailingShape> SHAPE = ModProperties.RAILING_SHAPE;

    protected static final VoxelShape NORTH_LEFT_SHAPE = createShape(16, 8, 2, 0, 0, 8, 0);
    protected static final VoxelShape NORTH_RIGHT_SHAPE = createShape(16, 8, 2, 8, 0, 0, 0);
    protected static final VoxelShape EAST_LEFT_SHAPE = createShape(16, 2, 8, 14, 0, 14, 8);
    protected static final VoxelShape EAST_RIGHT_SHAPE = createShape(16, 2, 8, 14, 8, 14, 0);
    protected static final VoxelShape SOUTH_LEFT_SHAPE = createShape(16, 8, 2, 8, 14, 0, 14);
    protected static final VoxelShape SOUTH_RIGHT_SHAPE = createShape(16, 8, 2, 0, 14, 8, 14);
    protected static final VoxelShape WEST_LEFT_SHAPE = createShape(16, 2, 8, 0, 8, 0, 0);
    protected static final VoxelShape WEST_RIGHT_SHAPE = createShape(16, 2, 8, 0, 0, 0, 8);

    public DiagonalRailingBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(super.defaultBlockState().setValue(LEFT, false).setValue(SHAPE, RailingShape.MIDDLE));
    }

    protected static VoxelShape createShape(int height, int sizeX, int sizeZ, int x1, int z1, int x2, int z2) {
        return Shapes.or(
                Block.box(x1, 0, z1, x1 + sizeX, height, z1 + sizeZ),
                Block.box(x2, -8, z2, x2 + sizeX, height - 8, z2 + sizeZ)
        );
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) {
            return null;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction facing = state.getValue(FACING);
        BlockState stateForStairsBelow = this.getPlacementStateForStairs(state, level.getBlockState(pos.below()));
        if (stateForStairsBelow != null) {
            boolean left = stateForStairsBelow.getValue(LEFT);
            BlockPos neighborPos = pos.relative(left ? facing.getCounterClockWise() : facing.getClockWise());
            return this.tryConnecting(stateForStairsBelow, level.getBlockState(neighborPos));
        }
        Direction left = facing.getCounterClockWise();
        state = state.setValue(SHAPE, RailingShape.BOTTOM);
        BlockState stateForStairsLeft = this.getPlacementStateForStairs(state, level.getBlockState(pos.relative(left)));
        if (stateForStairsLeft != null) {
            return stateForStairsLeft;
        }
        Direction right = facing.getClockWise();
        return this.getPlacementStateForStairs(state, level.getBlockState(pos.relative(right)));
    }

    @Nullable
    private BlockState getPlacementStateForStairs(BlockState state, BlockState stairsState) {
        Direction facing = state.getValue(FACING);
        if (stairsState.getBlock() instanceof StairBlock) {
            if (stairsState.getValue(StairBlock.HALF) == Half.TOP) {
                return null;
            }
            Direction stairsFacing = stairsState.getValue(StairBlock.FACING);
            StairsShape stairShape = stairsState.getValue(StairBlock.SHAPE);

            if (stairsFacing.getClockWise() == facing) {
                if (stairShape != StairsShape.INNER_RIGHT && stairShape != StairsShape.OUTER_LEFT) {
                    return state.setValue(LEFT, true);
                }
            } else if (stairsFacing.getCounterClockWise() == facing) {
                if (stairShape != StairsShape.INNER_LEFT && stairShape != StairsShape.OUTER_RIGHT) {
                    return state.setValue(LEFT, false);
                }
            } else if (stairsFacing == facing) {
                if (stairShape == StairsShape.OUTER_LEFT) {
                    return state.setValue(LEFT, true);
                } else if (stairShape == StairsShape.OUTER_RIGHT) {
                    return state.setValue(LEFT, false);
                }
            } else if (stairsFacing.getOpposite() == facing) {
                if (stairShape == StairsShape.INNER_LEFT) {
                    return state.setValue(LEFT, false);
                } else if (stairShape == StairsShape.INNER_RIGHT) {
                    return state.setValue(LEFT, true);
                }
            }
        } else if (stairsState.getBlock() instanceof TrimmedStairsBlock) {
            Direction stairsFacing = stairsState.getValue(TrimmedStairsBlock.FACING);
            if (stairsFacing.getClockWise() == facing) {
                return state.setValue(LEFT, false);
            } else if (stairsFacing.getCounterClockWise() == facing) {
                return state.setValue(LEFT, true);
            }
        }
        return null;
    }

    private BlockState tryConnecting(BlockState state, BlockState neighborState) {
        if (state.getValue(SHAPE) != RailingShape.MIDDLE) {
            return state;
        }
        Direction facing = state.getValue(FACING);
        boolean left = state.getValue(LEFT);
        if (neighborState.getBlock() instanceof RailingBlock && neighborState.getValue(FACING) == facing) {
            return state.setValue(SHAPE, RailingShape.TOP);
        } else if (neighborState.getBlock() instanceof RailingPostBlock && neighborState.getValue(FACING) == (left ? facing.getClockWise() : facing)) {
            return state.setValue(SHAPE, RailingShape.TOP);
        }
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        BlockState blockState = super.updateShape(state, direction, neighborState, level, pos, neighborPos);
        if (blockState == null) {
            return null;
        } else if (state.getValue(SHAPE) == RailingShape.MIDDLE) {
            Direction facing = state.getValue(FACING);
            boolean left = state.getValue(LEFT);
            if (neighborPos.equals(pos.relative(left ? facing.getCounterClockWise() : facing.getClockWise()))) {
                return this.tryConnecting(state, neighborState);
            }
        }
        return blockState;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (state.getValue(SHAPE) == RailingShape.BOTTOM) {
            return switch (state.getValue(FACING)) {
                case NORTH -> RailingBlock.NORTH_SHAPE;
                case EAST -> RailingBlock.EAST_SHAPE;
                case SOUTH -> RailingBlock.SOUTH_SHAPE;
                default -> RailingBlock.WEST_SHAPE;
            };
        } else if (state.getValue(LEFT)) {
            return switch (state.getValue(FACING)) {
                case NORTH -> NORTH_LEFT_SHAPE;
                case EAST -> EAST_LEFT_SHAPE;
                case SOUTH -> SOUTH_LEFT_SHAPE;
                default -> WEST_LEFT_SHAPE;
            };
        }
        return switch (state.getValue(FACING)) {
            case NORTH -> NORTH_RIGHT_SHAPE;
            case EAST -> EAST_RIGHT_SHAPE;
            case SOUTH -> SOUTH_RIGHT_SHAPE;
            default -> WEST_RIGHT_SHAPE;
        };
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.getShape(state, level, pos, context);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEFT, SHAPE);
        super.createBlockStateDefinition(builder);
    }
}
