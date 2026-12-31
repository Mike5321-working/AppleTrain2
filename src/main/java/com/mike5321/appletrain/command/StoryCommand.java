package com.mike5321.appletrain.command;

import com.mike5321.appletrain.game.GameFunctions;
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
            var view=p.level().getData(ModAttachments.JOURNEY).view(p.getUUID());
            if (view.isEmpty()) return tell(p,"未领到人物卡。请在准备区等候下一趟。");
            for (String field : new String[]{"title","identity","task","target","line","friend","memory","action","wish","question","result","end"}) {
                if (view.contains(field)) tell(p,view.getString(field));
            }
            if (view.contains("case")) {
                var scene = view.getCompound("case");
                tell(p, scene.getString("cast"));
                tell(p, scene.getString("status"));
                if (!scene.getString("outcome").isBlank()) tell(p, scene.getString("outcome"));
                if (!view.getBoolean("finished")) tell(p, scene.getString("next"));
                for (int i = 0; i < scene.getInt("count"); i++) {
                    tell(p, scene.getString("label" + i) + "  /appletrain:story act " + scene.getString("cmd" + i));
                }
            }
            if (view.getBoolean("finished")) return 1;
            return tell(p, "/appletrain:story meet <玩家>" + (view.getBoolean("rehearsal") ? "" : " · repair <玩家> · slow / go"));
        });
        root.then(Commands.literal("rehearsal").requires(source -> source.hasPermission(2))
                .executes(ctx -> {
                    if (GameFunctions.startRehearsal(ctx.getSource().getLevel())) return 1;
                    ctx.getSource().sendFailure(Component.literal("请回到大厅，准备区内需要恰好四人。"));
                    return 0;
                }));
        root.then(Commands.literal("act").then(Commands.argument("action", StringArgumentType.word())
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    var journey = player.level().getData(ModAttachments.JOURNEY);
                    if (!journey.act(player, StringArgumentType.getString(ctx, "action"))) {
                        tell(player, "这项操作现在不可用，请查看自己人物卡上的下一步。");
                        return 0;
                    }
                    var scene = journey.view(player.getUUID()).getCompound("case");
                    return tell(player, "寻亲 · " + scene.getString("next"));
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
    private static int tell(ServerPlayer p,String text) {
        p.sendSystemMessage(Component.literal(text));
        return 1;
    }
}
