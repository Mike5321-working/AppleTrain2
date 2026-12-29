package com.mike5321.appletrain.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Registers all 10 /appletrain:* commands on NeoForge {@link RegisterCommandsEvent}.
 * All commands require standard OP permission level 2 (no supporter checks or hardcoded UUIDs).
 */
public final class ModCommands {
    private ModCommands() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(ModCommands::onRegisterCommands);
    }

    private static void onRegisterCommands(final RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        com.mike5321.appletrain.train.TrainCommand.register(dispatcher);
        MapVariablesCommand.register(dispatcher);
        GameSettingsCommand.register(dispatcher);
        GiveRoomKeyCommand.register(dispatcher);
        StartCommand.register(dispatcher);
        StopCommand.register(dispatcher);
        SetVisualCommand.register(dispatcher);
        ForceRoleCommand.register(dispatcher);
        SetTimerCommand.register(dispatcher);
        SetMoneyCommand.register(dispatcher);
        UpdateDoorsCommand.register(dispatcher);
    }
}
