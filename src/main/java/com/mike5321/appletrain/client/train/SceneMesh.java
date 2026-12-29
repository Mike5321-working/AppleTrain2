package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.train.SceneBlocks;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** A passenger-side, read-only level of local block states. Never looks up a workshop chunk or BE. */
final class SceneMesh implements BlockAndTintGetter, AutoCloseable {
    final String id;
    final long version;
    final int length, height, width, base, center;
    final List<Part> parts = new ArrayList<>();
    final int[] states;
    final BitSet received = new BitSet();
    final int slices;
    private final ClientLevel level;
    private final BlockPos origin;
    private final int[] roof;
    private final int xParts, yParts, zParts;
    private int built;
    int bytes;
    long lastRequest = -1;
    long[] ends;
    boolean failed;

    SceneMesh(CompoundTag entry, ClientLevel level, BlockPos origin) {
        this.level = level;
        this.origin = origin;
        id = entry.getString("Id");
        version = entry.getLong("Version");
        length = entry.getInt("Length");
        height = entry.getInt("Height");
        width = entry.getInt("Width");
        if (length < 1 || length > 256 || height < 1 || height > 96 || width < 1 || width > 256
                || length * width * height > 262144) throw new IllegalArgumentException("Invalid scenery dimensions");
        base = entry.getInt("Base");
        center = entry.getInt("Center");
        states = new int[length * width * height];
        roof = new int[length * width];
        slices = (states.length + SceneBlocks.SLICE - 1) / SceneBlocks.SLICE;
        xParts = (length + 15) / 16;
        yParts = (height + 15) / 16;
        zParts = (width + 15) / 16;
    }

    boolean downloaded() { return received.cardinality() == slices; }
    boolean ready() { return built == xParts * yParts * zParts; }

    int accept(CompoundTag packet) {
        int offset = packet.getInt("Offset");
        if (downloaded() || packet.getLong("Version") != version || offset < 0 || offset >= states.length
                || received.get(offset / SceneBlocks.SLICE)) return 0;
        int count = SceneBlocks.decode(packet, states, offset);
        if (count == 0) return 0;
        received.set(offset / SceneBlocks.SLICE);
        lastRequest = level.getGameTime();
        if (downloaded()) {
            for (int i = 0; i < states.length; i++) {
                if (states[i] == 0 || !Block.stateById(states[i]).canOcclude()) continue;
                int column = (i / length / height) * length + i % length;
                roof[column] = Math.max(roof[column], (i / length) % height + 1);
            }
        }
        return count;
    }

    /** Upload one 16³ cell per invocation on the render thread. A completed VBO is reused by all occurrences. */
    int buildPart() {
        RenderSystem.assertOnRenderThread();
        int x = (built % xParts) * 16, z = (built / xParts % zParts) * 16, y = (built / xParts / zParts) * 16;
        int maxX = Math.min(x + 16, length), maxY = Math.min(y + 16, height), maxZ = Math.min(z + 16, width);
        Map<RenderType, ByteBufferBuilder> memory = new IdentityHashMap<>();
        Map<RenderType, BufferBuilder> builders = new IdentityHashMap<>();
        BlockRenderDispatcher renderer = Minecraft.getInstance().getBlockRenderer();
        PoseStack pose = new PoseStack();
        RandomSource random = RandomSource.create(0);
        int previous = bytes;
        try {
            for (BlockPos pos : BlockPos.betweenClosed(x, y, z, maxX - 1, maxY - 1, maxZ - 1)) {
                BlockState state = getBlockState(pos);
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                var model = renderer.getBlockModel(state);
                ModelData data = model.getModelData(this, pos, state, ModelData.EMPTY);
                random.setSeed(state.getSeed(pos));
                for (RenderType type : model.getRenderTypes(state, random, data)) {
                    BufferBuilder builder = builders.computeIfAbsent(type, layer -> new BufferBuilder(
                            memory.computeIfAbsent(layer, k -> new ByteBufferBuilder(32768)), VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK));
                    pose.pushPose();
                    pose.translate(pos.getX(), pos.getY(), pos.getZ());
                    renderer.renderBatched(state, pos, this, pose, builder, true, random, data, type);
                    pose.popPose();
                }
            }
            AABB bounds = new AABB(x, y, z, maxX, maxY, maxZ);
            for (var entry : builders.entrySet()) {
                RenderType layer = entry.getKey();
                MeshData mesh = entry.getValue().build();
                if (mesh == null) continue;
                MeshData.SortState sorting = layer == RenderType.translucent()
                        ? mesh.sortQuads(memory.get(layer), VertexSorting.DISTANCE_TO_ORIGIN) : null;
                int size = mesh.vertexBuffer().remaining() + (mesh.indexBuffer() == null ? 0 : mesh.indexBuffer().remaining());
                VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                try {
                    vbo.bind();
                    vbo.upload(mesh);
                    parts.add(new Part(bounds, layer, vbo, sorting));
                    bytes += size;
                } catch (RuntimeException failure) {
                    vbo.close();
                    throw failure;
                }
            }
            built++;
        } catch (RuntimeException problem) {
            failed = true;
            AppleTrainMod.LOGGER.error("Skipping unsupported scenery model in {} at {},{},{}", id, x, y, z, problem);
        } finally {
            VertexBuffer.unbind();
            memory.values().forEach(ByteBufferBuilder::close);
        }
        return bytes - previous;
    }

    record Part(AABB bounds, RenderType type, VertexBuffer buffer, @Nullable MeshData.SortState sorting) {
        void sort(Vec3 eye) {
            if (sorting == null) return;
            try (ByteBufferBuilder scratch = new ByteBufferBuilder(Math.max(1024, sorting.centroids().length * 24))) {
                var order = VertexSorting.byDistance((float) eye.x, (float) eye.y, (float) eye.z);
                buffer.uploadIndexBuffer(sorting.buildSortedIndexBuffer(scratch, order));
            }
        }
    }

    @Override public void close() {
        for (Part part : parts) part.buffer.close();
        parts.clear();
        bytes = 0;
        built = 0;
    }

    @Override public BlockState getBlockState(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (x < 0 || x >= length || y < 0 || y >= height || z < 0 || z >= width) return Blocks.AIR.defaultBlockState();
        return Block.stateById(states[x + length * (y + height * z)]);
    }

    @Override public int getBrightness(LightLayer layer, BlockPos pos) {
        if (layer == LightLayer.BLOCK) return Math.max(5, getBlockState(pos).getLightEmission(this, pos));
        int x = pos.getX(), z = pos.getZ();
        return x >= 0 && z >= 0 && x < length && z < width && pos.getY() < roof[x + length * z] ? 7 : 15;
    }

    @Override public float getShade(Direction face, boolean shade) { return level.getShade(face, shade); }
    @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) {
        return resolver.getColor(level.getBiome(origin).value(), pos.getX(), pos.getZ());
    }
    @Override public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public int getHeight() { return height; }
    @Override public int getMinBuildHeight() { return 0; }
}
