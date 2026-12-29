package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

import java.util.List;

import static com.mike5321.appletrain.train.TrainRay.Hull;
import static com.mike5321.appletrain.train.TrainTemplate.Purpose;

final class TrainDamage {
    private TrainDamage() {}

    private static boolean protectedPart(Hull h, BlockPos local) {
        if (h.car().spawns().stream().anyMatch(s -> s.feet().below().equals(local))) return true;
        for (var m : h.car().markers()) {
            if (m.purpose() == Purpose.END_WINDOW || m.purpose() == Purpose.FRONT || m.purpose() == Purpose.REAR) {
                if (local.getX() == m.pos().getX() && local.getZ() >= m.pos().getZ() && local.getZ() < m.pos().getZ() + m.width()) return true;
            }
            if (m.purpose() == Purpose.SIDE || m.purpose() == Purpose.ROOF) {
                if (m.pos().equals(local) || m.pos().above().equals(local) || m.pos().below().equals(local)
                        || m.pos().relative(m.facing().getOpposite()).below().equals(local)) return true;
            }
        }
        return false;
    }

    private static boolean tagged(Hull h, BlockPos local, Purpose purpose) {
        return h.car().markers().stream().anyMatch(m -> m.purpose() == purpose && m.pos().equals(local));
    }

    private static BlockState read(ServerLevel level, Hull h, BlockPos local) {
        if (!h.car().box().contains(h.car().box().world(local))) throw new IllegalArgumentException("命中越界");
        if (h.installed()) {
            BlockPos pos = h.world(local);
            if (h.journal().owns(pos)) {
                if (!h.journal().matches(level, pos)) throw new IllegalStateException("目标已更换");
                return level.getBlockState(pos);
            }
            if (h.side() == null || h.side().phase != SideRun.Phase.BUILDING || !level.isEmptyBlock(pos)) {
                throw new IllegalStateException("目标不属于本次组装");
            }
        }
        return h.copy().getBlockState(local);
    }

    private static boolean glass(BlockState state) {
        return state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE) || state.getBlock() instanceof StainedGlassBlock
                || state.getBlock() instanceof StainedGlassPaneBlock;
    }

    static String strike(ServerLevel level, Hull h, BlockPos hit) {
        TrainRun run = h.run();
        if (h.air() != null && !h.journal().owns(h.world(hit))) return "吊舱结构受保护";
        if (h.run().drive != null && h.run().drive.owns(h.world(hit))) return "传动设备受保护";
        BlockState state = read(level, h, hit);
        if (state.isAir() || state.getBlock() instanceof TrainDoorBlock || protectedPart(h, hit)) return "关键结构受保护";
        boolean door = state.getBlock() instanceof SmallDoorBlock;
        boolean device = tagged(h, hit, Purpose.DEVICE);
        if (!door && !glass(state) && !tagged(h, hit, Purpose.FRAGILE) && !device) return "被实墙挡住";
        if (!door && (state.hasBlockEntity() || !state.getFluidState().isEmpty())) {
            // Containers cannot be copied into repairs or destroyed for a second set of drops.
            if (device && h.grid() != null) {
                var g = h.grid();
                for (int i = 0; i < g.nodes.size(); i++) if (g.nodes.get(i).pos().equals(h.world(hit))) {
                    if (g.faults.contains(i)) return "设备已停机";
                    g.configure(i, "fail");
                    run.damage.record(h.vehicle(), h.car(), hit, "设备故障");
                    return "设备故障 · 货物保留";
                }
            }
            return "容器与特殊方块受保护";
        }
        BlockPos base = door && state.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.UPPER ? hit.below() : hit;
        var target = DamageBook.Target.of(h.vehicle(), h.car(), base);
        if (run.damage.holes.containsKey(target)) return "部件已经移除";
        if (run.damage.holes.size() >= 512) return "维修队列已满";
        BlockState[] old = door ? new BlockState[]{read(level, h, base), read(level, h, base.above())} : new BlockState[]{state};
        if (door && (!old[0].is(state.getBlock()) || !old[1].is(state.getBlock()) || protectedPart(h, base)
                || protectedPart(h, base.above()))) return "门体不完整或受保护";
        CompoundTag data = null;
        if (door) {
            if (h.installed() && level.getBlockEntity(h.world(base)) instanceof com.mike5321.appletrain.blockentity.SmallDoorBlockEntity be) {
                data = be.saveWithoutMetadata(level.registryAccess());
            } else if (h.copy() != null) data = h.copy().entities.get(h.copy().index(base));
            if (data == null) return "无法保存房门";
        }
        if (h.installed()) {
            AABB support = h.physical(base.above(old.length)).deflate(.01);
            if (!level.getEntities((Entity) null, support, e -> e.isAlive() && !e.isSpectator()).isEmpty()) return "上方有人或物品";
        }
        run.damage.holes.put(target, new DamageBook.Loss(target, h.car().version(), old, data));
        for (int i = old.length - 1; i >= 0; i--) {
            BlockPos local = base.above(i), pos = h.world(local);
            if (h.installed()) {
                if (h.side() != null && h.side().phase == SideRun.Phase.BUILDING) TrainService.get(level).side.skip(pos);
                if (h.journal().owns(pos)) {
                    if (old[i].hasBlockEntity()) level.removeBlockEntity(pos);
                    if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS)) throw new IllegalStateException("破坏未生效");
                    h.journal().release(pos);
                    level.levelEvent(2001, pos, Block.getId(old[i]));
                }
            }
            if (h.side() != null) {
                var copy = h.copy();
                int index = copy.index(local);
                copy.states[index] = Blocks.AIR.defaultBlockState();
                copy.entities.remove(index);
                copy.ticks = copy.ticks.stream().filter(t -> t.index() != index).toList();
            }
            h.vehicle().record(h.vehicle().address(h.car().id(), local), "block", VehicleState.Change.REMOVE);
        }
        if (h.side() != null) h.side().visual++;
        String name = glass(state) ? "破窗" : door ? "房门损毁" : device ? "设备移除" : "结构破损";
        run.damage.record(h.vehicle(), h.car(), base, name);
        if (run.side != null) TrainService.get(level).side.checkDoorway(level, run, run.side);
        return name + " #" + h.car().number() + " @" + base.toShortString();
    }

    static String repair(ServerLevel level, Hull h, BlockPos base) {
        DamageBook book = h.run().damage;
        var target = DamageBook.Target.of(h.vehicle(), h.car(), base);
        var loss = book.holes.get(target);
        if (loss == null || loss.version() != h.car().version()) throw new IllegalArgumentException("未找到该版本的缺损");
        if (h.side() != null && h.side().physical() && !h.side().committed) throw new IllegalStateException("请在副车切换完成后维修");
        BlockState[] states = loss.original();
        for (int i = 0; i < states.length; i++) {
            BlockPos pos = h.world(base.above(i));
            if (!h.car().box().contains(h.car().box().world(base.above(i))) || h.installed() && (!level.isEmptyBlock(pos) || level.getBlockEntity(pos) != null
                    || !level.getEntities((Entity) null, h.physical(base.above(i)), Entity::isAlive).isEmpty())) {
                throw new IllegalStateException("修复位置已占用 @" + pos.toShortString());
            }
        }
        for (int i = 0; i < states.length; i++) {
            BlockPos local = base.above(i);
            CompoundTag data = i == 0 ? loss.door() : null;
            if (h.installed()) h.journal().write(level, h.world(local), states[i], data, 0);
            if (h.side() != null) {
                var copy = h.copy();
                int index = copy.index(local);
                copy.states[index] = states[i];
                if (data != null) copy.entities.put(index, data.copy());
            }
            h.vehicle().record(h.vehicle().address(h.car().id(), local), "block", VehicleState.Change.RESTORE);
        }
        if (h.side() != null) h.side().visual++;
        book.holes.remove(target);
        book.record(h.vehicle(), h.car(), base, "已修复");
        return "已修复 #" + h.car().number() + " @" + base.toShortString();
    }

    static Hull hull(TrainRun run, boolean visiting, int car) {
        if (visiting && run.side == null) throw new IllegalArgumentException("没有副车");
        List<CarInstance> cars = visiting ? run.side.cars : run.cars;
        if (car < 1 || car > cars.size()) throw new IllegalArgumentException("没有该车厢");
        return new Hull(run, visiting ? run.side : null, cars.get(car - 1));
    }
}
