package com.mike5321.appletrain.command;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.saved.RoleWeightSavedData;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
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
                        .then(Commands.literal("weights")
                                .then(Commands.literal("check")
                                        .executes(context -> {
                                            RoleWeightSavedData.get(context.getSource().getServer()).checkWeights(context.getSource());
                                            return 1;
                                        })
                                )
                                .then(Commands.literal("reset")
                                        .executes(context -> {
                                            RoleWeightSavedData.get(context.getSource().getServer()).reset();
                                            context.getSource().sendSuccess(() -> Component.literal("Reset all role weights."), true);
                                            return 1;
                                        })
                                )
                                .then(Commands.literal("set")
                                        .then(Commands.literal("killer")
                                                .then(Commands.argument("player", EntityArgument.player())
                                                        .then(Commands.argument("times", IntegerArgumentType.integer(0))
                                                                .executes(context -> {
                                                                    RoleWeightSavedData.get(context.getSource().getServer()).setKillerRounds(
                                                                            context.getSource(),
                                                                            EntityArgument.getPlayer(context, "player"),
                                                                            IntegerArgumentType.getInteger(context, "times")
                                                                    );
                                                                    return 1;
                                                                })
                                                        )
                                                )
                                        )
                                        .then(Commands.literal("vigilante")
                                                .then(Commands.argument("player", EntityArgument.player())
                                                        .then(Commands.argument("times", IntegerArgumentType.integer(0))
                                                                .executes(context -> {
                                                                    RoleWeightSavedData.get(context.getSource().getServer()).setVigilanteRounds(
                                                                            context.getSource(),
                                                                            EntityArgument.getPlayer(context, "player"),
                                                                            IntegerArgumentType.getInteger(context, "times")
                                                                    );
                                                                    return 1;
                                                                })
                                                        )
                                                )
                                        )
                                )
                        )
                        .then(Commands.literal("set")
                                .then(Commands.literal("weights")
                                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                                .executes(context -> {
                                                    boolean enabled = BoolArgumentType.getBool(context, "enabled");
                                                    context.getSource().getLevel().getData(ModAttachments.GAME_STATE).setWeightsEnabled(enabled);
                                                    RoleWeightSavedData.get(context.getSource().getServer()).reset();
                                                    context.getSource().sendSuccess(() -> Component.literal("Set role weights enabled = " + enabled + " (weights reset)."), true);
                                                    return 1;
                                                })
                                        )
                                )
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
                                .then(Commands.literal("backfireChancePerInnocentKill")
                                        .then(Commands.argument("chancePerKill", FloatArgumentType.floatArg(0, 1))
                                                .executes(context -> {
                                                    float chance = FloatArgumentType.getFloat(context, "chancePerKill");
                                                    context.getSource().getLevel().getData(ModAttachments.GAME_STATE)
                                                            .setBackfireChancePerInnocentKill(chance);
                                                    context.getSource().sendSuccess(() -> Component.literal("Set backfireChancePerInnocentKill = " + chance), true);
                                                    return 1;
                                                })
                                        )
                                )
                                .then(Commands.literal("secretMurderRoundChance")
                                        .then(Commands.argument("chance", FloatArgumentType.floatArg(0, 1))
                                                .executes(context -> {
                                                    float chance = FloatArgumentType.getFloat(context, "chance");
                                                    context.getSource().getLevel().getData(ModAttachments.GAME_STATE)
                                                            .setSecretMurderRoundChance(chance);
                                                    context.getSource().sendSuccess(() -> Component.literal("Set secretMurderRoundChance = " + chance), true);
                                                    return 1;
                                                })
                                        )
                                )
                                .then(Commands.literal("roleDividend")
                                        .then(Commands.literal("killer")
                                                .then(Commands.argument("dividend", IntegerArgumentType.integer(3))
                                                        .executes(context -> {
                                                            int dividend = IntegerArgumentType.getInteger(context, "dividend");
                                                            context.getSource().getLevel().getData(ModAttachments.GAME_STATE)
                                                                    .setKillerDividend(dividend);
                                                            context.getSource().sendSuccess(() -> Component.literal("Set killerDividend = " + dividend), true);
                                                            return 1;
                                                        })
                                                )
                                        )
                                        .then(Commands.literal("vigilante")
                                                .then(Commands.argument("dividend", IntegerArgumentType.integer(3))
                                                        .executes(context -> {
                                                            int dividend = IntegerArgumentType.getInteger(context, "dividend");
                                                            context.getSource().getLevel().getData(ModAttachments.GAME_STATE)
                                                                    .setVigilanteDividend(dividend);
                                                            context.getSource().sendSuccess(() -> Component.literal("Set vigilanteDividend = " + dividend), true);
                                                            return 1;
                                                        })
                                                )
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
        source.sendSuccess(() -> Component.translatable("appletrain.game_settings.help"), false);
        return 1;
    }

    private static int sendInfo(CommandSourceStack source) {
        GameState game = source.getLevel().getData(ModAttachments.GAME_STATE);
        AutoStartState autoStart = source.getLevel().getData(ModAttachments.AUTO_START);
        source.sendSuccess(() -> Component.literal(
                "GameSettings:"
                        + "\n  weightsEnabled=" + game.areWeightsEnabled()
                        + "\n  autoStartSeconds=" + (autoStart.getStartTime() / 20)
                        + "\n  backfireChancePerInnocentKill=" + game.getBackfireChancePerInnocentKill()
                        + "\n  secretMurderRoundChance=" + game.getSecretMurderRoundChance()
                        + "\n  killerDividend=" + game.getKillerDividend()
                        + ", vigilanteDividend=" + game.getVigilanteDividend()
                        + "\n  bounds=" + game.isBound()
                        + "\n  enforceGameplayRestrictions=" + com.mike5321.appletrain.config.ServerConfig.isEnforceGameplayRestrictions()
        ), false);
        return 1;
    }
}
