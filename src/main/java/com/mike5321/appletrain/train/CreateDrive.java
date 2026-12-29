package com.mike5321.appletrain.train;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** A removable, isolated transmission behind the last crane. Never copy a kinetic BE or network ID. */
final class CreateDrive {
    private static final List<String> PARTS = List.of("create:creative_motor", "create:shaft", "create:cogwheel");
    private static final int RPM = 64;
    private static final int FLAGS = Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS;
    private static final ExternalMods.Feature<Motor> FEATURE = ExternalMods.probe("机械传动", Motor::new, "create", "6.0.10");

    private static final class Motor {
        final Field setting;
        final Method read, write, update, speed;
        final List<BlockState> parts;

        Motor() throws ReflectiveOperationException {
            var type = Class.forName("com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity");
            setting = type.getField("generatedSpeed");
            read = setting.getType().getMethod("getValue");
            write = setting.getType().getMethod("setValue", int.class);
            update = type.getMethod("updateGeneratedRotation");
            speed = Class.forName("com.simibubi.create.content.kinetics.base.KineticBlockEntity").getMethod("getSpeed");
            parts = PARTS.stream().map(ExternalMods::block).map(Block::defaultBlockState)
                    .map(s -> s.hasProperty(BlockStateProperties.FACING)
                            ? s.setValue(BlockStateProperties.FACING, Direction.EAST)
                            : s.setValue(BlockStateProperties.AXIS, Direction.Axis.X)).toList();
        }

        void set(Object motor, int target) throws ReflectiveOperationException {
            Object value = setting.get(motor);
            if ((int) read.invoke(value) != target) {
                write.invoke(value, target);
                update.invoke(motor);
            }
        }
    }

    final BlockPos start;
    String state = "等待传动检测";

    CreateDrive(BlockPos start) { this.start = start; }

    static String feature() { return FEATURE.status(); }

    static String status(TrainRun run) {
        if (run.pendingDrive != null) return "车尾 @" + run.pendingDrive.site.min().toShortString() + " · 正在加载区块，就绪后自动检查并安装";
        return run.drive == null ? "未安装传动装置" : "车尾 @" + run.drive.start.toShortString() + " · " + run.drive.state;
    }

    // Reuse the grid's chunk tickets. A FULL chunk can still have no visible entities for a few ticks.
    record Installation(TrainBox site, CommandSourceStack source, long deadline) {
        boolean ready(ServerLevel level) {
            for (BlockPos p : site.positions()) {
                if (!level.hasChunkAt(p) || !level.areEntitiesLoaded(new ChunkPos(p).toLong())
                        || !level.isPositionEntityTicking(p)) return false;
            }
            return true;
        }

        void tick(ServerLevel level, TrainRun run) {
            if (source.getEntity() instanceof ServerPlayer player && (player.hasDisconnected() || player.isRemoved()
                    || !player.hasPermissions(2))) {
                run.pendingDrive = null;
                return;
            }
            if (level.getGameTime() >= deadline) {
                run.pendingDrive = null;
                source.sendFailure(Component.literal("车尾区块加载超时，已取消传动安装"));
                return;
            }
            if (!ready(level)) return;
            run.pendingDrive = null;
            try {
                install(level, run, site);
                source.sendSuccess(() -> Component.literal("已安装传动装置 @" + site.min().toShortString()), false);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                source.sendFailure(Component.literal(TrainControl.message(failure)));
            }
        }
    }

    static void fit(ServerLevel level, TrainRun run, CommandSourceStack source) {
        FEATURE.require();
        if (run.pendingDrive != null) throw new IllegalStateException("正在等待车尾加载，使用 compat motor remove 取消");
        if (run.drive != null) throw new IllegalStateException("已有传动装置，使用 compat motor remove 后再装");
        var node = PowerService.grid(run).nodes.stream()
                .filter(n -> n.type() == PowerDispatch.Type.CRANE && n.car() == run.cars.getLast())
                .findFirst().orElseThrow(() -> new IllegalStateException("车尾缺少吊机"));
        BlockPos start = node.pos().offset(-2, 0, 4);
        TrainBox site = new TrainBox(start, start.east(2));
        if (!node.car().box().contains(site.min()) || !node.car().box().contains(site.max())) {
            throw new IllegalArgumentException("吊机南侧传动超出车厢 @" + start.toShortString());
        }
        var request = new Installation(site, source, level.getGameTime() + ChunkLease.TIMEOUT);
        if (request.ready(level)) install(level, run, site);
        else run.pendingDrive = request;
    }

    private static void install(ServerLevel level, TrainRun run, TrainBox site) {
        Motor api = FEATURE.require();
        var drive = new CreateDrive(site.min());
        for (BlockPos p : site.positions()) {
            if (run.body.owns(p) || !level.isEmptyBlock(p) || !level.noCollision(new net.minecraft.world.phys.AABB(p))) {
                throw new IllegalArgumentException("吊机南侧传动位置被占用 @" + p.toShortString());
            }
            if (!run.body.matches(level, p.below())) {
                throw new IllegalArgumentException("吊机南侧缺少车厢地板 @" + p.below().toShortString());
            }
            for (Direction direction : Direction.values()) {
                if (BuiltInRegistries.BLOCK.getKey(level.getBlockState(p.relative(direction)).getBlock()).getNamespace().equals("create")) {
                    throw new IllegalStateException("请先隔离附近的机械动力网络 @" + p.toShortString());
                }
            }
        }
        if (!level.getEntities(null, site.bounds()).isEmpty()) throw new IllegalStateException("请清空安装位置 " + site);
        run.drive = drive;
        try {
            for (int i = 0; i < PARTS.size(); i++) {
                var pos = drive.start.east(i);
                if (!level.isEmptyBlock(pos) || !level.setBlock(pos, api.parts.get(i), FLAGS)) {
                    throw new IllegalStateException("无法安装 @" + pos.toShortString());
                }
                if (i == 0) api.set(level.getBlockEntity(pos), 0);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            remove(level, run);
            throw new IllegalStateException("传动安装失败 " + ExternalMods.reason(failure));
        }
    }

    boolean owns(BlockPos pos) {
        int i = pos.getX() - start.getX();
        return i >= 0 && i < PARTS.size() && pos.equals(start.east(i));
    }

    private boolean present(ServerLevel level, int part) {
        Block block = level.getBlockState(start.east(part)).getBlock();
        return BuiltInRegistries.BLOCK.getKey(block).toString().equals(PARTS.get(part));
    }

    static String remove(ServerLevel level, TrainRun run) {
        if (run.pendingDrive != null) {
            run.pendingDrive = null;
            return "已取消传动安装";
        }
        var drive = run.drive;
        if (drive == null) return "未安装传动装置";
        // Break the source first and allow Create to tear down its own network.
        for (int i = 0; i < PARTS.size(); i++) {
            if (drive.present(level, i)) level.setBlock(drive.start.east(i), Blocks.AIR.defaultBlockState(), FLAGS);
        }
        run.drive = null;
        return "已拆除传动装置 @" + drive.start.toShortString();
    }

    boolean rotate(ServerLevel level, boolean powered) {
        Motor api = FEATURE.api();
        if (api == null) {
            state = FEATURE.status();
            return false;
        }
        try {
            var motor = level.getBlockEntity(start);
            boolean intact = present(level, 0) && present(level, 1) && present(level, 2);
            int target = powered && intact ? RPM : 0;
            if (present(level, 0)) api.set(motor, target);
            if (!intact) {
                state = "传动损坏，请拆装";
                return false;
            }
            float shaft = (float) api.speed.invoke(level.getBlockEntity(start.east()));
            float gear = (float) api.speed.invoke(level.getBlockEntity(start.east(2)));
            boolean matches = Math.abs(shaft - target) < .01 && Math.abs(gear - target) < .01;
            state = (matches ? "传动 " : "转速不符 ") + Math.round(shaft) + "/" + Math.round(gear) + " RPM";
            return powered && matches;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            state = "传动离线 · " + ExternalMods.reason(failure);
            return false;
        }
    }
}
