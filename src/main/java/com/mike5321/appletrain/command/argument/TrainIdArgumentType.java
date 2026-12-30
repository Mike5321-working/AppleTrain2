package com.mike5321.appletrain.command.argument;

import com.mike5321.appletrain.train.TrainTemplate;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

import java.util.Collection;
import java.util.List;

/**
 * Single-token modular train identifier argument that accepts Chinese characters,
 * ASCII letters, digits, '_', '-' and '.' (both unquoted and quoted).
 */
public final class TrainIdArgumentType implements ArgumentType<String> {
    private static final Collection<String> EXAMPLES = List.of("coach", "车头", "餐车_1", "雪原-隧道");
    private static final DynamicCommandExceptionType INVALID_ID =
            new DynamicCommandExceptionType(message -> Component.literal(message.toString()));

    private TrainIdArgumentType() {
    }

    public static TrainIdArgumentType trainId() {
        return new TrainIdArgumentType();
    }

    public static String getId(CommandContext<CommandSourceStack> context, String name) {
        return context.getArgument(name, String.class);
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        String value;
        if (reader.canRead() && StringReader.isQuotedStringStart(reader.peek())) {
            value = reader.readQuotedString();
        } else {
            while (reader.canRead() && !Character.isWhitespace(reader.peek())) {
                reader.skip();
            }
            value = reader.getString().substring(start, reader.getCursor());
        }
        try {
            return TrainTemplate.id(value);
        } catch (IllegalArgumentException invalid) {
            reader.setCursor(start);
            throw INVALID_ID.createWithContext(reader, invalid.getMessage());
        }
    }

    @Override
    public Collection<String> getExamples() {
        return EXAMPLES;
    }
}
