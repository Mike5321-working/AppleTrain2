package com.mike5321.appletrain.command;

import com.mike5321.appletrain.registry.ModItems;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;

public final class GiveRoomKeyCommand {
    private GiveRoomKeyCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("appletrain:giveRoomKey")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("roomName", StringArgumentType.string())
                                .executes(context -> giveRoomKey(context.getSource(), StringArgumentType.getString(context, "roomName")))
                        )
        );
    }

    private static int giveRoomKey(CommandSourceStack source, String roomName) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack stack = new ItemStack(ModItems.KEY.get());
        stack.update(DataComponents.LORE, ItemLore.EMPTY,
                lore -> new ItemLore(List.of(Component.literal(roomName)
                        .withStyle(Style.EMPTY.withItalic(false).withColor(0xFF8C00)))));
        player.addItem(stack);
        source.sendSuccess(() -> Component.literal("Gave room key '" + roomName + "' to " + player.getName().getString()), true);
        return 1;
    }
}
