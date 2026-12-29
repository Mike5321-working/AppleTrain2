package com.mike5321.appletrain.command;

import com.mike5321.appletrain.command.argument.TimeOfDayArgumentType;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.TrainState;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.function.BiConsumer;

public final class SetVisualCommand {
    private SetVisualCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:setVisual")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("snow")
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(context -> execute(context.getSource(), "snow", TrainState::setSnow,
                                                BoolArgumentType.getBool(context, "enabled")))))
                        .then(Commands.literal("fog")
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(context -> execute(context.getSource(), "fog", TrainState::setFog,
                                                BoolArgumentType.getBool(context, "enabled")))))
                        .then(Commands.literal("hud")
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(context -> execute(context.getSource(), "hud", TrainState::setHud,
                                                BoolArgumentType.getBool(context, "enabled")))))
                        .then(Commands.literal("trainSpeed")
                                .then(Commands.argument("speed", IntegerArgumentType.integer(0))
                                        .executes(context -> execute(context.getSource(), "trainSpeed", TrainState::setSpeed,
                                                IntegerArgumentType.getInteger(context, "speed")))))
                        .then(Commands.literal("time")
                                .then(Commands.argument("timeOfDay", TimeOfDayArgumentType.timeOfDay())
                                        .executes(context -> execute(context.getSource(), "time", TrainState::setTimeOfDay,
                                                TimeOfDayArgumentType.getTimeOfDay(context, "timeOfDay")))))
                        .then(Commands.literal("resetMapEffects")
                                .executes(context -> reset(context.getSource())))
                        .then(Commands.literal("info")
                                .executes(context -> sendInfo(context.getSource())))
        );
    }

    private static int sendInfo(CommandSourceStack source) {
        TrainState train = source.getLevel().getData(ModAttachments.TRAIN_STATE);
        source.sendSuccess(() -> Component.literal(
                "TrainVisuals: speed=" + train.getSpeed()
                        + ", snow=" + train.getSnowFlag()
                        + ", fog=" + train.isFoggy()
                        + ", hud=" + train.hasHud()
                        + ", timeOfDay=" + train.getTimeOfDay()
        ), false);
        return 1;
    }

    private static int reset(CommandSourceStack source) {
        source.getLevel().getData(ModAttachments.GAME_STATE)
                .getMapEffect()
                .initializeMapEffects(source.getLevel(), source.getLevel().players());
        source.sendSuccess(() -> Component.literal("Reset map effects for current preset."), true);
        return 1;
    }

    private static <T> int execute(CommandSourceStack source, String label, BiConsumer<TrainState, T> consumer, T value) {
        TrainState train = source.getLevel().getData(ModAttachments.TRAIN_STATE);
        if (label.equals("trainSpeed") && train.modular()) {
            source.sendFailure(Component.literal("请用 /appletrain:train speed <km/h> 调整模块化列车速度"));
            return 0;
        }
        consumer.accept(train, value);
        source.sendSuccess(() -> Component.literal("Set visual " + label + " = " + value), true);
        return 1;
    }
}
