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

    /** Automatically updates playArea and spectatorSpawnPosition from the given plan's envelope. */
    static void syncArenaForPlan(ServerLevel world, TrainData data, TrainPlan plan) {
        AABB arena = envelope(data, plan).inflate(3, 3, 3);
        PosWithOrientation obs = new PosWithOrientation(Vec3.atBottomCenterOf(plan.origin().above()), -90, 0);
        var map = world.getData(ModAttachments.MAP_VARIABLES);
        map.setPlayArea(arena);
        map.setSpectatorSpawnPos(obs);
    }

    /** Computes the 4-step setup checklist for the unified Console home page. */
    void writeChecklist(ServerLevel world, TrainData data, @org.jetbrains.annotations.Nullable TrainPlan plan, CompoundTag tag) {
        describe(tag);
        boolean step1 = plan != null && !plan.slots().isEmpty() && plan.name().equals(selected) && data.plans.containsKey(plan.name());
        boolean hasSpawns = step1 && plan.slots().stream()
                .anyMatch(slot -> slot.candidates().stream().allMatch(id -> data.findTemplate(id, true) != null && !data.template(id, true).spawns().isEmpty()));
        step1 = step1 && hasSpawns;
        String step1Text = plan == null || !data.plans.containsKey(selected)
                ? "尚未发布并选定列车方案"
                : !hasSpawns ? "列车 " + plan.name() + " 缺少出生点" : "已选定 " + plan.name() + "（" + plan.slots().size() + " 节）";

        boolean step2 = false;
        String step2Text;
        if (plan == null || !data.plans.containsKey(selected)) {
            step2Text = "选定列车后将自动计算活动区与旁观点";
        } else {
            try {
                AABB bounds = envelope(data, plan);
                boolean covers = play.contains(bounds.minX + .5, bounds.minY + .5, bounds.minZ + .5)
                        && play.contains(bounds.maxX - .5, bounds.maxY - .5, bounds.maxZ - .5);
                boolean obsOk = play.contains(observer.pos);
                step2 = covers && obsOk;
                step2Text = step2 ? "起点 " + plan.origin().toShortString() + " · 活动区已覆盖"
                        : !covers ? "活动区未包住列车，点击一键同步" : "旁观点不在活动区内，点击一键同步";
            } catch (RuntimeException ex) {
                step2Text = "车厢模板引用异常：" + TrainControl.message(ex);
            }
        }

        BlockPos floor = BlockPos.containing(lobby.pos);
        boolean lobbySafe = world.isInWorldBounds(floor) && world.getWorldBorder().isWithinBounds(floor)
                && TemplateSnapshot.safe(world, floor);
        boolean readyValid = ready.getSize() > 0 && ready.getXsize() > 0 && ready.getYsize() > 0 && ready.getZsize() > 0
                && world.getWorldBorder().isWithinBounds(BlockPos.containing(ready.getCenter()));
        boolean separated = !play.intersects(ready) && !play.contains(lobby.pos);
        boolean step3 = lobbySafe && readyValid && separated;
        String step3Text = !lobbySafe ? "大厅返回点 @" + floor.toShortString() + " 不安全（需稳固地面与头顶空隙）"
                : !readyValid ? "准备区范围无效，请用标定杖圈选"
                : !separated ? "大厅或准备区与列车活动区重叠"
                : "大厅 @" + floor.toShortString() + " · 准备区已就绪";

        int waiting = GameFunctions.getReadyPlayerCount(world);
        boolean step4 = waiting >= 1;
        String step4Text = waiting == 0 ? "准备区当前 0 人（创造/旁观不计入）"
                : waiting < 6 ? "准备区 " + waiting + " 人（可开单人/测试局" + (waiting == 3 || waiting == 4 ? "或单案试演" : "") + "）"
                : "准备区 " + waiting + " 人（可开正式局/测试局）";

        tag.putBoolean("Step1Ok", step1);
        tag.putString("Step1Text", step1Text);
        tag.putBoolean("Step2Ok", step2);
        tag.putString("Step2Text", step2Text);
        tag.putBoolean("Step3Ok", step3);
        tag.putString("Step3Text", step3Text);
        tag.putBoolean("Step4Ok", step4);
        tag.putString("Step4Text", step4Text);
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
        AABB readyArea = world.getData(ModAttachments.MAP_VARIABLES).getReadyArea();
        int ignored = world.getPlayers(p -> GameFunctions.isPlayerEliminated(p) && readyArea.contains(p.position())).size();
        tag.putString("Round", world.getData(ModAttachments.GAME_STATE).getGameStatus().name());
        tag.putInt("AutoStart", world.getData(ModAttachments.AUTO_START).getStartTime() / 20);
        tag.putInt("Waiting", GameFunctions.getReadyPlayerCount(world));
        tag.putInt("WaitingIgnored", ignored);
        tag.putInt("NextChapter", world.getData(ModAttachments.JOURNEY).nextChapter());
        tag.putBoolean("Creative", player.isCreative());
        tag.putBoolean("InZone", player.level() == world && readyArea.contains(player.position()));
        tag.putBoolean("Eligible", !GameFunctions.isPlayerEliminated(player));
    }

    void start(ServerLevel world, TrainData data, TrainPlan plan, List<String> args) {
        idle(world);
        String issue = problem(world, data, plan);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);
        String modeKey = args.get(0);
        int count = GameFunctions.getReadyPlayerCount(world);
        if ("rehearsal".equals(modeKey)) {
            String code = args.get(1);
            var trial = com.mike5321.appletrain.game.story.StoryBook.Rehearsal.parse(code);
            if (trial == null) throw new IllegalArgumentException("请输入 A01 至 C12 的有效案号");
            int need = trial.cast().size();
            if (count != need) {
                throw new IllegalStateException(trial.code() + " 试演需要恰好 " + need + " 人，当前准备区 " + count + " 人");
            }
            if (count != Integer.parseInt(args.get(2))) throw new IllegalStateException("准备人数已变化，请核对后重新确认");
            if (!GameFunctions.startRehearsal(world, trial)) {
                throw new IllegalStateException("试演开局预检未通过，请查看聊天栏并重新检查列车");
            }
            return;
        }
        var effect = switch (args.get(1)) {
            case "day" -> ModMapEffects.HARPY_EXPRESS_DAY;
            case "sundown" -> ModMapEffects.HARPY_EXPRESS_SUNDOWN;
            case "night" -> ModMapEffects.HARPY_EXPRESS_NIGHT;
            default -> throw new IllegalArgumentException("请选择有效时段");
        };
        int minutes = Integer.parseInt(args.get(2));
        if (minutes < 1 || minutes > Integer.MAX_VALUE / 1200) throw new IllegalArgumentException("局时请输入有效的正整数分钟数");
        if (count != Integer.parseInt(args.get(3))) throw new IllegalStateException("准备人数已变化，请核对后重新确认");
        int chapterIdx = args.size() > 4 && !args.get(4).isEmpty() ? Integer.parseInt(args.get(4)) : world.getData(ModAttachments.JOURNEY).nextChapter();
        if ("practice".equals(modeKey)) {
            if (count < 1 || count > 40) {
                throw new IllegalStateException("测试局需要 1–40 名冒险/生存模式玩家，当前 " + count + " 人");
            }
            if (!GameFunctions.startPractice(world, effect, GameConstants.getInTicks(minutes, 0), chapterIdx)) {
                throw new IllegalStateException("测试局开局预检未通过，请查看聊天栏并重新检查列车");
            }
            return;
        }
        var mode = switch (modeKey) {
            case "journey" -> ModGameModes.BAIYU;
            default -> throw new IllegalArgumentException("请选择有效玩法");
        };
        if (count < mode.minPlayerCount || count > 40) {
            throw new IllegalStateException("准备人数 " + count + "，白榆线正式局需要 " + mode.minPlayerCount + "–40 人（低人数请选择测试局或试演）");
        }
        world.getData(ModAttachments.JOURNEY).setNext(chapterIdx);
        if (!GameFunctions.startGame(world, mode, effect, GameConstants.getInTicks(minutes, 0)))
            throw new IllegalStateException("开局预检未通过，请查看聊天栏并重新检查列车");
    }
}
