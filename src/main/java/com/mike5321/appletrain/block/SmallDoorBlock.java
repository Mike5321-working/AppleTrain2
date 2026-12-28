package com.mike5321.appletrain.block;

import com.mike5321.appletrain.blockentity.DoorBlockEntity;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.function.Supplier;

public class SmallDoorBlock extends DoorPartBlock {
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    protected static final VoxelShape X_SHAPE = Block.box(7, 0, 0, 9, 16, 16);
    protected static final VoxelShape Z_SHAPE = Block.box(0, 0, 7, 16, 16, 9);
    private static final VoxelShape[] SHAPES = createShapes();
    private final Supplier<BlockEntityType<SmallDoorBlockEntity>> typeSupplier;

    public SmallDoorBlock(Supplier<BlockEntityType<SmallDoorBlockEntity>> typeSupplier, Properties properties) {
        super(properties);
        this.registerDefaultState(super.defaultBlockState().setValue(HALF, DoubleBlockHalf.LOWER));
        this.typeSupplier = typeSupplier;
    }

    private static VoxelShape[] createShapes() {
        VoxelShape[] shapes = new VoxelShape[16];
        VoxelShape lowerXShape = Block.box(7, 0, 0, 9, 32, 16);
        VoxelShape lowerZShape = Block.box(0, 0, 7, 16, 32, 9);
        VoxelShape upperXShape = Block.box(7, -16, 0, 9, 16, 16);
        VoxelShape upperZShape = Block.box(0, -16, 7, 16, 16, 9);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            int id = direction.get2DDataValue();
            boolean xAxis = direction.getAxis() == Direction.Axis.X;
            shapes[id] = xAxis ? lowerXShape : lowerZShape;
            shapes[id + 4] = xAxis ? upperXShape : upperZShape;
            Vector3f offset = direction.getClockWise().step().mul(7);
            AABB box = new AABB(7, 0, 7, 9, 32, 9).move(offset.x, offset.y, offset.z);
            shapes[id + 8] = Block.box(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            shapes[id + 12] = Block.box(box.minX, box.minY - 16, box.minZ, box.maxX, box.maxY - 16, box.maxZ);
        }
        return shapes;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        DoubleBlockHalf half = state.getValue(HALF);
        if (direction == half.getDirectionToOther()
                && (!neighborState.is(this)
                || neighborState.getValue(FACING) != state.getValue(FACING)
                || neighborState.getValue(HALF) != half.getOtherHalf())) {
            return Blocks.AIR.defaultBlockState();
        }
        return state;
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState placementState = super.getStateForPlacement(context);
        if (placementState == null) {
            return null;
        }
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        return pos.getY() < level.getMaxBuildHeight() - 1 && level.getBlockState(pos.above()).canBeReplaced(context) ? placementState : null;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (context.equals(CollisionContext.empty())) {
            return this.getShapeForState(state);
        }
        boolean lower = state.getValue(HALF) == DoubleBlockHalf.LOWER;
        boolean open = state.getValue(OPEN);
        return SHAPES[state.getValue(FACING).get2DDataValue() + (lower ? 0 : 4) + (open ? 8 : 0)];
    }

    @Override
    protected VoxelShape getShapeForState(BlockState state) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X ? X_SHAPE : Z_SHAPE;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(HALF);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? this.typeSupplier.get().create(pos, state) : null;
    }

    @Override
    public @Nullable <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? super.getTicker(level, state, type) : null;
    }

    @Override
    protected BlockEntityType<? extends DoorBlockEntity> getBlockEntityType() {
        return this.typeSupplier.get();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos lowerPos = state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
        if (level.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity entity) {
            if (entity.isBlasted()) {
                return InteractionResult.PASS;
            }

            if (player.isCreative() || GameplayHooks.canOpenLockedDoor(player)) {
                return open(state, level, entity, lowerPos);
            } else {
                boolean requiresKey = !entity.getKeyName().isEmpty();
                boolean hasLockpick = player.getMainHandItem().is(ModItems.LOCKPICK.get());
                boolean jammed = entity.isJammed();

                if (entity.isOpen()) {
                    return open(state, level, entity, lowerPos);
                } else if (requiresKey && !jammed) {
                    if (player.getMainHandItem().is(ModItems.CROWBAR.get())) {
                        return InteractionResult.FAIL;
                    }
                    if (player.getMainHandItem().is(ModItems.KEY.get()) || hasLockpick) {
                        ItemLore lore = player.getMainHandItem().get(DataComponents.LORE);
                        boolean isRightKey = lore != null && !lore.lines().isEmpty() && lore.lines().getFirst().getString().equals(entity.getKeyName());
                        if (isRightKey || hasLockpick) {
                            if (isRightKey) {
                                level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                        ModSounds.ITEM_KEY_DOOR.get(), SoundSource.BLOCKS, 1f, 1f);
                            }
                            if (hasLockpick) {
                                level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                        ModSounds.ITEM_LOCKPICK_DOOR.get(), SoundSource.BLOCKS, 1f, 1f);
                            }
                            return open(state, level, entity, lowerPos);
                        } else {
                            if (!level.isClientSide) {
                                level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                        ModSounds.BLOCK_DOOR_LOCKED.get(), SoundSource.BLOCKS, 1f, 1f);
                                player.displayClientMessage(Component.translatable("tip.door.requires_different_key"), true);
                            }
                            return InteractionResult.FAIL;
                        }
                    }

                    if (!level.isClientSide) {
                        level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                ModSounds.BLOCK_DOOR_LOCKED.get(), SoundSource.BLOCKS, 1f, 1f);
                        player.displayClientMessage(Component.translatable("tip.door.requires_key"), true);
                    }
                    return InteractionResult.FAIL;
                } else {
                    if (jammed) {
                        if (!level.isClientSide) {
                            level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                    ModSounds.BLOCK_DOOR_LOCKED.get(), SoundSource.BLOCKS, 1f, 1f);
                            player.displayClientMessage(Component.translatable("tip.door.jammed"), true);
                        }
                    } else {
                        return open(state, level, entity, lowerPos);
                    }
                }
            }
        }
        return InteractionResult.PASS;
    }

    static @NotNull InteractionResult open(BlockState state, Level level, SmallDoorBlockEntity entity, BlockPos lowerPos) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        toggleDoor(state, level, entity, lowerPos);
        return InteractionResult.CONSUME;
    }

    public static void toggleDoor(BlockState state, Level level, SmallDoorBlockEntity entity, BlockPos lowerPos) {
        entity.toggle(false);
        SmallDoorBlockEntity neighborDoorEntity = getNeighborDoorEntity(state, level, lowerPos);
        if (neighborDoorEntity != null) {
            neighborDoorEntity.toggle(true);
        }
    }

    public static SmallDoorBlockEntity getNeighborDoorEntity(BlockState state, Level level, BlockPos lowerPos) {
        Direction facing = state.getValue(FACING);
        BlockPos neighborPos = lowerPos.relative(facing.getCounterClockWise());
        BlockState neighborState = level.getBlockState(neighborPos);
        if (neighborState.is(state.getBlock())
                && neighborState.getValue(FACING).getOpposite() == facing
                && level.getBlockEntity(neighborPos) instanceof SmallDoorBlockEntity neighborEntity) {
            return neighborEntity;
        }
        return null;
    }
}
