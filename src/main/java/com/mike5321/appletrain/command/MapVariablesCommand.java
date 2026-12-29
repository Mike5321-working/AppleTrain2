package com.mike5321.appletrain.command;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.command.argument.GameModeArgumentType;
import com.mike5321.appletrain.command.argument.MapEffectArgumentType;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.RotationArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

public final class MapVariablesCommand {
    private MapVariablesCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:mapVariables")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("help")
                                .executes(context -> sendHelp(context.getSource()))
                        )
                        .then(Commands.literal("info")
                                .executes(context -> sendInfo(context.getSource()))
                        )
                        .then(Commands.literal("set")
                                .then(Commands.literal("gameModeAndMapEffect")
                                        .then(Commands.argument("gameMode", GameModeArgumentType.gameMode())
                                                .then(Commands.argument("mapEffect", MapEffectArgumentType.mapEffect())
                                                        .executes(context -> setDefaultGameModeAndMapEffect(
                                                                context.getSource(),
                                                                GameModeArgumentType.getGameMode(context, "gameMode"),
                                                                MapEffectArgumentType.getMapEffect(context, "mapEffect")
                                                        ))
                                                )
                                        )
                                )
                                .then(Commands.literal("spawnPosition")
                                        .then(Commands.argument("location", Vec3Argument.vec3())
                                                .then(Commands.argument("rotation", RotationArgument.rotation())
                                                        .executes(context -> setPosWithOrientation(
                                                                context.getSource(), "spawnPosition",
                                                                Vec3Argument.getCoordinates(context, "location"),
                                                                RotationArgument.getRotation(context, "rotation"),
                                                                pos -> getMapVars(context).setSpawnPos(pos)
                                                        ))
                                                )
                                        )
                                )
                                .then(Commands.literal("spectatorSpawnPosition")
                                        .then(Commands.argument("location", Vec3Argument.vec3())
                                                .then(Commands.argument("rotation", RotationArgument.rotation())
                                                        .executes(context -> setPosWithOrientation(
                                                                context.getSource(), "spectatorSpawnPosition",
                                                                Vec3Argument.getCoordinates(context, "location"),
                                                                RotationArgument.getRotation(context, "rotation"),
                                                                pos -> getMapVars(context).setSpectatorSpawnPos(pos)
                                                        ))
                                                )
                                        )
                                )
                                .then(Commands.literal("readyArea")
                                        .then(Commands.argument("from", Vec3Argument.vec3())
                                                .then(Commands.argument("to", Vec3Argument.vec3())
                                                        .executes(context -> setBox(
                                                                context.getSource(), "readyArea",
                                                                Vec3Argument.getCoordinates(context, "from"),
                                                                Vec3Argument.getCoordinates(context, "to"),
                                                                box -> getMapVars(context).setReadyArea(box)
                                                        ))
                                                )
                                        )
                                )
                                .then(Commands.literal("playAreaOffset")
                                        .then(Commands.argument("offset", Vec3Argument.vec3(true))
                                                .executes(context -> setValue(
                                                        context.getSource(), "playAreaOffset",
                                                        BlockPos.containing(Vec3Argument.getVec3(context, "offset")),
                                                        offset -> getMapVars(context).setPlayAreaOffset(offset)
                                                ))
                                        )
                                )
                                .then(Commands.literal("playArea")
                                        .then(Commands.argument("from", Vec3Argument.vec3())
                                                .then(Commands.argument("to", Vec3Argument.vec3())
                                                        .executes(context -> setBox(
                                                                context.getSource(), "playArea",
                                                                Vec3Argument.getCoordinates(context, "from"),
                                                                Vec3Argument.getCoordinates(context, "to"),
                                                                box -> getMapVars(context).setPlayArea(box)
                                                        ))
                                                )
                                        )
                                )
                                .then(Commands.literal("resetTemplateArea")
                                        .then(Commands.argument("from", Vec3Argument.vec3())
                                                .then(Commands.argument("to", Vec3Argument.vec3())
                                                        .executes(context -> setBox(
                                                                context.getSource(), "resetTemplateArea",
                                                                Vec3Argument.getCoordinates(context, "from"),
                                                                Vec3Argument.getCoordinates(context, "to"),
                                                                box -> getMapVars(context).setResetTemplateArea(box)
                                                        ))
                                                )
                                        )
                                )
                                .then(Commands.literal("resetPasteOffset")
                                        .then(Commands.argument("offset", Vec3Argument.vec3(true))
                                                .executes(context -> setValue(
                                                        context.getSource(), "resetPasteOffset",
                                                        BlockPos.containing(Vec3Argument.getVec3(context, "offset")),
                                                        offset -> getMapVars(context).setResetPasteOffset(offset)
                                                ))
                                        )
                                )
                        )
        );
    }

    private static @NotNull MapVariablesState getMapVars(CommandContext<CommandSourceStack> context) {
        return context.getSource().getLevel().getData(ModAttachments.MAP_VARIABLES);
    }

    private static int sendHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("appletrain.map_variables.help"), false);
        return 1;
    }

    private static int sendInfo(CommandSourceStack source) {
        MapVariablesState vars = source.getLevel().getData(ModAttachments.MAP_VARIABLES);
        GameState game = source.getLevel().getData(ModAttachments.GAME_STATE);
        source.sendSuccess(() -> Component.literal(
                "MapVariables:"
                        + "\n  gameMode=" + game.getGameMode().identifier
                        + ", mapEffect=" + game.getMapEffect().identifier
                        + "\n  spawnPos=" + vars.getSpawnPos()
                        + "\n  spectatorSpawnPos=" + vars.getSpectatorSpawnPos()
                        + "\n  readyArea=" + vars.getReadyArea()
                        + "\n  playAreaOffset=" + vars.getPlayAreaOffset().toShortString()
                        + "\n  playArea=" + vars.getPlayArea()
                        + "\n  resetTemplateArea=" + vars.getResetTemplateArea()
                        + "\n  resetPasteOffset=" + vars.getResetPasteOffset().toShortString()
                        + "\n  legacyCcaImported=" + vars.isLegacyCcaImported()
        ), false);
        return 1;
    }

    private static int setDefaultGameModeAndMapEffect(CommandSourceStack source, GameMode gameMode, MapEffect mapEffect) {
        GameState gameState = source.getLevel().getData(ModAttachments.GAME_STATE);
        if (gameState.getGameStatus() != GameState.GameStatus.INACTIVE) {
            source.sendFailure(Component.translatable("game.start_error.game_running"));
            return 0;
        }
        gameState.setGameMode(gameMode);
        gameState.setMapEffect(mapEffect);
        mapEffect.initializeMapEffects(source.getLevel(), source.getLevel().players());
        source.sendSuccess(() -> Component.translatable(
                "appletrain.map_variables.set",
                "gameModeAndMapEffect",
                gameMode.identifier + " / " + mapEffect.identifier
        ), true);
        return 1;
    }

    private static <T> int setValue(CommandSourceStack source, String valueName, T value, Consumer<T> consumer) {
        consumer.accept(value);
        source.sendSuccess(() -> Component.translatable("appletrain.map_variables.set", valueName, value.toString()), true);
        return 1;
    }

    private static int setPosWithOrientation(CommandSourceStack source, String valueName,
                                             Coordinates location, Coordinates rotation,
                                             Consumer<MapVariablesState.PosWithOrientation> consumer) {
        Vec3 absolutePos = location.getPosition(source);
        Vec2 absoluteRotation = rotation.getRotation(source);
        return setValue(source, valueName,
                new MapVariablesState.PosWithOrientation(absolutePos, absoluteRotation.y, absoluteRotation.x),
                consumer);
    }

    private static int setBox(CommandSourceStack source, String valueName,
                              Coordinates from, Coordinates to, Consumer<AABB> consumer) {
        return setValue(source, valueName, new AABB(from.getPosition(source), to.getPosition(source)), consumer);
    }
}
