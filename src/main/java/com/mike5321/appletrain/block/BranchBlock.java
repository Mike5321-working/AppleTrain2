package com.mike5321.appletrain.block;

import com.mike5321.appletrain.registry.ModBlockTags;
import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.Supplier;

public class BranchBlock extends PipeBlock {
    public static final MapCodec<BranchBlock> CODEC = simpleCodec(BranchBlock::new);
    public static final Map<Block, Supplier<? extends Block>> STRIPPED_BRANCHES = new Object2ObjectOpenHashMap<>();

    private final boolean flammable;

    public BranchBlock(Properties properties) {
        this(properties, false);
    }

    public BranchBlock(Properties properties, boolean flammable) {
        super(0.25f, properties);
        this.flammable = flammable;
        this.registerDefaultState(super.defaultBlockState()
                .setValue(NORTH, false)
                .setValue(EAST, false)
                .setValue(SOUTH, false)
                .setValue(WEST, false)
                .setValue(UP, false)
                .setValue(DOWN, false));
    }

    @Override
    protected MapCodec<? extends PipeBlock> codec() {
        return CODEC;
    }

    @Override
    public boolean isFlammable(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return this.flammable;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return this.flammable ? 20 : 0;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return this.flammable ? 5 : 0;
    }

    @Override
    @Nullable
    public BlockState getToolModifiedState(BlockState state, UseOnContext context, ItemAbility itemAbility, boolean simulate) {
        if (itemAbility == ItemAbilities.AXE_STRIP) {
            Supplier<? extends Block> stripped = STRIPPED_BRANCHES.get(this);
            if (stripped != null) {
                Block target = stripped.get();
                if (target instanceof BranchBlock) {
                    return target.withPropertiesOf(state);
                }
                return target.defaultBlockState();
            }
        }
        return super.getToolModifiedState(state, context, itemAbility, simulate);
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction side = context.getClickedFace();
        if (state != null) {
            return this.connectState(state
                    .setValue(PROPERTY_BY_DIRECTION.get(side), context.isSecondaryUseActive())
                    .setValue(PROPERTY_BY_DIRECTION.get(side.getOpposite()), true), pos, level);
        }
        return null;
    }

    public BlockState connectState(BlockState state, BlockPos pos, LevelAccessor level) {
        BlockState blockState = state;
        for (Direction direction : Direction.values()) {
            blockState = this.connectState(blockState, pos, level, direction);
        }
        return blockState;
    }

    public BlockState connectState(BlockState state, BlockPos pos, LevelAccessor level, Direction direction) {
        BlockState sideState = level.getBlockState(pos.relative(direction));
        if (!sideState.is(ModBlockTags.BRANCHES)) {
            return state;
        }
        BooleanProperty sideProperty = PROPERTY_BY_DIRECTION.get(direction.getOpposite());
        if (sideState.hasProperty(sideProperty) && sideState.getValue(sideProperty)) {
            return state.setValue(PROPERTY_BY_DIRECTION.get(direction), true);
        }
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return this.connectState(state, pos, level, direction);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Items.SHEARS)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        boolean success = false;
        Vec3 hitPos = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        Direction direction = null;
        if (hitPos.x < 0.25) direction = Direction.WEST;
        else if (hitPos.x > 0.75) direction = Direction.EAST;
        else if (hitPos.y < 0.25) direction = Direction.DOWN;
        else if (hitPos.y > 0.75) direction = Direction.UP;
        else if (hitPos.z < 0.25) direction = Direction.NORTH;
        else if (hitPos.z > 0.75) direction = Direction.SOUTH;
        if (direction != null) {
            BooleanProperty property = PROPERTY_BY_DIRECTION.get(direction);
            if (state.getValue(property)) {
                level.setBlock(pos, state.setValue(property, false), Block.UPDATE_ALL);
                BlockPos sidePos = pos.relative(direction);
                BlockState sideState = level.getBlockState(sidePos);
                BooleanProperty oppositeProperty = PROPERTY_BY_DIRECTION.get(direction.getOpposite());
                if (sideState.is(ModBlockTags.BRANCHES) && sideState.hasProperty(oppositeProperty) && sideState.getValue(oppositeProperty)) {
                    level.setBlock(sidePos, sideState.setValue(oppositeProperty, false), Block.UPDATE_ALL);
                }
                success = true;
            }
        }
        Direction side = hit.getDirection();
        BooleanProperty property = PROPERTY_BY_DIRECTION.get(side);
        if (!success && !state.getValue(property)) {
            level.setBlock(pos, state.setValue(property, true), Block.UPDATE_ALL);
            success = true;
        }
        if (success) {
            level.playSound(player, pos, SoundEvents.PUMPKIN_CARVE, SoundSource.BLOCKS, 1f, 1f);
            return ItemInteractionResult.SUCCESS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }
}
