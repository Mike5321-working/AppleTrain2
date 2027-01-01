package com.mike5321.appletrain.command;

import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.story.StoryBook.Rehearsal;
import com.mike5321.appletrain.state.ModAttachments;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class StoryCommand {
    private StoryCommand() {}
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root=Commands.literal("appletrain:story").executes(ctx -> {
            ServerPlayer p=ctx.getSource().getPlayerOrException();
            var view=p.level().getData(ModAttachments.JOURNEY).liveView(p);
            if (view.isEmpty()) return tell(p,"未领到人物卡。请在准备区等候下一趟。");
            for (String field : new String[]{"title","identity","task","target","line","friend","memory","action","wish","question","reports","result","end"}) {
                if (view.contains(field)) tell(p,view.getString(field));
            }
            showWallet(p,view);
            if (view.contains("case")) {
                var scene = view.getCompound("case");
                tell(p, scene.getString("cast"));
                tell(p, scene.getString("status"));
                if (!scene.getString("history").isEmpty()) tell(p, scene.getString("history"));
                if (!scene.getString("readers").isEmpty()) tell(p, scene.getString("readers"));
                if (!scene.getString("outcome").isBlank()) tell(p, scene.getString("outcome"));
                if (!view.getBoolean("finished")) tell(p, scene.getString("next"));
                for (int i = 0; i < scene.getInt("count"); i++) {
                    tell(p, scene.getString("label" + i) + "  /appletrain:story act " + scene.getString("cmd" + i));
                }
            }
            if (view.getBoolean("finished")) return 1;
            if (view.contains("question")) tell(p,"slow · " + view.getString("slow") + "    go · " + view.getString("go"));
            return tell(p, "/appletrain:story meet <玩家>" + (view.getBoolean("rehearsal") ? "" : " · repair <玩家> · slow / go"));
        });
        root.then(Commands.literal("host").requires(source -> source.hasPermission(2))
                .executes(ctx -> com.mike5321.appletrain.item.HostBookItem.equip(ctx.getSource().getPlayerOrException())));
        root.then(Commands.literal("rehearsal").requires(source -> source.hasPermission(2))
                .executes(ctx -> rehearse(ctx.getSource(), "A01"))
                .then(Commands.argument("case", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (int c = 0; c < 3; c++) for (int n = 1; n <= 12; n++) {
                                var code = new Rehearsal(c,n).code();
                                if (code.startsWith(builder.getRemaining().toUpperCase(java.util.Locale.ROOT))) builder.suggest(code);
                            }
                            return builder.buildFuture();
                        })
                        .executes(ctx -> rehearse(ctx.getSource(), StringArgumentType.getString(ctx, "case")))));
        root.then(Commands.literal("test").requires(source -> source.hasPermission(2))
                .executes(ctx -> practice(ctx.getSource(), 1, 10))
                .then(Commands.argument("chapter", IntegerArgumentType.integer(1, 3))
                        .executes(ctx -> practice(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "chapter"), 10))
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 240))
                                .executes(ctx -> practice(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "chapter"),
                                        IntegerArgumentType.getInteger(ctx, "minutes"))))));
        root.then(Commands.literal("locate").then(Commands.argument("card",IntegerArgumentType.integer(1,40)).executes(ctx -> {
            var p=ctx.getSource().getPlayerOrException();
            return tell(p,p.serverLevel().getData(ModAttachments.JOURNEY).locate(p,IntegerArgumentType.getInteger(ctx,"card")));
        })));
        for (String verb : new String[]{"accept","decline"}) {
            root.then(Commands.literal(verb).then(Commands.argument("token",StringArgumentType.word()).executes(ctx -> {
                var p=ctx.getSource().getPlayerOrException();
                return tell(p,p.serverLevel().getData(ModAttachments.JOURNEY).respond(p,
                        StringArgumentType.getString(ctx,"token"),verb.equals("accept")));
            })));
        }
        root.then(Commands.literal("reissue").executes(ctx -> {
            var p=ctx.getSource().getPlayerOrException();
            return p.level().getData(ModAttachments.JOURNEY).reissue(p) ? 1 : 0;
        }));
        root.then(Commands.literal("pay").then(Commands.argument("recipient",EntityArgument.player())
                .then(Commands.argument("coins",IntegerArgumentType.integer(1,99)).executes(ctx -> {
                    var p=ctx.getSource().getPlayerOrException();
                    var trip=p.level().getData(ModAttachments.JOURNEY);
                    if (!trip.pay(p,EntityArgument.getPlayer(ctx,"recipient"),IntegerArgumentType.getInteger(ctx,"coins"))) return 0;
                    showWallet(p,trip.view(p.getUUID()));
                    return 1;
                }))));
        for (String verb : new String[]{"confirm","cancel"}) {
            root.then(Commands.literal(verb).then(Commands.argument("bill",StringArgumentType.word()).executes(ctx -> {
                var p=ctx.getSource().getPlayerOrException();
                return p.level().getData(ModAttachments.JOURNEY).trade(p,StringArgumentType.getString(ctx,"bill"),verb.equals("confirm")) ? 1 : 0;
            })));
        }
        root.then(Commands.literal("act").then(Commands.argument("action", StringArgumentType.word())
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    var journey = player.level().getData(ModAttachments.JOURNEY);
                    if (!journey.act(player, StringArgumentType.getString(ctx, "action"))) {
                        tell(player, "这项操作现在不可用，请查看自己人物卡上的下一步。");
                        return 0;
                    }
                    var state = journey.view(player.getUUID());
                    if (state.getCompound("wallet").contains("bill")) {
                        showWallet(player,state);
                        return 1;
                    }
                    var scene = state.getCompound("case");
                    return tell(player, "职业行动 · " + scene.getString("next"));
                })));
        for (String choice:new String[]{"slow","go"}) {
            root.then(Commands.literal(choice).executes(ctx -> {
                ServerPlayer p=ctx.getSource().getPlayerOrException();
                return tell(p,p.level().getData(ModAttachments.JOURNEY).vote(p,choice.equals("slow")));
            }));
        }
        for (String action:new String[]{"meet","repair"}) {
            root.then(Commands.literal(action).then(Commands.argument("player",EntityArgument.player()).executes(ctx -> {
                ServerPlayer p=ctx.getSource().getPlayerOrException();
                return tell(p,p.level().getData(ModAttachments.JOURNEY).meet(p,EntityArgument.getPlayer(ctx,"player"),action.equals("repair")));
            })));
        }
        root.then(Commands.literal("next").requires(source -> source.hasPermission(2))
                .then(Commands.argument("chapter",IntegerArgumentType.integer(1,3)).executes(ctx -> {
                    var source=ctx.getSource();
                    if (source.getLevel().getData(ModAttachments.GAME_STATE).getGameStatus()!=GameState.GameStatus.INACTIVE) {
                        source.sendFailure(Component.literal("请回到大厅后再选择下一趟。"));
                        return 0;
                    }
                    int n=IntegerArgumentType.getInteger(ctx,"chapter");
                    source.getLevel().getData(ModAttachments.JOURNEY).setNext(n-1);
                    source.sendSuccess(()->Component.literal("下一趟将开第 "+n+" 章。"),true);
                    return 1;
                })));
        dispatcher.register(root);
    }
    private static int rehearse(CommandSourceStack source, String code) {
        var trial = Rehearsal.parse(code);
        if (trial == null) {
            source.sendFailure(Component.literal("请输入 A01 至 C12 的案件编号。"));
            return 0;
        }
        if (!com.mike5321.appletrain.train.TrainGame.selected(source.getLevel())) {
            source.sendFailure(Component.literal("请先选择模块化列车方案，例如 /appletrain:train select demo"));
            return 0;
        }
        if (com.mike5321.appletrain.train.TrainService.occupied(source.getLevel())) {
            source.sendFailure(Component.literal("列车运行区正忙，请稍候再试。"));
            return 0;
        }
        if (GameFunctions.startRehearsal(source.getLevel(),trial)) return 1;
        source.sendFailure(Component.literal("请回到大厅。" + trial.code() + " 的准备区需要恰好 " + trial.cast().size() + " 人。"));
        return 0;
    }

    private static int practice(CommandSourceStack source, int chapter, int minutes) {
        if (!com.mike5321.appletrain.train.TrainGame.selected(source.getLevel())) {
            source.sendFailure(Component.literal("请先在【列车总控台】选定或初始化列车方案，例如 /appletrain:train select demo"));
            return 0;
        }
        if (com.mike5321.appletrain.train.TrainService.occupied(source.getLevel())) {
            source.sendFailure(Component.literal("列车运行区正忙，请稍候再试。"));
            return 0;
        }
        if (GameFunctions.startPractice(source.getLevel(), com.mike5321.appletrain.api.ModMapEffects.HARPY_EXPRESS_NIGHT,
                com.mike5321.appletrain.game.GameConstants.getInTicks(minutes, 0), chapter - 1)) {
            source.sendSuccess(() -> Component.literal("正在启动第 " + chapter + " 章测试局（不消耗正式章节进度）…"), true);
            return 1;
        }
        source.sendFailure(Component.literal("请回到大厅并确保准备区内有 1–40 名冒险/生存模式玩家。"));
        return 0;
    }

    private static void showWallet(ServerPlayer p, net.minecraft.nbt.CompoundTag view) {
        if (!view.contains("wallet")) return;
        var w=view.getCompound("wallet");
        tell(p,"钱物 · "+w.getInt("coins")+" 枚铜币　"+w.getString("lots"));
        if (!w.getBoolean("opened")) tell(p,"请手持「"+w.getString("prop")+"」发起首条行动。");
        if (w.contains("bill")) {
            tell(p,w.getString("partner")+" · "+w.getString("summary"));
            String token=w.getString("bill");
            if (!w.getBoolean("waiting")) tell(p,w.getString("confirm")+"  /appletrain:story confirm "+token);
            tell(p,"取消  /appletrain:story cancel "+token);
        }
    }

    private static int tell(ServerPlayer p,String text) {
        p.sendSystemMessage(Component.literal(text));
        return 1;
    }
}
