package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.compat.voice.VoiceFilter;
import com.mike5321.appletrain.compat.voice.VoiceFilter.Path;
import com.mike5321.appletrain.compat.voice.VoiceOcclusion;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VoiceOcclusionGameTests {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private VoiceOcclusionGameTests() {}

    private static void door(ServerLevel level, BlockPos pos, Block block, Direction facing, boolean open) {
        BlockState state = block.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
                .setValue(BlockStateProperties.OPEN, open);
        level.setBlock(pos, state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), FLAGS);
        level.setBlock(pos.above(), state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), FLAGS);
    }

    @GameTest(template = "empty", batch = "voice_occlusion")
    public static void cabinDoors(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(4, 2, 4));
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
            for (Block block : new Block[]{Blocks.OAK_DOOR, Blocks.IRON_DOOR, Blocks.COPPER_DOOR,
                    ModBlocks.SMALL_GLASS_DOOR.get(), ModBlocks.SMALL_WOOD_DOOR.get(),
                    ModBlocks.ANTHRACITE_STEEL_DOOR.get(), ModBlocks.KHAKI_STEEL_DOOR.get(),
                    ModBlocks.MAROON_STEEL_DOOR.get(), ModBlocks.MUNTZ_STEEL_DOOR.get(),
                    ModBlocks.NAVY_STEEL_DOOR.get(), ModBlocks.COCKPIT_DOOR.get(), ModBlocks.METAL_SHEET_DOOR.get()}) {
                Vec3 center = pos.getCenter();
                Vec3 mouth = center.add(normal.scale(2));
                Vec3 near = center.subtract(normal);
                Vec3 far = center.subtract(normal.scale(3.5));
                door(level, pos, block, facing, false);
                Path close = new VoiceOcclusion(level, near).to(mouth);
                Path distant = new VoiceOcclusion(level, far).to(mouth);
                String description = block + " facing " + facing;
                helper.assertTrue(close.gain() > distant.gain() && close.gain() < 1, "Door seam " + description);
                helper.assertTrue(close.leak() > distant.leak(), "Audible detail near " + description);
                helper.assertTrue(close.equals(new VoiceOcclusion(level, near.add(0, 1, 0)).to(mouth.add(0, 1, 0))),
                        "Upper and lower halves disagree for " + description);
                int expected = block == ModBlocks.SMALL_GLASS_DOOR.get() ? 1950
                        : block == Blocks.OAK_DOOR || block == ModBlocks.SMALL_WOOD_DOOR.get() ? 1250 : 780;
                helper.assertTrue(distant.cutoffHz() == expected, "Material mismatch " + description);
                door(level, pos, block, facing, true);
                helper.assertTrue(new VoiceOcclusion(level, near).to(mouth) == Path.CLEAR, "Open " + description);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "voice_occlusion")
    public static void offsetDoorAndWalls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(4, 2, 4));
        Vec3 ear = pos.west().getCenter();
        Vec3 mouth = pos.east(3).south(2).getCenter().add(0, 0, .25);
        level.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), FLAGS);
        Path wall = new VoiceOcclusion(level, ear).to(mouth);
        helper.assertTrue(wall.gain() < .3, "Single wall should muffle speech");
        door(level, pos, ModBlocks.SMALL_WOOD_DOOR.get(), Direction.EAST, false);
        Path seam = new VoiceOcclusion(level, ear).to(mouth);
        helper.assertTrue(seam.gain() > wall.gain(), "A nearby closed door should leak sound off-axis");
        door(level, pos, ModBlocks.SMALL_WOOD_DOOR.get(), Direction.EAST, true);
        Path open = new VoiceOcclusion(level, ear).to(mouth);
        helper.assertTrue(open.gain() > seam.gain() && open.gain() < 1, "Clearer path around the corner");
        level.setBlock(pos.east().south(), Blocks.STONE.defaultBlockState(), FLAGS);
        helper.assertTrue(new VoiceOcclusion(level, ear).to(mouth).gain() <= wall.gain(),
                "An obstruction inside the room must block the detour");
        level.setBlock(pos.east().south(2), Blocks.STONE.defaultBlockState(), FLAGS);
        helper.assertTrue(new VoiceOcclusion(level, ear).to(mouth).gain() < wall.gain(), "Second wall");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "voice_occlusion")
    public static void audioFilter(GameTestHelper helper) {
        Path wall = new Path(.26, 550, 0);
        VoiceFilter filter = new VoiceFilter(wall);
        short[] frame = new short[960];
        Arrays.fill(frame, (short) 10_000);
        short[] low = filter.apply(frame, wall);
        helper.assertTrue(low.length == frame.length && low[959] == 2600, "Low-frequency gain");
        short[] high = frame.clone();
        for (int i = 0; i < high.length; i += 2) {
            high[i] *= -1;
        }
        helper.assertTrue(Math.abs(new VoiceFilter(wall).apply(high, wall)[959]) < 50, "Suppress high frequencies");
        helper.assertTrue(new VoiceFilter(Path.CLEAR).apply(frame, Path.CLEAR) == frame, "Unfiltered channel");
        short[] opening = filter.apply(frame, Path.CLEAR);
        helper.assertTrue(opening[0] < 2700 && opening[959] > 5000, "Smooth opening across frames");
        for (int i = 0; i < 14; i++) {
            filter.apply(frame, Path.CLEAR);
        }
        helper.assertTrue(filter.apply(frame, Path.CLEAR) == frame, "Return to the exact original PCM");
        helper.succeed();
    }
}
