package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.block.SmallDoorBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import com.mike5321.appletrain.train.TrainControl;
import com.mike5321.appletrain.train.TrainView;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** One moving pose, independent of the scrolling scenery. World copies wholly replace the model. */
final class SideRenderer {
    interface Sink { void submit(SceneMesh mesh, Vec3 base); }
    private record Car(SceneMesh mesh, BlockPos min) {}
    private final List<Car> models = new ArrayList<>();
    private ListTag entries;
    private UUID run;
    private long tick, visual;
    private double from, to;
    private int duration = 1;
    private String status = "";

    void release() {
        models.forEach(c -> c.mesh.close());
        models.clear();
    }

    void clear() {
        release();
        entries = null;
        run = null;
        visual = 0;
        status = "";
    }

    String status() { return status; }

    private double offset(double now) {
        return from + (to - from) * Math.clamp((now - tick) / duration, 0.0, 1.0);
    }

    void accept(ClientLevel world, TrainView view, CompoundTag packet) {
        if (!view.run().equals(run)) clear();
        String phase = packet.getString("Stage");
        if (phase.equals("AWAY")) { clear(); return; }
        long now = world.getGameTime();
        double next = packet.getInt("Offset") / 72.0;
        from = run == null || Math.abs(next - to) > 2 ? next : offset(now);
        to = next;
        duration = Math.clamp(now - tick, 1, 3);
        tick = now;
        run = view.run();
        boolean moving = packet.getBoolean("Model");
        long version = packet.getLong("Visual");
        if (!moving || version != visual) {
            release();
            entries = null;
            visual = version;
        }
        if (moving && packet.contains("Cars")) {
            release();
            entries = packet.getList("Cars", Tag.TAG_COMPOUND);
        }
        String label = switch (phase) {
            case "APPROACH" -> "接近中";
            case "MATCHED" -> next == 0 ? "已对齐 · 等待接驳" : "同速 · 门位未对齐";
            case "BUILDING" -> "铺设通道";
            case "WAITING" -> "检查通道";
            case "OPEN" -> "可通行";
            case "EVACUATING" -> "停止登车 · 请回主车";
            case "REMOVING" -> "撤桥中";
            case "DEPARTING" -> "驶离中";
            default -> "接驳暂停";
        };
        status = String.format(Locale.ROOT, "副车  %s  %d km/h  门差 %.2f m  乘务员 %.0f/20",
                label, packet.getInt("Speed"), next, packet.getFloat("Health"));
        if (phase.equals("WAITING")) {
            BlockPos a = BlockPos.of(packet.getLong("Main")), b = BlockPos.of(packet.getLong("Guest"));
            if (!ready(world, a, b)) return;
            TrainControl.send("side.ready", packet.getLong("Generation"), packet.getUUID("Vehicle").toString());
        }
    }

    private static boolean ready(ClientLevel world, BlockPos main, BlockPos guest) {
        if (!world.hasChunkAt(main) || !world.hasChunkAt(guest)
                || !(world.getBlockState(main).getBlock() instanceof TrainDoorBlock)
                || !(world.getBlockState(guest).getBlock() instanceof TrainDoorBlock)) return false;
        Direction d = main.getZ() < guest.getZ() ? Direction.SOUTH : Direction.NORTH;
        int span = Math.abs(main.getZ() - guest.getZ());
        if (span > 16 || span <= 1) return false;
        for (int i = 1; i < span; i++) {
            BlockPos pos = main.relative(d, i);
            if (!world.getBlockState(pos.below()).isFaceSturdy(world, pos.below(), Direction.UP)
                    || !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()
                    || !world.getBlockState(pos.above()).getCollisionShape(world, pos.above()).isEmpty()) return false;
        }
        return true;
    }

    void update(@Nullable ClientLevel world, @Nullable TrainView view) {
        if (run != null && (world == null || view == null || !view.run().equals(run))) clear();
        if (run != null && world.getGameTime() - tick > 40) status = "";
    }

    void render(ClientLevel level, TrainView view, float partial, Sink sink) {
        if (entries == null || !view.run().equals(run) || status.isEmpty()) return;
        if (models.isEmpty()) {
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.getCompound(i);
                BlockPos min = BlockPos.of(entry.getLong("Min"));
                SceneMesh mesh = new SceneMesh(entry, level, min);
                var parts = entry.getList("Parts", Tag.TAG_COMPOUND);
                for (int j = 0; j < parts.size(); j++) mesh.accept(parts.getCompound(j));
                // Animated door renderers require a live block entity. Keep a closed silhouette during approach.
                for (int j = 0; j < mesh.states.length; j++) {
                    var state = Block.stateById(mesh.states[j]);
                    if (state.getBlock() instanceof SmallDoorBlock) {
                        mesh.states[j] = Block.getId(Blocks.IRON_DOOR.defaultBlockState()
                                .setValue(SmallDoorBlock.HALF, state.getValue(SmallDoorBlock.HALF))
                                .setValue(SmallDoorBlock.FACING, state.getValue(SmallDoorBlock.FACING).getOpposite()));
                    }
                }
                models.add(new Car(mesh, min));
            }
        }
        int budget = 3;
        double x = offset(level.getGameTime() + partial);
        for (Car car : models) {
            SceneMesh mesh = car.mesh;
            while (budget > 0 && mesh.downloaded() && !mesh.ready() && !mesh.failed) {
                mesh.buildPart();
                budget--;
            }
            if (mesh.ready() && !mesh.failed) sink.submit(mesh, Vec3.atLowerCornerOf(car.min).add(x, 0, 0));
        }
    }
}
