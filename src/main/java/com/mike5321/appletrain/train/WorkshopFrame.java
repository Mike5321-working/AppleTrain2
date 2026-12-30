package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** A real, shared scaffold. Only placements still owned by the builder can be reclaimed. */
record WorkshopFrame(TrainBox interior, BlockJournal wool) {
    private static Map<BlockPos, Block> outline(TrainBox box) {
        Map<BlockPos, Block> blocks = new LinkedHashMap<>();
        int east = box.length(), south = box.width();
        for (int y : new int[]{0, box.height() - 1}) {
            for (int x = 0; x < east; x++) {
                blocks.put(box.world(new BlockPos(x, y, -1)), Blocks.LIGHT_BLUE_WOOL);
                blocks.put(box.world(new BlockPos(x, y, south)), Blocks.LIGHT_BLUE_WOOL);
            }
            for (int z = 0; z < south; z++) {
                blocks.put(box.world(new BlockPos(-1, y, z)), Blocks.LIME_WOOL);
                blocks.put(box.world(new BlockPos(east, y, z)), Blocks.YELLOW_WOOL);
            }
        }
        for (int y = 0; y < box.height(); y++) {
            for (int z : new int[]{-1, south}) {
                blocks.put(box.world(new BlockPos(-1, y, z)), Blocks.LIME_WOOL);
                blocks.put(box.world(new BlockPos(east, y, z)), Blocks.YELLOW_WOOL);
            }
        }
        return blocks;
    }

    static void checkSelection(TrainData data, TrainBox box) {
        for (WorkshopFrame frame : data.frames.values()) {
            frame.wool.forEach(pos -> {
                if (box.contains(pos)) throw new IllegalArgumentException("选区包含羊毛边框，请只框内侧或先清理边框 @" + pos.toShortString());
            });
        }
    }

    static void place(ServerLevel level, TrainData data, UUID owner, TrainBox box) {
        if (data.frames.containsKey(owner)) throw new IllegalStateException("请先清理自己的上一组羊毛边框");
        box.checkSize();
        TrainBox outer = new TrainBox(box.min().offset(-1, 0, -1), box.max().offset(1, 0, 1));
        outer.checkWorld(level, "羊毛边框");
        if (data.unfinishedDemo != null) throw new IllegalStateException("请等待演示车施工结束");
        checkSelection(data, outer);
        var blocks = outline(box);
        for (var template : data.templates.values()) {
            if (!data.yard.reserved(template.name()) && template.box().bounds().intersects(outer.bounds())
                    && blocks.keySet().stream().anyMatch(template.box()::contains)) {
                throw new IllegalStateException("边框将进入模板 " + template.name() + "，请调整范围");
            }
        }
        for (BlockPos pos : blocks.keySet()) {
            if (!level.isEmptyBlock(pos) || level.getBlockEntity(pos) != null
                    || !level.isUnobstructed(Blocks.LIME_WOOL.defaultBlockState(), pos, net.minecraft.world.phys.shapes.CollisionContext.empty())) {
                throw new IllegalStateException("边框位置被占用 @" + pos.toShortString() + "，请移开或换位置");
            }
        }
        WorkshopFrame frame = new WorkshopFrame(box, new BlockJournal());
        data.frames.put(owner, frame);
        data.setDirty();
        try {
            blocks.forEach((pos, block) -> frame.wool.write(level, pos, block.defaultBlockState(), null, 0));
        } catch (RuntimeException e) {
            clear(level, data, owner);
            throw e;
        }
    }

    static void release(TrainData data, BlockPos pos) {
        for (WorkshopFrame frame : data.frames.values()) {
            if (frame.wool.release(pos)) data.setDirty();
        }
    }

    static void clear(ServerLevel level, TrainData data, UUID owner) {
        WorkshopFrame frame = data.frames.get(owner);
        if (frame == null) throw new IllegalStateException("没有需要清理的羊毛边框");
        var replaced = new ArrayList<BlockPos>();
        frame.wool.forEach(pos -> {
            if (!frame.wool.matches(level, pos)) replaced.add(pos);
        });
        replaced.forEach(frame.wool::release);
        data.setDirty();
        if (frame.wool.remove(level, frame.wool.size())) data.frames.remove(owner);
    }

    CompoundTag save(UUID owner) {
        CompoundTag tag = interior.save();
        tag.putUUID("Owner", owner);
        tag.put("Wool", wool.save());
        return tag;
    }

    static WorkshopFrame load(CompoundTag tag) {
        TrainBox box = TrainBox.load(tag);
        box.checkSize();
        return new WorkshopFrame(box, BlockJournal.load(tag.getCompound("Wool")));
    }
}
