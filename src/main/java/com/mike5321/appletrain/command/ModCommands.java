package com.mike5321.appletrain.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class ModCommands {
    private ModCommands() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(ModCommands::onRegisterCommands);
    }

    private static void onRegisterCommands(final RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        MapVariablesCommand.register(dispatcher);
        GameSettingsCommand.register(dispatcher);
        GiveRoomKeyCommand.register(dispatcher);
        StartCommand.register(dispatcher);
        StopCommand.register(dispatcher);
        SetVisualCommand.register(dispatcher);
        StoryCommand.register(dispatcher);
        SetTimerCommand.register(dispatcher);
        UpdateDoorsCommand.register(dispatcher);
    }
}
