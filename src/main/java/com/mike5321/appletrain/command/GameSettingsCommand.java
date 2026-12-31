package com.mike5321.appletrain.command;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class GameSettingsCommand {
    private GameSettingsCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:gameSettings")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("help")
                                .executes(context -> sendHelp(context.getSource()))
                        )
                        .then(Commands.literal("info")
                                .executes(context -> sendInfo(context.getSource()))
                        )
                        .then(Commands.literal("set")
                                .then(Commands.literal("autoStart")
                                        .then(Commands.argument("seconds", IntegerArgumentType.integer(0, 60))
                                                .executes(context -> {
                                                    int seconds = IntegerArgumentType.getInteger(context, "seconds");
                                                    context.getSource().getLevel().getData(ModAttachments.AUTO_START)
                                                            .setStartTime(GameConstants.getInTicks(0, seconds));
                                                    context.getSource().sendSuccess(() -> Component.literal("Set autoStart = " + seconds + "s."), true);
                                                    return 1;
                                                })
                                        )
                                )
                                .then(Commands.literal("bounds")
                                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                                .executes(context -> {
                                                    boolean enabled = BoolArgumentType.getBool(context, "enabled");
                                                    context.getSource().getLevel().getData(ModAttachments.GAME_STATE).setBound(enabled);
                                                    context.getSource().sendSuccess(() -> Component.literal("Set bounds enabled = " + enabled), true);
                                                    return 1;
                                                })
                                        )
                                )
                                .then(Commands.literal("restrictions")
                                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                                .executes(context -> {
                                                    boolean enabled = BoolArgumentType.getBool(context, "enabled");
                                                    com.mike5321.appletrain.config.ServerConfig.setEnforceGameplayRestrictions(enabled);
                                                    com.mike5321.appletrain.state.sync.StateSyncManager.syncServerConfigToAll(context.getSource().getServer());
                                                    context.getSource().sendSuccess(() -> Component.literal("Set enforceGameplayRestrictions = " + enabled), true);
                                                    return 1;
                                                })
                                        )
                                )
                        )
        );
    }

    private static int sendHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("set autoStart <0-60> | set bounds <true/false> | set restrictions <true/false> | /appletrain:story"), false);
        return 1;
    }

    private static int sendInfo(CommandSourceStack source) {
        GameState game = source.getLevel().getData(ModAttachments.GAME_STATE);
        AutoStartState autoStart = source.getLevel().getData(ModAttachments.AUTO_START);
        source.sendSuccess(() -> Component.literal(
                "GameSettings:"
                        + "\n  autoStartSeconds=" + (autoStart.getStartTime() / 20)
                        + "\n  bounds=" + game.isBound()
                        + "\n  enforceGameplayRestrictions=" + com.mike5321.appletrain.config.ServerConfig.isEnforceGameplayRestrictions()
        ), false);
        return 1;
    }
}
