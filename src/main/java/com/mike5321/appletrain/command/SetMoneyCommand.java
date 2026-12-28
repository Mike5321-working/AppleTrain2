package com.mike5321.appletrain.command;

import com.mike5321.appletrain.state.ModAttachments;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.List;

public final class SetMoneyCommand {
    private SetMoneyCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:setMoney")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                .executes(context -> execute(
                                        context.getSource(),
                                        List.of(context.getSource().getPlayerOrException()),
                                        IntegerArgumentType.getInteger(context, "amount")
                                ))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(context -> execute(
                                                context.getSource(),
                                                EntityArgument.getPlayers(context, "targets"),
                                                IntegerArgumentType.getInteger(context, "amount")
                                        ))
                                )
                        )
        );
    }

    private static int execute(CommandSourceStack source, Collection<ServerPlayer> targets, int amount) {
        for (ServerPlayer target : targets) {
            target.getData(ModAttachments.PLAYER_SHOP).setBalance(amount);
        }
        source.sendSuccess(() -> Component.literal("Set shop balance to " + amount + " for " + targets.size() + " player(s)."), true);
        return targets.size();
    }
}
