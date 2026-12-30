package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** OP-only void worksite. No player data, selectors or chunk references are shared across servers. */
public final class Workshop {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, AppleTrainMod.id("workshop"));
    private static final BlockPos LANDING = new BlockPos(-8, 81, -8);

    private Workshop() {}

    public static boolean is(Level level) { return level.dimension().equals(KEY); }
    public static boolean allowed(ServerPlayer player) { return player.hasPermissions(2); }

    public static ServerLevel level(ServerLevel source) {
        ServerLevel level = source.getServer().getLevel(KEY);
        if (level == null) throw new IllegalStateException("建造维度 appletrain:workshop 未加载，请检查数据包");
        return level;
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(Workshop::travel);
        NeoForge.EVENT_BUS.addListener(Workshop::click);
        TrainProtection.register();
        Yard.register();
    }

    private static void travel(EntityTravelToDimensionEvent event) {
        if (event.getDimension().equals(KEY) && (!(event.getEntity() instanceof ServerPlayer p) || !allowed(p))) {
            event.setCanceled(true);
        }
    }

    public record ReturnPoint(ResourceKey<Level> dimension, Vec3 pos, float yaw, float pitch) {
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Dimension", dimension.location().toString());
            tag.putDouble("X", pos.x);
            tag.putDouble("Y", pos.y);
            tag.putDouble("Z", pos.z);
            tag.putFloat("Yaw", yaw);
            tag.putFloat("Pitch", pitch);
            return tag;
        }

        static ReturnPoint load(CompoundTag tag) {
            return new ReturnPoint(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("Dimension"))),
                    new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")), tag.getFloat("Yaw"), tag.getFloat("Pitch"));
        }
    }

    static void enter(ServerPlayer player) {
        if (!allowed(player) || is(player.level()) || Yard.isolated(player.level())) throw new IllegalArgumentException("需要 OP 2 权限，且须从工地外进入");
        TrainData data = TrainData.get(player.serverLevel());
        if (TrainService.inRound(player)) throw new IllegalStateException("请在对局结束后进入工地");
        ServerLevel destination = level(player.serverLevel());
        for (BlockPos floor : BlockPos.betweenClosed(LANDING.offset(-2, -1, -2), LANDING.offset(2, -1, 2))) {
            if (destination.getBlockState(floor).isAir()) destination.setBlock(floor, Blocks.SMOOTH_STONE.defaultBlockState(), BlockJournal.FLAGS);
        }
        BlockPos safe = nearby(destination, LANDING, 4);
        if (safe == null) throw new IllegalStateException("工地入口被占用 " + LANDING.toShortString());
        data.returns.put(player.getUUID(), new ReturnPoint(player.level().dimension(), player.position(), player.getYRot(), player.getXRot()));
        data.setDirty();
        teleport(player, destination, Vec3.atBottomCenterOf(safe), -45, 10);
    }

    public static void leave(ServerPlayer player) {
        if (!is(player.level())) throw new IllegalArgumentException("当前不在工地");
        returnToSafety(player, TrainData.get(player.serverLevel()).returns);
    }

    /** Commands and the editor use the same unoccupied spawn and its authored direction. */
    static void board(ServerPlayer player, TrainRun run, int number) {
        ServerLevel world = player.server.overworld();
        for (CarInstance car : run.cars) {
            if (number != 0 && car.number() != number) continue;
            for (TrainTemplate.Spawn spawn : car.spawns()) {
                BlockPos feet = car.box().world(spawn.feet());
                if (!TemplateSnapshot.safe(world, feet) || world.players().stream()
                        .anyMatch(other -> other != player && other.blockPosition().equals(feet))) continue;
                if (is(player.level())) leave(player);
                var origin = new ReturnPoint(player.level().dimension(), player.position(), player.getYRot(), player.getXRot());
                teleport(player, world, Vec3.atBottomCenterOf(feet), spawn.yaw(), 0);
                if (player.level() != world) throw new IllegalStateException("无法进入列车所在的主世界");
                TrainData data = TrainData.get(world);
                data.editor.boarded(player, run);
                data.boarding.putIfAbsent(player.getUUID(), origin);
                data.setDirty();
                return;
            }
        }
        throw new IllegalStateException(number == 0 ? "没有可用出生点" : "第 " + number + " 节无可用出生点");
    }

    static void leaveTrain(ServerPlayer player) {
        TrainData data = TrainData.get(player.serverLevel());
        if (is(player.level()) || TrainService.inRound(player) || !data.boarding.containsKey(player.getUUID())) {
            throw new IllegalStateException("请在独立运行或预览中使用 board 后离车");
        }
        returnToSafety(player, data.boarding);
    }

    private static void returnToSafety(ServerPlayer player, java.util.Map<java.util.UUID, ReturnPoint> returns) {
        TrainData data = TrainData.get(player.serverLevel());
        returnToSafety(player, returns.get(player.getUUID()));
        if (!is(player.level())) {
            returns.remove(player.getUUID());
            data.selections.remove(player.getUUID());
            data.setDirty();
        }
    }

    static void returnToSafety(ServerPlayer player, @Nullable ReturnPoint point) {
        ServerLevel target = point == null ? null : player.server.getLevel(point.dimension);
        Vec3 pos = null;
        float yaw = point != null ? point.yaw : 0;
        float pitch = point != null ? point.pitch : 0;
        if (target != null && !is(target) && !Yard.isolated(target)) {
            BlockPos safe = nearby(target, BlockPos.containing(point.pos), 3);
            if (safe != null) {
                pos = safe.equals(BlockPos.containing(point.pos))
                        && target.noCollision(player, player.getBoundingBox().move(point.pos.subtract(player.position())))
                        ? point.pos : Vec3.atBottomCenterOf(safe);
            }
        }
        if (pos == null) {
            target = player.server.overworld();
            var lobby = target.getData(ModAttachments.MAP_VARIABLES).getSpawnPos();
            BlockPos safe = nearby(target, BlockPos.containing(lobby.pos), 2);
            if (safe == null) {
                BlockPos spawn = target.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target.getSharedSpawnPos());
                safe = nearby(target, spawn, 6);
                if (safe == null) safe = emergencyLanding(target, spawn);
            }
            pos = Vec3.atBottomCenterOf(safe);
        }
        teleport(player, target, pos, yaw, pitch);
    }

    private static BlockPos emergencyLanding(ServerLevel target, BlockPos spawn) {
        for (int y = Math.max(80, spawn.getY() + 2); y < target.getMaxBuildHeight() - 1; y++) {
            BlockPos p = new BlockPos(spawn.getX(), y, spawn.getZ());
            if (target.isEmptyBlock(p) && target.isEmptyBlock(p.above()) && target.isEmptyBlock(p.below())) {
                target.setBlock(p.below(), Blocks.SMOOTH_STONE.defaultBlockState(), BlockJournal.FLAGS);
                return p;
            }
        }
        return target.getSharedSpawnPos();
    }

    private static @Nullable BlockPos nearby(ServerLevel level, BlockPos center, int radius) {
        for (BlockPos p : BlockPos.withinManhattan(center, radius, radius, radius)) {
            if (level.isInWorldBounds(p) && level.getWorldBorder().isWithinBounds(p) && TemplateSnapshot.safe(level, p)) return p.immutable();
        }
        return null;
    }

    static void teleport(ServerPlayer player, ServerLevel level, Vec3 pos, float yaw, float pitch) {
        player.stopRiding();
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        player.teleportTo(level, pos.x, pos.y, pos.z, yaw, pitch);
        player.connection.resetPosition();
    }

    public static void enforce(ServerPlayer player) {
        if (!is(player.level())) return;
        if (!allowed(player)) {
            leave(player);
        } else if (player.getY() < player.serverLevel().getMinBuildHeight() - 4) {
            BlockPos safe = nearby(player.serverLevel(), LANDING, 4);
            if (safe == null) leave(player);
            else teleport(player, player.serverLevel(), Vec3.atBottomCenterOf(safe), -45, 10);
        }
    }

    enum ToolMode { SELECT, ANCHOR, SPAWN, MARKER, SCENE_ALIGN, SCENE_STOP }
    record Selection(@Nullable BlockPos first, @Nullable BlockPos second, ToolMode mode, String template,
                     int revision, @Nullable TrainTemplate.Marker marker) {
        static Selection empty() { return new Selection(null, null, ToolMode.SELECT, "", 0, null); }

        TrainBox box() {
            if (first == null || second == null) throw new IllegalArgumentException("请先用控制器选中两个角");
            TrainBox box = new TrainBox(first, second);
            box.checkSize();
            return box;
        }
    }

    static Selection selection(ServerPlayer player) {
        if (!is(player.level()) || !allowed(player)) throw new IllegalStateException("请由 OP 在建造维度操作");
        return TrainData.get(player.serverLevel()).selections.getOrDefault(player.getUUID(), Selection.empty());
    }

    static void select(ServerPlayer player, Selection selection) {
        if (!is(player.level()) || !allowed(player)) throw new IllegalStateException("请由 OP 在建造维度操作");
        TrainData.get(player.serverLevel()).selections.put(player.getUUID(), selection);
        TrainNetwork.selection(player, selection);
    }

    static String selectHere(ServerPlayer player) {
        Selection selection = selection(player);
        BlockPos pos = player.blockPosition();
        if (selection.mode != ToolMode.SELECT || selection.first == null || selection.second != null) {
            select(player, new Selection(pos, null, ToolMode.SELECT, "", 0, null));
            return "已设第 1 角 @" + pos.toShortString() + " · 移动到对角再点定角，或右键方块选第 2 角";
        }
        Selection locked = new Selection(selection.first, pos, ToolMode.SELECT, "", 0, null);
        TrainBox box = locked.box();
        select(player, locked);
        return "已锁定选区 " + box.dimensions() + " · 可保存为车厢或景物模板";
    }

    static void locate(ServerPlayer player, TrainTemplate template, BlockPos target) {
        TrainData.get(player.serverLevel()).yard.editable(template.name());
        if (!allowed(player) || !is(player.level()) || !template.box().contains(target)) {
            throw new IllegalArgumentException("定位越界");
        }
        ServerLevel level = player.serverLevel();
        template.box().checkWorld(level, template.name());
        BlockPos landing = nearby(level, target, 5);
        if (landing == null) landing = nearby(level, new BlockPos(target.getX(), template.box().max().getY() + 1, target.getZ()), 3);
        if (landing != null) {
            teleport(player, level, Vec3.atBottomCenterOf(landing), player.getYRot(), player.getXRot());
            player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getCenter());
        } else if (player.getAbilities().mayfly) {
            BlockPos above = new BlockPos(target.getX(), template.box().max().getY() + 2, target.getZ());
            if (!level.isInWorldBounds(above.above()) || !level.isEmptyBlock(above) || !level.isEmptyBlock(above.above())) {
                throw new IllegalStateException("目标附近缺少安全落脚点");
            }
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            teleport(player, level, Vec3.atBottomCenterOf(above), 0, 90);
        } else throw new IllegalStateException("目标附近缺少安全落脚点");
        mark(player, template, ToolMode.SELECT, null);
        player.sendSystemMessage(Component.literal(template.name() + " @ " + target.toShortString()));
    }

    static void mark(ServerPlayer player, TrainTemplate template, ToolMode mode, @Nullable TrainTemplate.Marker marker) {
        TrainData.get(player.serverLevel()).yard.editable(template.name());
        select(player, new Selection(template.box().min(), template.box().max(), mode, template.name(), template.revision(), marker));
    }

    private static void click(PlayerInteractEvent.RightClickBlock event) {
        if (!is(event.getLevel())) return;
        if (event.getEntity() instanceof ServerPlayer p && !allowed(p)) {
            event.setCanceled(true);
            return;
        }
        if (!ModItems.isWorkshopSelectionTool(event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        try {
            BlockPos pos = event.getPos().immutable();
            if (event.getItemStack().is(ModItems.COMPONENT_MARKER.get()) && !player.isShiftKeyDown()
                    && selection(player).mode == ToolMode.SELECT) {
                TrainData data = TrainData.get(player.serverLevel());
                if (!data.available()) throw new IllegalStateException("列车存档处于只读保护状态");
                var hit = data.templates.values().stream().filter(t -> t.box().contains(pos)).findFirst();
                if (hit.isPresent()) {
                    TrainTemplate t = hit.get();
                    if (!data.yard.editions.containsKey(t.name())) mark(player, t, ToolMode.SELECT, null);
                    data.editor.focusTemplate(player, t.name());
                    player.displayClientMessage(Component.literal("已选中模板 " + t.name()), true);
                    TrainConsole.openTool(player, "markers", false);
                } else {
                    player.displayClientMessage(Component.literal("此处不属于已保存模板 · 右键空气可从列表选择模板"), true);
                }
                return;
            }
            player.displayClientMessage(Component.literal(use(player, pos)), true);
        } catch (IllegalArgumentException | IllegalStateException error) {
            player.sendSystemMessage(Component.literal("§c" + error.getMessage()));
        }
    }

    static String use(ServerPlayer player, BlockPos pos) {
        Selection selection = selection(player);
        TrainData data = TrainData.get(player.serverLevel());
        if (!data.available()) throw new IllegalStateException("列车存档处于只读保护状态");
        if (player.isShiftKeyDown()) {
            select(player, Selection.empty());
            return "已取消选择 · 右键方块重新选第 1 角";
        }
        if (selection.mode == ToolMode.SELECT) {
            if (selection.first == null || selection.second != null) {
                select(player, new Selection(pos, null, ToolMode.SELECT, "", 0, null));
                return "① 已定第 1 角 " + pos.toShortString() + " · 请右键对角方块定第 2 角";
            }
            Selection locked = new Selection(selection.first, pos, ToolMode.SELECT, "", 0, null);
            TrainBox box = locked.box();
            select(player, locked);
            return "② 已锁定选区 " + box.dimensions() + " · 右键空气保存为车厢或景物模板";
        }
        data.yard.editable(selection.template);
        TrainTemplate template = data.templates.get(selection.template);
        if (template == null || selection.revision != template.revision()) throw new IllegalArgumentException("模板已被修改，请重新选择标记模式");
        BlockPos local = template.box().local(pos);
        if (selection.mode == ToolMode.SCENE_ALIGN) {
            TrainTemplate changed = applySceneAlign(template, pos);
            data.templates.put(template.name(), changed);
            data.setDirty();
            mark(player, changed, ToolMode.SELECT, null);
            return template.name() + " 已对齐基准 Y=" + changed.scenery().baseY() + " · 轨道中心 Z=" + changed.scenery().centerZ();
        }
        if (selection.mode == ToolMode.SCENE_STOP) {
            TrainTemplate changed = applySceneStop(template, pos);
            data.templates.put(template.name(), changed);
            data.setDirty();
            mark(player, changed, ToolMode.SELECT, null);
            return template.name() + " 已设停车线 X=" + changed.scenery().stopLine()
                    + " · 开门侧 " + (changed.scenery().side() == net.minecraft.core.Direction.NORTH ? "北" : "南");
        }
        if (!template.box().contains(pos)) throw new IllegalArgumentException("标记越界 " + pos.toShortString());
        TrainTemplate changed;
        if (selection.mode == ToolMode.SPAWN) {
            if (!template.box().contains(pos.above(2)) || !TemplateSnapshot.safe(player.serverLevel(), pos.above())) {
                throw new IllegalArgumentException("出生点不安全 " + pos.above().toShortString());
            }
            List<TrainTemplate.Spawn> spawns = new ArrayList<>(template.spawns());
            spawns.removeIf(s -> s.feet().equals(local.above()));
            spawns.add(new TrainTemplate.Spawn(local.above(), player.getYRot()));
            changed = template.edit(template.anchor(), spawns, template.markers());
        } else if (selection.mode == ToolMode.MARKER && selection.marker != null) {
            List<TrainTemplate.Marker> markers = new ArrayList<>(template.markers());
            markers.removeIf(m -> m.name().equals(selection.marker.name()));
            markers.add(selection.marker.shift(local));
            changed = template.edit(template.anchor(), template.spawns(), markers);
        } else {
            changed = template.edit(local, template.spawns(), template.markers());
        }
        data.templates.put(template.name(), changed);
        data.setDirty();
        if (selection.mode == ToolMode.SPAWN) mark(player, changed, ToolMode.SPAWN, null);
        else select(player, Selection.empty());
        return template.name() + " · " + switch (selection.mode) {
            case ANCHOR -> "已设地板基准，回到组件标记添加出生点";
            case SPAWN -> "已保存 " + changed.spawns().size() + " 个出生点，可继续右键地板或潜行右键结束";
            default -> "已保存标记 @" + local.toShortString();
        };
    }

    static TrainTemplate applySceneAlign(TrainTemplate template, BlockPos worldPos) {
        if (template.isCar()) throw new IllegalArgumentException("请选择景物模板");
        BlockPos local = template.box().local(worldPos);
        if (Math.abs((long) local.getZ()) > 512 || Math.abs((long) local.getY()) > 256) {
            throw new IllegalArgumentException("景物基准偏移过大（Y ±256，Z ±512）");
        }
        TrainTemplate.Scenery s = template.scenery();
        return template.scene(new TrainTemplate.Scenery(
                s.layer(), local.getY(), local.getZ(), s.entry(), s.exit(), s.stopLine(), s.side()));
    }

    static TrainTemplate applySceneStop(TrainTemplate template, BlockPos worldPos) {
        if (template.isCar()) throw new IllegalArgumentException("请选择景物模板");
        int stopX = template.box().local(worldPos).getX();
        if (stopX < 0 || stopX >= template.box().length()) {
            throw new IllegalArgumentException("停车线 X 须落在景物长度范围内 0–" + (template.box().length() - 1));
        }
        TrainTemplate.Scenery s = template.scenery();
        net.minecraft.core.Direction side = s.side();
        if (side == null) {
            // Box center north (-Z) of track centerZ means platform is on the NORTH side of the train.
            side = (template.box().width() / 2) < s.centerZ() ? net.minecraft.core.Direction.NORTH : net.minecraft.core.Direction.SOUTH;
        }
        return template.scene(new TrainTemplate.Scenery(
                TrainTemplate.Layer.SLICE, s.baseY(), s.centerZ(), s.entry(), s.exit(), stopX, side));
    }
}
