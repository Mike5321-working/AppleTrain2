package com.mike5321.appletrain.command;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.command.argument.GameModeArgumentType;
import com.mike5321.appletrain.command.argument.MapEffectArgumentType;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class StartCommand {
    private StartCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:start")
                        .requires(source -> source.hasPermission(2))
                        .executes(c -> execute(c.getSource(), com.mike5321.appletrain.api.ModGameModes.JOURNEY,
                                com.mike5321.appletrain.api.ModMapEffects.HARPY_EXPRESS_NIGHT, -1))
                        .then(Commands.argument("gameMode", GameModeArgumentType.gameMode())
                                .then(Commands.argument("mapEffect", MapEffectArgumentType.mapEffect())
                                        .then(Commands.argument("startTimeInMinutes", IntegerArgumentType.integer(1, 240))
                                                .executes(context -> execute(
                                                        context.getSource(),
                                                        GameModeArgumentType.getGameMode(context, "gameMode"),
                                                        MapEffectArgumentType.getMapEffect(context, "mapEffect"),
                                                        IntegerArgumentType.getInteger(context, "startTimeInMinutes")
                                                ))
                                        )
                                        .executes(context -> execute(
                                                context.getSource(),
                                                GameModeArgumentType.getGameMode(context, "gameMode"),
                                                MapEffectArgumentType.getMapEffect(context, "mapEffect"),
                                                -1
                                        ))
                                )
                        )
        );
    }

    private static int execute(CommandSourceStack source, GameMode gameMode, MapEffect mapEffect, int minutes) {
        if (source.getLevel().getData(ModAttachments.GAME_STATE).isRunning()) {
            source.sendFailure(Component.translatable("game.start_error.game_running"));
            return 0;
        }
        int startMinutes = minutes >= 0 ? minutes : gameMode.defaultStartTime;
        GameplayHooks.startGame(source.getLevel(), gameMode, mapEffect, GameConstants.getInTicks(startMinutes, 0));
        return source.getLevel().getData(ModAttachments.GAME_STATE).getGameStatus()
                == com.mike5321.appletrain.state.world.GameState.GameStatus.STARTING ? 1 : 0;
    }
}
