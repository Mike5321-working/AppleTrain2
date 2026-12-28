package com.mike5321.appletrain.command;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.ModAttachments;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class SetTimerCommand {
    private SetTimerCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:setTimer")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("info")
                                .executes(context -> {
                                    var gameTime = context.getSource().getLevel().getData(ModAttachments.GAME_TIME);
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "GameTimer: time=" + gameTime.getTime() + " ticks, resetTime=" + gameTime.getResetTime() + " ticks"
                                    ), false);
                                    return 1;
                                })
                        )
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(0, 240))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(0, 59))
                                        .executes(context -> setTimer(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "minutes"),
                                                IntegerArgumentType.getInteger(context, "seconds")
                                        ))
                                )
                        )
        );
    }

    private static int setTimer(CommandSourceStack source, int minutes, int seconds) {
        int ticks = GameConstants.getInTicks(minutes, seconds);
        source.getLevel().getData(ModAttachments.GAME_TIME).setTime(ticks);
        source.sendSuccess(() -> Component.literal(String.format("Set game timer to %d:%02d (%d ticks).", minutes, seconds, ticks)), true);
        return 1;
    }
}
