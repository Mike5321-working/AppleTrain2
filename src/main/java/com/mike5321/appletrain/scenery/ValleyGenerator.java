package com.mike5321.appletrain.scenery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Only used by the opt-in sightseeing dimension. Never edits existing chunks. */
public final class ValleyGenerator extends ChunkGenerator {
    static final MapCodec<ValleyGenerator> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Biome.CODEC.fieldOf("biome").forGetter(g -> g.biome),
            Codec.LONG.fieldOf("route_seed").forGetter(g -> g.seed),
            Codec.doubleRange(0, 1).fieldOf("relief").forGetter(g -> g.relief)
    ).apply(instance, ValleyGenerator::new));

    private final Holder<Biome> biome;
    private final long seed;
    private final double relief;
    private final SceneryPlan plan;

    public ValleyGenerator(Holder<Biome> biome, long seed, double relief) {
        super(new FixedBiomeSource(biome));
        this.biome = biome;
        this.seed = seed;
        this.relief = relief;
        this.plan = new SceneryPlan(seed, relief, true);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        new ValleyBlocks(plan, chunk).generate();
        Heightmap.primeHeightmaps(chunk, java.util.EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
        return CompletableFuture.completedFuture(chunk);
    }

    @Override public int getGenDepth() { return 384; }
    @Override public int getMinY() { return -64; }
    @Override public int getSeaLevel() { return ValleyBlocks.POOL; }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        int top = ValleyBlocks.terrain(plan, x, z);
        return 1 + (type.isOpaque().test(Blocks.WATER.defaultBlockState()) ? Math.max(top, getSeaLevel()) : top);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        int top = ValleyBlocks.terrain(plan, x, z);
        BlockState[] column = new BlockState[Math.max(top, getSeaLevel()) - getMinY() + 1];
        Arrays.fill(column, Blocks.STONE.defaultBlockState());
        if (top < getSeaLevel()) Arrays.fill(column, top - getMinY() + 1, column.length, Blocks.WATER.defaultBlockState());
        return new NoiseColumn(getMinY(), column);
    }

    // All decoration is deterministic and clipped to the current chunk, including trees on seams.
    @Override public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) {}
    @Override public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes, StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}
    @Override public void spawnOriginalMobs(WorldGenRegion region) {}
    @Override public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {}
    @Override public void createStructures(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates) {}
    @Override public void addDebugScreenInfo(List<String> lines, RandomState state, BlockPos pos) {}
}
