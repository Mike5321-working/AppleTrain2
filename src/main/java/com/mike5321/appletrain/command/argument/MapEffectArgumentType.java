package com.mike5321.appletrain.command.argument;

import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.ModMapEffects;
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

public class MapEffectArgumentType implements ArgumentType<ResourceLocation> {
    private static final Collection<String> EXAMPLES = Stream.of(
                    ModMapEffects.GENERIC,
                    ModMapEffects.HARPY_EXPRESS_NIGHT
            )
            .map(effect -> effect.identifier.toString())
            .toList();

    private static final DynamicCommandExceptionType INVALID_MAP_EFFECT_EXCEPTION = new DynamicCommandExceptionType(
            id -> Component.translatableEscape("appletrain.argument.map_effect.invalid", id)
    );

    @Override
    public ResourceLocation parse(StringReader reader) throws CommandSyntaxException {
        return ResourceLocation.read(reader);
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        return context.getSource() instanceof SharedSuggestionProvider
                ? SharedSuggestionProvider.suggestResource(ModMapEffects.MAP_EFFECTS.keySet(), builder)
                : Suggestions.empty();
    }

    @Override
    public Collection<String> getExamples() {
        return EXAMPLES;
    }

    public static MapEffectArgumentType mapEffect() {
        return new MapEffectArgumentType();
    }

    public static MapEffect getMapEffect(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
        ResourceLocation id = context.getArgument(name, ResourceLocation.class);
        MapEffect mapEffect = ModMapEffects.fromId(id);
        if (mapEffect == null) {
            throw INVALID_MAP_EFFECT_EXCEPTION.create(id);
        }
        return mapEffect;
    }
}
