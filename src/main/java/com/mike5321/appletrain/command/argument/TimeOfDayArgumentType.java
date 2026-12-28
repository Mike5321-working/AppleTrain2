package com.mike5321.appletrain.command.argument;

import com.mike5321.appletrain.state.world.TrainState;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.serialization.Codec;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.StringRepresentableArgument;
import net.minecraft.util.StringRepresentable;

import java.util.Locale;

public class TimeOfDayArgumentType extends StringRepresentableArgument<TrainState.TimeOfDay> {
    private static final Codec<TrainState.TimeOfDay> CODEC = StringRepresentable.fromEnumWithMapping(
            TrainState.TimeOfDay::values,
            name -> name.toLowerCase(Locale.ROOT)
    );

    private TimeOfDayArgumentType() {
        super(CODEC, TrainState.TimeOfDay::values);
    }

    public static TimeOfDayArgumentType timeOfDay() {
        return new TimeOfDayArgumentType();
    }

    public static TrainState.TimeOfDay getTimeOfDay(CommandContext<CommandSourceStack> context, String name) {
        return context.getArgument(name, TrainState.TimeOfDay.class);
    }

    @Override
    protected String convertId(String id) {
        return id.toLowerCase(Locale.ROOT);
    }
}
