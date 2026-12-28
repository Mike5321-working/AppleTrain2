package com.mike5321.appletrain.command;

import com.mike5321.appletrain.state.saved.RoleWeightSavedData;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;

public final class ForceRoleCommand {
    private ForceRoleCommand() {
    }

    public static void register(@NotNull CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:forceRole")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("killer")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .executes(context -> forceKiller(context.getSource(), EntityArgument.getPlayers(context, "players")))
                                )
                        )
                        .then(Commands.literal("vigilante")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .executes(context -> forceVigilante(context.getSource(), EntityArgument.getPlayers(context, "players")))
                                )
                        )
        );
    }

    private static int forceKiller(@NotNull CommandSourceStack source, @NotNull Collection<ServerPlayer> players) {
        RoleWeightSavedData data = RoleWeightSavedData.get(source.getServer());
        for (ServerPlayer player : players) {
            data.addForcedKiller(player.getUUID());
        }
        source.sendSuccess(() -> Component.literal("Forced " + players.size() + " player(s) as Killer for next round."), true);
        return players.size();
    }

    private static int forceVigilante(@NotNull CommandSourceStack source, @NotNull Collection<ServerPlayer> players) {
        RoleWeightSavedData data = RoleWeightSavedData.get(source.getServer());
        for (ServerPlayer player : players) {
            data.addForcedVigilante(player.getUUID());
        }
        source.sendSuccess(() -> Component.literal("Forced " + players.size() + " player(s) as Vigilante for next round."), true);
        return players.size();
    }
}
