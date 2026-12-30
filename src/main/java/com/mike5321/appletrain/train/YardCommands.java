package com.mike5321.appletrain.train;

import com.mike5321.appletrain.command.argument.TrainIdArgumentType;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;

import java.util.List;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** The self-service entry has no privileged subcommands. Review and publication live under the OP tree. */
final class YardCommands {
    private YardCommands() {}

    private record Input(CommandContext<CommandSourceStack> context, YardBook book, String actor) {
        String text(String key) { return context.getArgument(key, String.class); }
        int number(String key) { return IntegerArgumentType.getInteger(context, key); }
        String id() { return text("edition"); }
        void say(String message) { context.getSource().sendSuccess(() -> Component.literal(message), false); }
    }

    private interface Action { void run(Input i) throws CommandSyntaxException; }

    private static Command<CommandSourceStack> action(Action action) {
        return context -> {
            var source = context.getSource();
            if (!source.hasPermission(2)) return 0;
            var data = TrainData.get(source.getServer().overworld());
            String actor = "op:" + (source.getEntity() == null ? source.getTextName() : source.getEntity().getUUID());
            try {
                if (!data.available()) throw new IllegalStateException("列车存档处于只读保护状态");
                action.run(new Input(context, data.yard, actor));
                return 1;
            } catch (IllegalStateException | IllegalArgumentException e) {
                source.sendFailure(Component.literal(TrainControl.message(e)));
                return 0;
            }
        };
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> edition() {
        return argument("edition", TrainIdArgumentType.trainId()).suggests((c, b) ->
                SharedSuggestionProvider.suggest(TrainData.get(c.getSource().getServer().overworld()).yard.editions.keySet(), b));
    }

    static LiteralArgumentBuilder<CommandSourceStack> register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("appletrain:yard").executes(c -> {
            TrainConsole.openTool(c.getSource().getPlayerOrException(), "yard", false);
            return 1;
        }));
        var root = literal("yard").requires(s -> s.hasPermission(2));
        for (String op : List.of("grant", "revoke")) {
            root.then(literal(op).then(argument("player", EntityArgument.player()).executes(action(i -> {
                var player = EntityArgument.getPlayer(i.context, "player");
                i.book.authorize(player, op.equals("grant"));
                i.say((op.equals("grant") ? "已授权 " : "已收回造车资格，保留原作 ") + player.getScoreboardName()
                        + " · 工位区 " + i.book.authors.get(player.getUUID()).number);
            }))));
        }
        root.then(literal("list").executes(action(i -> {
            i.say("作品版本 " + i.book.editions.size() + " · 作者 " + i.book.authors.size());
            i.book.editions.values().forEach(e -> i.say(e.summary()));
        })));
        root.then(literal("impact").then(edition().executes(action(i -> i.say(i.book.impact(i.actor, i.id()))))));
        for (String op : List.of("withdraw", "delete")) {
            root.then(literal(op).then(edition().executes(action(i -> {
                i.book.withdraw(i.actor, i.id(), op.equals("delete"));
                i.say((op.equals("delete") ? "已删除副本 " : "已撤回 ") + i.id() + "，作者原作保留");
            }))));
        }
        for (String op : List.of("review", "approve", "rollback")) {
            var slot = argument("slot", IntegerArgumentType.integer(1, 32));
            if (op.equals("review")) {
                slot.executes(action(i -> i.book.review(i.actor, i.id(), i.text("map"), i.number("slot")).forEach(i::say)));
            } else {
                slot.then(argument("revision", IntegerArgumentType.integer(1)).executes(action(i -> {
                    if (i.book.pending != null) throw new IllegalStateException("已有审批正在检查编组");
                    i.book.pending = new YardReview(i.book, i.context.getSource(), i.actor, i.id(), i.text("map"),
                            i.number("slot"), i.number("revision"), op.equals("rollback"));
                    i.say("已开始复核整列，检查通过后发布 " + i.id());
                })));
            }
            root.then(literal(op).then(edition().then(argument("map", TrainIdArgumentType.trainId()).suggests((c, b) ->
                    SharedSuggestionProvider.suggest(TrainData.get(c.getSource().getServer().overworld()).plans.keySet(), b)).then(slot))));
        }
        return root;
    }
}
