package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.block.HeatSourceBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/** Server-only, per-dimension index. Embedding never modifies the host block or its block entity. */
public final class HeatSources implements INBTSerializable<CompoundTag> {
    private final Map<BlockPos, Source> sources = new HashMap<>();

    public record Source(ResourceLocation host, @Nullable Direction face) {
        public boolean matches(ServerLevel level, BlockPos pos) {
            return level.hasChunkAt(pos)
                    && host.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));
        }

        public BlockPos outlet(BlockPos pos) {
            return face == null ? pos : pos.relative(face);
        }
    }

    public void forEach(BiConsumer<BlockPos, Source> action) {
        sources.forEach(action);
    }

    public void blockReplaced(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof HeatSourceBlock) {
            sources.put(pos.immutable(), new Source(BuiltInRegistries.BLOCK.getKey(state.getBlock()), null));
        } else {
            sources.remove(pos);
        }
    }

    public boolean toggleEmbedded(BlockPos pos, BlockState state, Direction face) {
        Source previous = sources.get(pos);
        if (previous != null && previous.face == face) {
            sources.remove(pos);
            return false;
        }
        embed(pos, state, face);
        return true;
    }

    public void embed(BlockPos pos, BlockState state, Direction face) {
        sources.put(pos.immutable(), new Source(BuiltInRegistries.BLOCK.getKey(state.getBlock()), face));
    }

    // Take a snapshot before the train reset replaces its destination with temporary barriers.
    public Map<BlockPos, Source> copyEmbedded(ServerLevel level, BoundingBox from, BlockPos offset) {
        Map<BlockPos, Source> copy = new HashMap<>();
        sources.forEach((pos, source) -> {
            if (source.face != null && from.isInside(pos) && source.matches(level, pos)) {
                copy.put(pos.offset(offset), source);
            }
        });
        return copy;
    }

    public void restoreEmbedded(ServerLevel level, BoundingBox destination, Map<BlockPos, Source> copy) {
        sources.entrySet().removeIf(entry -> entry.getValue().face != null && destination.isInside(entry.getKey()));
        copy.forEach((pos, source) -> {
            if (source.matches(level, pos)) {
                sources.put(pos, source);
            }
        });
    }

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        ListTag entries = new ListTag();
        sources.forEach((pos, source) -> {
            CompoundTag entry = new CompoundTag();
            entry.putLong("pos", pos.asLong());
            entry.putString("host", source.host.toString());
            if (source.face != null) {
                entry.putString("face", source.face.getName());
            }
            entries.add(entry);
        });
        tag.put("sources", entries);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
        sources.clear();
        ListTag entries = tag.getList("sources", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            ResourceLocation host = ResourceLocation.tryParse(entry.getString("host"));
            Direction face = Direction.byName(entry.getString("face"));
            if (host != null && (face != null || !entry.contains("face"))) {
                sources.put(BlockPos.of(entry.getLong("pos")), new Source(host, face));
            }
        }
    }
}
