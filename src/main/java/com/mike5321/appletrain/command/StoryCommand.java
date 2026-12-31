package com.mike5321.appletrain.command;

import com.mike5321.appletrain.state.ModAttachments;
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
            return tell(p,"/appletrain:story meet <玩家> · repair <玩家> · slow / go");
        });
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
