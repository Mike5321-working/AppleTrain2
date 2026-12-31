package com.mike5321.appletrain.game.gamemode;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.journey.DoctorRound;
import com.mike5321.appletrain.journey.DoctorRound.Outcome;
import com.mike5321.appletrain.journey.PersonalCard;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public final class JourneyGameMode extends GameMode {
    public JourneyGameMode(ResourceLocation id) { super(id, 30, 2); }

    @Override
    public void initializeGame(ServerLevel level, GameState game, List<ServerPlayer> players) {
        var people = new LinkedHashMap<UUID, String>();
        for (ServerPlayer p : players) {
            game.addRole(p, ModRoles.TRAVELER);
            people.put(p.getUUID(), p.getGameProfile().getName());
        }
        game.journey().deal(people, new Random(level.getRandom().nextLong()));
        for (ServerPlayer p : players) {
            PersonalCard card = game.journey().card(p.getUUID());
            p.sendSystemMessage(Component.literal("你是" + card.title() + "。打开背包查看左侧的个人目标。"));
        }
    }

    @Override
    public void tickServerGameLoop(ServerLevel level, GameState game) {
        if (game.getGameStatus() != GameState.GameStatus.ACTIVE || game.journey().people().isEmpty()) return;
        TrainRun run = TrainService.active(level);
        if (run == null || run.game() == null) return;
        boolean inTime = level.getData(ModAttachments.GAME_TIME).hasTime();
        if (inTime && run.distance() >= run.route().terminus() / 2.0) {
            for (ServerPlayer p : TrainGame.participants(level)) {
                if (!GameFunctions.isPlayerEliminated(p) && run.contains(p.blockPosition())) game.journey().halfway(p.getUUID());
            }
        }
        if (!inTime || run.ended()) {
            game.journey().finish(inTime ? Outcome.ARRIVED : Outcome.TIMEOUT);
            GameFunctions.stopGame(level);
        }
    }

    @Override
    public void finalizeGame(ServerLevel level, GameState game) {
        var round = game.journey();
        round.finish(Outcome.ABORTED); // Only applies to manual stops. Never infer arrival from a stop.
        for (UUID id : round.people()) {
            PersonalCard card = round.card(id);
            game.boarding().recordPersonalResult(id, card.won(), card.alive());
            if (!(level.getPlayerByUUID(id) instanceof ServerPlayer p)) continue;
            String reason = switch (round.outcome()) {
                case TIMEOUT -> "超时未到站，全员失败";
                case ARRIVED -> card.won() ? "按时到站，个人胜利" : !card.alive() ? "已死亡，未获胜" : "到站时得分未超过 " + PersonalCard.THRESHOLD;
                default -> "旅程中止，未判胜";
            };
            p.sendSystemMessage(Component.literal(reason + "　" + card.title() + "　" + card.score() + "/" + PersonalCard.TOTAL));
            for (var goal : card.goals()) {
                p.sendSystemMessage(Component.literal(goal.earned() + "/" + goal.max() + "　" + goal.text()));
            }
        }
    }

    /** Vanilla validates the targeted entity. Recheck distance, visibility and both actors here. */
    public static boolean interact(ServerPlayer actor, ServerPlayer target) {
        GameState game = actor.serverLevel().getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() != GameState.GameStatus.ACTIVE || actor.level() != target.level()
                || !actor.getMainHandItem().isEmpty() || !standing(actor) || !standing(target)
                || actor.distanceToSqr(target) > 9 || !actor.hasLineOfSight(target)) return false;
        var round = game.journey();
        UUID a = actor.getUUID(), b = target.getUUID();
        boolean shift = actor.isShiftKeyDown();
        var action = round.action(a, b, shift);
        if (action == null) return false;
        var towardActor = actor.position().subtract(target.position()).multiply(1, 0, 1).normalize();
        double facing = target.getLookAngle().dot(towardActor);
        if (action == DoctorRound.Action.RECOGNIZE && (facing < 0.3 || actor.getLookAngle().dot(towardActor) > -0.3)) {
            tell(actor, "请彼此面对，再潜行空手右键相认。");
            return true;
        }
        String label = switch (action) {
            case GREET -> "致意";
            case CONSULT -> "接诊并给病人佩戴唯一的止血带";
            case REVIEW -> "复诊签收（由铁路支付诊金）";
            case RECOGNIZE -> "相认";
            case WATCH -> "取表";
        };
        switch (round.interact(a, b, shift, facing < -0.5, actor.serverLevel().getGameTime())) {
            case REQUEST -> {
                tell(actor, "已请求" + label + "，等待对方确认。");
                tell(target, actor.getGameProfile().getName() + " 请求" + label + "。请在 " + DoctorRound.CONFIRM_SECONDS + " 秒内"
                        + (shift ? "面对对方潜行" : "站立") + "空手右键回认。");
            }
            case DONE -> {
                tell(actor, "已完成" + label + "。");
                tell(target, "已完成" + label + "。");
                game.sync();
            }
            case TAKEN -> {
                tell(actor, "怀表已抵清第二笔债。");
                tell(target, "你的怀表不见了。");
                game.sync();
            }
            case WAIT -> tell(actor, "初诊后等 " + DoctorRound.REVIEW_SECONDS + " 秒再复诊。");
            case FRONT -> tell(actor, "要从对方背后才能取表。");
            case NONE -> { return false; }
        }
        return true;
    }

    private static boolean standing(ServerPlayer player) {
        return !GameFunctions.isPlayerEliminated(player) && !player.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated();
    }

    private static void tell(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }
}
