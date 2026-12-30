package com.mike5321.appletrain.train;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState.PosWithOrientation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Snapshot shown to one administrator. Recheck the shared map and plan before writing or starting. */
record LaunchSetup(String selected, PosWithOrientation lobby, AABB ready, AABB play, PosWithOrientation observer) {
    static LaunchSetup read(ServerLevel world, TrainData data) {
        var map = world.getData(ModAttachments.MAP_VARIABLES);
        return new LaunchSetup(data.selected, map.getSpawnPos(), map.getReadyArea(), map.getPlayArea(), map.getSpectatorSpawnPos());
    }

    // A candidate without an anchor may use any occupied layer as its baseline.
    static AABB envelope(TrainData data, TrainPlan plan) {
        BlockPos origin = plan.origin();
        AABB bounds = new AABB(origin);
        int offset = 0;
        for (var slot : plan.slots()) {
            int length = 0;
            for (String id : slot.candidates()) {
                var car = data.template(id, true);
                TrainBox box = car.box();
                int low = car.anchor() == null ? 0 : car.anchor().getY();
                int high = car.anchor() == null ? box.height() - 1 : low;
                bounds = bounds.minmax(box.at(origin.east(offset), high, box.width() / 2).bounds())
                        .minmax(box.at(origin.east(offset), low, box.width() / 2).bounds());
                length = Math.max(length, box.length());
            }
            offset += length;
        }
        if (!plan.route().isEmpty()) for (String id : data.route(plan.route()).references()) {
            TrainTemplate scene = data.template(id, false);
            var sc = scene.scenery();
            if (sc.station()) bounds = bounds.minmax(scene.box().at(origin.west(sc.stopLine()), sc.baseY(), sc.centerZ()).bounds());
        }
        return bounds;
    }

    static LaunchSetup suggest(TrainData data, TrainPlan plan, BlockPos feet, float yaw) {
        var centre = feet.east(4);
        var zone = AABB.encapsulatingFullBlocks(centre.offset(-2, 0, -2), centre.offset(2, 3, 2));
        var arena = envelope(data, plan).inflate(3, 3, 3);
        return new LaunchSetup(plan.name(), new PosWithOrientation(Vec3.atBottomCenterOf(feet), yaw, 0),
                zone, arena, new PosWithOrientation(Vec3.atBottomCenterOf(plan.origin().above()), -90, 0));
    }

    static String span(AABB box) {
        return BlockPos.containing(box.minX, box.minY, box.minZ).toShortString() + " → "
                + BlockPos.containing(Math.nextDown(box.maxX), Math.nextDown(box.maxY), Math.nextDown(box.maxZ)).toShortString();
    }

    String problem(ServerLevel world, TrainData data, TrainPlan plan) {
        if (!plan.name().equals(selected)) return "尚未选用这套方案。可保留现有场地选图，或设置新场地。";
        AABB bounds = envelope(data, plan);
        if (!play.contains(bounds.minX + .5, bounds.minY + .5, bounds.minZ + .5)
                || !play.contains(bounds.maxX - .5, bounds.maxY - .5, bounds.maxZ - .5))
            return "活动区未包住所有候选车厢和站台。请重新规划活动区。";
        if (!play.contains(observer.pos)) return "旁观点应在活动区内，可使用车头上方的推荐点。";
        if (play.intersects(ready) || play.contains(lobby.pos)) return "大厅和准备区要避开列车活动区。";
        BlockPos floor = BlockPos.containing(lobby.pos);
        if (!world.isInWorldBounds(floor) || !world.getWorldBorder().isWithinBounds(floor)
                || !TemplateSnapshot.safe(world, floor)) return "大厅返回点需要稳固地面，脚和头部留空。请落地后重新规划。";
        if (ready.getSize() <= 0 || ready.getXsize() <= 0 || ready.getYsize() <= 0 || ready.getZsize() <= 0
                || !world.getWorldBorder().isWithinBounds(BlockPos.containing(ready.getCenter())))
            return "准备区无效，请重新划定。";
        if (plan.slots().stream().noneMatch(slot -> slot.candidates().stream().allMatch(id -> !data.template(id, true).spawns().isEmpty())))
            return "存在没有出生点的编组。请给至少一个车位的所有候选添加出生点。";
        return "";
    }

    void describe(CompoundTag tag) {
        tag.putString("Lobby", BlockPos.containing(lobby.pos).toShortString());
        tag.putString("ReadyArea", span(ready));
        tag.putString("PlayArea", span(play));
        tag.putString("Observer", BlockPos.containing(observer.pos).toShortString());
    }

    void apply(ServerLevel world, TrainData data, TrainPlan plan) {
        String issue = problem(world, data, plan);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);
        var map = world.getData(ModAttachments.MAP_VARIABLES);
        map.setSpawnPos(lobby);
        map.setReadyArea(ready);
        map.setPlayArea(play);
        map.setSpectatorSpawnPos(observer);
        data.selected = selected;
        data.setDirty();
    }

    static void idle(ServerLevel world) {
        if (world.getData(ModAttachments.GAME_STATE).getGameStatus() != GameState.GameStatus.INACTIVE
                || TrainService.occupied(world)) throw new IllegalStateException("请先结束当前行程，等回收完成后再操作");
    }

    static void status(ServerPlayer player, CompoundTag tag) {
        ServerLevel world = player.server.overworld();
        tag.putString("Round", world.getData(ModAttachments.GAME_STATE).getGameStatus().name());
        tag.putInt("AutoStart", world.getData(ModAttachments.AUTO_START).getStartTime() / 20);
        tag.putInt("Waiting", GameFunctions.getReadyPlayerCount(world));
        tag.putBoolean("Creative", player.isCreative());
        tag.putBoolean("InZone", player.level() == world && world.getData(ModAttachments.MAP_VARIABLES).getReadyArea().contains(player.position()));
        tag.putBoolean("Eligible", !GameFunctions.isPlayerEliminated(player));
    }

    void start(ServerLevel world, TrainData data, TrainPlan plan, List<String> args) {
        idle(world);
        String issue = problem(world, data, plan);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);
        var mode = switch (args.get(0)) {
            case "discovery" -> ModGameModes.DISCOVERY;
            case "loose_ends" -> ModGameModes.LOOSE_ENDS;
            case "murder" -> ModGameModes.MURDER;
            case "secret_murder" -> ModGameModes.SECRET_MURDER;
            default -> throw new IllegalArgumentException("请选择有效玩法");
        };
        var effect = switch (args.get(1)) {
            case "day" -> ModMapEffects.HARPY_EXPRESS_DAY;
            case "sundown" -> ModMapEffects.HARPY_EXPRESS_SUNDOWN;
            case "night" -> ModMapEffects.HARPY_EXPRESS_NIGHT;
            default -> throw new IllegalArgumentException("请选择有效时段");
        };
        int minutes = Integer.parseInt(args.get(2));
        if (minutes < 1 || minutes > Integer.MAX_VALUE / 1200) throw new IllegalArgumentException("局时请输入有效的正整数分钟数");
        int count = GameFunctions.getReadyPlayerCount(world);
        if (count < mode.minPlayerCount) throw new IllegalStateException("准备人数 " + count + " / " + mode.minPlayerCount + "，请让玩家以冒险模式进入准备区");
        if (count != Integer.parseInt(args.get(3))) throw new IllegalStateException("准备人数已变化，请核对后重新确认");
        if (!GameFunctions.startGame(world, mode, effect, GameConstants.getInTicks(minutes, 0)))
            throw new IllegalStateException("开局预检未通过，请查看聊天栏并重新检查列车");
    }
}
