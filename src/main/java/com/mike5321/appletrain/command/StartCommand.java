package com.mike5321.appletrain.command;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.command.argument.GameModeArgumentType;
import com.mike5321.appletrain.command.argument.MapEffectArgumentType;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainService;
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
                        .executes(c -> execute(c.getSource(), com.mike5321.appletrain.api.ModGameModes.BAIYU,
                                com.mike5321.appletrain.api.ModMapEffects.HARPY_EXPRESS_NIGHT, -1))
                        .then(Commands.argument("gameMode", GameModeArgumentType.gameMode())
                                .then(Commands.argument("mapEffect", MapEffectArgumentType.mapEffect())
                                        .then(Commands.argument("startTimeInMinutes", IntegerArgumentType.integer(1))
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
        GameState game = source.getLevel().getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() != GameState.GameStatus.INACTIVE) {
            source.sendFailure(Component.translatable("game.start_error.game_running"));
            return 0;
        }
        if (TrainService.occupied(source.getLevel())) {
            source.sendFailure(Component.translatable("game.start_error.train_busy"));
            return 0;
        }
        if (!TrainGame.selected(source.getLevel())) {
            source.sendFailure(Component.literal("请先选择模块化列车方案，例如 /appletrain:train select demo"));
            return 0;
        }
        if (GameplayHooks.getReadyPlayerCount(source.getLevel()) < gameMode.minPlayerCount) {
            source.sendFailure(Component.translatable("game.start_error.not_enough_players", gameMode.minPlayerCount));
            return 0;
        }
        if (gameMode == com.mike5321.appletrain.api.ModGameModes.BAIYU && GameplayHooks.getReadyPlayerCount(source.getLevel()) > 40) {
            source.sendFailure(Component.literal("白榆线最多支持 40 名乘客。"));
            return 0;
        }
        int startMinutes = minutes >= 0 ? minutes : gameMode.defaultStartTime;
        GameplayHooks.startGame(source.getLevel(), gameMode, mapEffect, GameConstants.getInTicks(startMinutes, 0));
        if (game.getGameStatus() != GameState.GameStatus.INACTIVE || TrainService.occupied(source.getLevel())) return 1;
        source.sendFailure(Component.translatable("game.start_error.train_check"));
        return 0;
    }
}
