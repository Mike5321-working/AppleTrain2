package com.mike5321.appletrain.command.argument;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModGameModes;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

public class GameModeArgumentType implements ArgumentType<ResourceLocation> {
    private static final Collection<String> EXAMPLES = Stream.of(
                    ModGameModes.MURDER,
                    ModGameModes.DISCOVERY,
                    ModGameModes.LOOSE_ENDS,
                    ModGameModes.SECRET_MURDER
            )
            .map(mode -> mode.identifier.toString())
            .toList();

    private static final DynamicCommandExceptionType INVALID_GAME_MODE_EXCEPTION = new DynamicCommandExceptionType(
            id -> Component.translatableEscape("appletrain.argument.game_mode.invalid", id)
    );

    @Override
    public ResourceLocation parse(StringReader reader) throws CommandSyntaxException {
        return ResourceLocation.read(reader);
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        return context.getSource() instanceof SharedSuggestionProvider
                ? SharedSuggestionProvider.suggestResource(ModGameModes.GAME_MODES.keySet(), builder)
                : Suggestions.empty();
    }

    @Override
    public Collection<String> getExamples() {
        return EXAMPLES;
    }

    public static GameModeArgumentType gameMode() {
        return new GameModeArgumentType();
    }

    public static GameMode getGameMode(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
        ResourceLocation id = context.getArgument(name, ResourceLocation.class);
        GameMode gameMode = ModGameModes.fromId(id);
        if (gameMode == null) {
            throw INVALID_GAME_MODE_EXCEPTION.create(id);
        }
        return gameMode;
    }
}
