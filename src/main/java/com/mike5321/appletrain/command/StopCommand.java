package com.mike5321.appletrain.command;

import com.mike5321.appletrain.game.GameplayHooks;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.jetbrains.annotations.NotNull;

public final class StopCommand {
    private StopCommand() {
    }

    public static void register(@NotNull CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:stop")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("force")
                                .executes(context -> {
                                    GameplayHooks.finalizeGame(context.getSource().getLevel());
                                    return 1;
                                })
                        )
                        .executes(context -> {
                            GameplayHooks.stopGame(context.getSource().getLevel());
                            return 1;
                        })
        );
    }
}
