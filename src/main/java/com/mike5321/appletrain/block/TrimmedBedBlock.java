package com.mike5321.appletrain.block;

import com.mike5321.appletrain.blockentity.TrimmedBedBlockEntity;
import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.apache.commons.lang3.ArrayUtils;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public class TrimmedBedBlock extends BedBlock {
    public static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 8, 16);

    public TrimmedBedBlock(Properties properties) {
        super(DyeColor.WHITE, properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(PART, BedPart.FOOT).setValue(OCCUPIED, false));
    }

    @Nullable
    public static Direction getBedOrientation(BlockGetter level, BlockPos pos) {
        BlockState blockState = level.getBlockState(pos);
        return blockState.getBlock() instanceof TrimmedBedBlock ? blockState.getValue(FACING) : null;
    }

    private static Direction getNeighbourDirection(BedPart part, Direction direction) {
        return part == BedPart.FOOT ? direction : direction.getOpposite();
    }

    private static boolean isBunkBed(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos.below()).getBlock() instanceof TrimmedBedBlock;
    }

    public static Optional<Vec3> findStandUpPosition(EntityType<?> type, CollisionGetter level, BlockPos pos, Direction bedDirection, float spawnAngle) {
        Direction direction = bedDirection.getClockWise();
        Direction direction2 = direction.isFacingAngle(spawnAngle) ? direction.getOpposite() : direction;
        if (TrimmedBedBlock.isBunkBed(level, pos)) {
            return TrimmedBedBlock.findBunkBedStandUpPosition(type, level, pos, bedDirection, direction2);
        }
        int[][] offsets = TrimmedBedBlock.bedStandUpOffsets(bedDirection, direction2);
        Optional<Vec3> optional = TrimmedBedBlock.findStandUpPositionAtOffset(type, level, pos, offsets, true);
        if (optional.isPresent()) {
            return optional;
        }
        return TrimmedBedBlock.findStandUpPositionAtOffset(type, level, pos, offsets, false);
    }

    private static Optional<Vec3> findBunkBedStandUpPosition(EntityType<?> type, CollisionGetter level, BlockPos pos, Direction bedDirection, Direction respawnDirection) {
        int[][] around = TrimmedBedBlock.bedSurroundStandUpOffsets(bedDirection, respawnDirection);
        Optional<Vec3> optional = TrimmedBedBlock.findStandUpPositionAtOffset(type, level, pos, around, true);
        if (optional.isPresent()) {
            return optional;
        }
        BlockPos belowPos = pos.below();
        Optional<Vec3> optional2 = TrimmedBedBlock.findStandUpPositionAtOffset(type, level, belowPos, around, true);
        if (optional2.isPresent()) {
            return optional2;
        }
        int[][] onBed = TrimmedBedBlock.bedAboveStandUpOffsets(bedDirection);
        Optional<Vec3> optional3 = TrimmedBedBlock.findStandUpPositionAtOffset(type, level, pos, onBed, true);
        if (optional3.isPresent()) {
            return optional3;
        }
        Optional<Vec3> optional4 = TrimmedBedBlock.findStandUpPositionAtOffset(type, level, pos, around, false);
        if (optional4.isPresent()) {
            return optional4;
        }
        Optional<Vec3> optional5 = TrimmedBedBlock.findStandUpPositionAtOffset(type, level, belowPos, around, false);
        if (optional5.isPresent()) {
            return optional5;
        }
        return TrimmedBedBlock.findStandUpPositionAtOffset(type, level, pos, onBed, false);
    }

    private static Optional<Vec3> findStandUpPositionAtOffset(EntityType<?> type, CollisionGetter level, BlockPos pos, int[][] possibleOffsets, boolean ignoreInvalidPos) {
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (int[] offset : possibleOffsets) {
            mutable.set(pos.getX() + offset[0], pos.getY(), pos.getZ() + offset[1]);
            Vec3 vec3 = DismountHelper.findSafeDismountLocation(type, level, mutable, ignoreInvalidPos);
            if (vec3 == null) {
                continue;
            }
            return Optional.of(vec3);
        }
        return Optional.empty();
    }

    private static int[][] bedStandUpOffsets(Direction bedDirection, Direction respawnDirection) {
        return ArrayUtils.addAll(TrimmedBedBlock.bedSurroundStandUpOffsets(bedDirection, respawnDirection), TrimmedBedBlock.bedAboveStandUpOffsets(bedDirection));
    }

    private static int[][] bedSurroundStandUpOffsets(Direction bedDirection, Direction respawnDirection) {
        return new int[][]{
                {respawnDirection.getStepX(), respawnDirection.getStepZ()},
                {respawnDirection.getStepX() - bedDirection.getStepX(), respawnDirection.getStepZ() - bedDirection.getStepZ()},
                {respawnDirection.getStepX() - bedDirection.getStepX() * 2, respawnDirection.getStepZ() - bedDirection.getStepZ() * 2},
                {-bedDirection.getStepX() * 2, -bedDirection.getStepZ() * 2},
                {-respawnDirection.getStepX() - bedDirection.getStepX() * 2, -respawnDirection.getStepZ() - bedDirection.getStepZ() * 2},
                {-respawnDirection.getStepX() - bedDirection.getStepX(), -respawnDirection.getStepZ() - bedDirection.getStepZ()},
                {-respawnDirection.getStepX(), -respawnDirection.getStepZ()},
                {-respawnDirection.getStepX() + bedDirection.getStepX(), -respawnDirection.getStepZ() + bedDirection.getStepZ()},
                {bedDirection.getStepX(), bedDirection.getStepZ()},
                {respawnDirection.getStepX() + bedDirection.getStepX(), respawnDirection.getStepZ() + bedDirection.getStepZ()}
        };
    }

    private static int[][] bedAboveStandUpOffsets(Direction bedDirection) {
        return new int[][]{{0, 0}, {-bedDirection.getStepX(), -bedDirection.getStepZ()}};
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.CONSUME;
        }
        if (!player.isCreative() && player.getItemInHand(InteractionHand.MAIN_HAND).is(ModItems.SCORPION.get())) {
            TrimmedBedBlockEntity blockEntity = null;
            if (level.getBlockEntity(pos) instanceof TrimmedBedBlockEntity firstBlockEntity) {
                if (level.getBlockState(pos).getValue(PART) == BedPart.HEAD) {
                    blockEntity = firstBlockEntity;
                } else {
                    BlockPos headPos = pos.relative(level.getBlockState(pos).getValue(FACING));
                    if (level.getBlockEntity(headPos) instanceof TrimmedBedBlockEntity foundBlockEntity) {
                        blockEntity = foundBlockEntity;
                    }
                }
            }

            if (blockEntity != null && !blockEntity.hasScorpion()) {
                blockEntity.setHasScorpion(true, player.getUUID());
                player.getItemInHand(InteractionHand.MAIN_HAND).shrink(1);
                return InteractionResult.SUCCESS;
            }
        }

        if (state.getValue(PART) != BedPart.HEAD) {
            pos = pos.relative(state.getValue(FACING));
            state = level.getBlockState(pos);
            if (!state.is(this)) {
                return InteractionResult.CONSUME;
            }
        }

        if (state.getValue(OCCUPIED)) {
            if (!this.kickPlayersOutOfBed(level, pos)) {
                player.displayClientMessage(Component.translatable("block.minecraft.bed.occupied"), true);
            }
            return InteractionResult.SUCCESS;
        } else {
            player.startSleepInBed(pos).ifLeft(problem -> {
                if (problem.getMessage() != null) {
                    player.displayClientMessage(problem.getMessage(), true);
                }
            });
            return InteractionResult.SUCCESS;
        }
    }

    private boolean kickPlayersOutOfBed(Level level, BlockPos pos) {
        List<Player> list = level.getEntitiesOfClass(Player.class, new AABB(pos), LivingEntity::isSleeping);
        if (list.isEmpty()) {
            return false;
        }
        list.getFirst().stopSleeping();
        return true;
    }

    @Override
    public @Nullable <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (!level.isClientSide || !type.equals(ModBlockEntities.TRIMMED_BED.get())) {
            return null;
        }
        return TrimmedBedBlockEntity::clientTick;
    }

    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, float fallDistance) {
        super.fallOn(level, state, pos, entity, fallDistance * 0.5f);
    }

    @Override
    public void updateEntityAfterFallOn(BlockGetter level, Entity entity) {
        if (entity.isSuppressingBounce()) {
            super.updateEntityAfterFallOn(level, entity);
        } else {
            this.bounceUp(entity);
        }
    }

    private void bounceUp(Entity entity) {
        Vec3 vec3 = entity.getDeltaMovement();
        if (vec3.y < 0.0) {
            double d = entity instanceof LivingEntity ? 1.0 : 0.8;
            entity.setDeltaMovement(vec3.x, -vec3.y * (double) 0.66f * d, vec3.z);
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == TrimmedBedBlock.getNeighbourDirection(state.getValue(PART), state.getValue(FACING))) {
            if (neighborState.is(this) && neighborState.getValue(PART) != state.getValue(PART)) {
                return state.setValue(OCCUPIED, neighborState.getValue(OCCUPIED));
            }
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative()) {
            BedPart bedPart = state.getValue(PART);
            if (bedPart == BedPart.FOOT) {
                BlockPos headPos = pos.relative(getNeighbourDirection(bedPart, state.getValue(FACING)));
                BlockState headState = level.getBlockState(headPos);
                if (headState.is(this) && headState.getValue(PART) == BedPart.HEAD) {
                    level.setBlock(headPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                    level.levelEvent(player, LevelEvent.PARTICLES_DESTROY_BLOCK, headPos, Block.getId(headState));
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction direction = context.getHorizontalDirection();
        BlockPos pos = context.getClickedPos();
        BlockPos headPos = pos.relative(direction);
        Level level = context.getLevel();
        if (level.getBlockState(headPos).canBeReplaced(context) && level.getWorldBorder().isWithinBounds(headPos)) {
            return this.defaultBlockState().setValue(FACING, direction);
        }
        return null;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, OCCUPIED);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            BlockPos headPos = pos.relative(state.getValue(FACING));
            level.setBlock(headPos, state.setValue(PART, BedPart.HEAD), Block.UPDATE_ALL);
            level.blockUpdated(pos, Blocks.AIR);
            state.updateNeighbourShapes(level, pos, Block.UPDATE_ALL);
        }
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TrimmedBedBlockEntity(ModBlockEntities.TRIMMED_BED.get(), pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }
}
