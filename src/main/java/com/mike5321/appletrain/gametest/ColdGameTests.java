package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.HeatField;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.HeatSources;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ColdGameTests {
    private ColdGameTests() {
    }

    @GameTest(template = "empty", batch = "cold_air")
    public static void wallsAndDoorways(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos wall = helper.absolutePos(new BlockPos(1, 2, 4));
        AABB area = new AABB(wall).inflate(1);
        // Enclose a one-cell-wide airway so heat cannot take an alternate path.
        for (BlockPos pos : BlockPos.betweenClosed(wall.offset(0, -1, -1), wall.offset(6, 1, 1))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int i = 1; i < 6; i++) {
            level.setBlock(wall.east(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        var sources = level.getData(ModAttachments.HEAT_SOURCES);
        sources.toggleEmbedded(wall, level.getBlockState(wall), Direction.EAST);
        HeatField open = HeatField.sample(level, area);
        helper.assertTrue(open.at(wall.east()) == HeatField.SOURCE_HEAT, "Clicked side must receive full heat");
        helper.assertTrue(open.at(wall.west()) == 0, "Heater must not radiate out the back of the wall");
        BlockPos door = wall.east(3);
        BlockPos corridor = door.east();
        helper.assertTrue(open.at(corridor) > HeatField.RESIDUAL_HEAT && open.at(corridor) < open.at(wall.east()),
                "Heat falls with travel through air");
        level.setBlock(door, Blocks.OAK_SLAB.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.assertTrue(HeatField.sample(level, area).at(corridor) == open.at(corridor),
                "An open space above a half-block should carry air");
        BlockState panel = ModBlocks.ANTHRACITE_STEEL_PANEL.get().defaultBlockState();
        level.setBlock(door, panel.setValue(BlockStateProperties.NORTH, true), Block.UPDATE_CLIENTS);
        helper.assertTrue(HeatField.sample(level, area).at(corridor) == open.at(corridor),
                "Air should travel along a steel panel");
        level.setBlock(door, panel.setValue(BlockStateProperties.WEST, true), Block.UPDATE_CLIENTS);
        helper.assertTrue(HeatField.sample(level, area).at(corridor) == 0, "Air crossed a steel panel");
        for (Block block : new Block[]{Blocks.STONE, Blocks.GLASS, Blocks.GLASS_PANE, ModBlocks.SMALL_WOOD_DOOR.get()}) {
            level.setBlock(door, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            helper.assertTrue(HeatField.sample(level, area).at(corridor) == 0, "Heat crossed " + block);
        }
        BlockState opened = ModBlocks.SMALL_WOOD_DOOR.get().defaultBlockState().setValue(BlockStateProperties.OPEN, true);
        level.setBlock(door, opened, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        int leak = HeatField.sample(level, area).at(corridor);
        helper.assertTrue(leak > 0 && leak <= HeatField.RESIDUAL_HEAT, "An open door should leak only residual heat");
        level.setBlock(door, opened.setValue(BlockStateProperties.OPEN, false), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.assertTrue(HeatField.sample(level, area).at(corridor) == 0, "Closing the door must stop the leak");
        // Give air a second, longer route around the obstruction.
        for (int i = -1; i <= 1; i++) {
            level.setBlock(door.east(i).above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            level.setBlock(door.east(i).above(2), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        level.setBlock(door, Blocks.BOOKSHELF.defaultBlockState(), Block.UPDATE_CLIENTS);
        int around = HeatField.sample(level, area).at(corridor);
        helper.assertTrue(around == open.at(corridor) - 2, "A detour over furniture should cost two extra steps");
        level.setBlock(wall, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(wall, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.assertFalse(HeatField.sample(level, area).enabled(), "Replacing the host must drop the heater");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "cold_editor")
    public static void embedWithoutReplacingContainer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(4, 1, 4));
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(pos);
        chest.setItem(0, new ItemStack(Items.APPLE));
        Player editor = new Player(level, pos, 0, new GameProfile(UUID.randomUUID(), "HeatEditor")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return true; }
            @Override public boolean canUseGameMasterBlocks() { return true; }
        };
        editor.getAbilities().instabuild = true;
        ItemStack stack = new ItemStack(ModBlocks.HEAT_SOURCE.get());
        editor.setItemInHand(InteractionHand.MAIN_HAND, stack);
        UseOnContext click = new UseOnContext(editor, InteractionHand.MAIN_HAND,
                new BlockHitResult(pos.getCenter().relative(Direction.UP, 0.5), Direction.UP, pos, false));
        helper.assertTrue(stack.onItemUseFirst(click).consumesAction(), "The heater must handle the click before the chest");
        helper.assertTrue(chest == level.getBlockEntity(pos) && chest.getItem(0).is(Items.APPLE), "Embedding changed chest contents");
        var sources = level.getData(ModAttachments.HEAT_SOURCES);
        var saved = sources.serializeNBT(level.registryAccess());
        HeatSources loaded = new HeatSources();
        loaded.deserializeNBT(level.registryAccess(), saved);
        helper.assertTrue(loaded.serializeNBT(level.registryAccess()).equals(saved), "Heater data failed to round-trip");
        helper.assertTrue(HeatField.sample(level, new AABB(pos)).at(pos.above()) == HeatField.SOURCE_HEAT,
                "Embedded chest should heat the air above it");
        stack.onItemUseFirst(click);
        helper.assertFalse(HeatField.sample(level, new AABB(pos)).enabled(), "Second click should remove heater");
        editor.setShiftKeyDown(true);
        helper.assertFalse(stack.onItemUseFirst(click).consumesAction(), "Sneak-click should use regular placement");
        stack.useOn(click);
        helper.assertTrue(level.getBlockState(pos.above()).is(ModBlocks.HEAT_SOURCE.get()), "Sneak-click should place separately");
        helper.assertTrue(level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty(),
                "Standalone source must not collide");
        helper.assertTrue(HeatField.sample(level, new AABB(pos.above())).at(pos.above()) == HeatField.SOURCE_HEAT,
                "Standalone heater missing from heat field");
        level.removeBlock(pos.above(), false);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "cold_curve")
    public static void coldBoundaries(GameTestHelper helper) {
        helper.assertTrue(ColdExposure.next(0, 0, false) == 0.5f && ColdExposure.next(0, 0, true) == 1,
                "Wind should double unheated cooling");
        helper.assertTrue(ColdExposure.next(100, 0, false) == 100 && ColdExposure.next(0, 12, false) == 0,
                "Cold must be bounded");
        helper.assertTrue(ColdExposure.next(50, 12, false) < ColdExposure.next(50, 5, false)
                && ColdExposure.next(50, 5, false) < 50 && ColdExposure.next(50, 4, false) > 50,
                "Warm rooms recover faster near a heater, while leaked heat only slows cooling");
        helper.assertTrue(ColdExposure.speedPenalty(59.9f) == 0 && ColdExposure.speedPenalty(60) == 0.10
                && ColdExposure.speedPenalty(80) == 0.30, "Wrong movement penalties");
        helper.succeed();
    }
}
