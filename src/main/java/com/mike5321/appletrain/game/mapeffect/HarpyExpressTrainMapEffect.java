package com.mike5321.appletrain.game.mapeffect;

import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

public abstract class HarpyExpressTrainMapEffect extends MapEffect {
    public HarpyExpressTrainMapEffect(ResourceLocation identifier) {
        super(identifier);
    }

    @Override
    public void initializeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
        TrainState trainState = serverLevel.getData(ModAttachments.TRAIN_STATE);
        trainState.setSnow(true);
        trainState.setFog(true);
        trainState.setHud(true);
        trainState.setSpeed(130);
        trainState.setTime(0);
    }

    /** Called once after the mode has issued its loadout, never by /setVisual. */
    public static void distributeLegacyRooms(List<ServerPlayer> players) {
        List<ServerPlayer> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled);
        int roomNumber = 0;
        for (ServerPlayer player : shuffled) {
            roomNumber = roomNumber % 7 + 1;
            giveRoom(player, "Room " + roomNumber, roomNumber);
        }
    }

    public static void giveKey(ServerPlayer player, int roomNumber) {
        giveKey(player, "Room " + roomNumber);
    }

    private static void giveKey(ServerPlayer player, String room) {
        player.serverLevel().getData(ModAttachments.TRUNKS).assign(player.getUUID(), room);
        ItemStack keyStack = new ItemStack(ModItems.KEY.get());
        keyStack.update(DataComponents.LORE, ItemLore.EMPTY,
                lore -> new ItemLore(List.of(Component.literal(room)
                        .withStyle(Style.EMPTY.withItalic(false).withColor(0xFF8C00)))));
        player.addItem(keyStack);
    }

    public static void giveRoom(ServerPlayer player, String room, int legacyNumber) {
        giveKey(player, room);

        ItemStack letter = new ItemStack(ModItems.LETTER.get());
        letter.set(DataComponents.ITEM_NAME, Component.translatable(letter.getDescriptionId()));
        int letterColor = 0xC5AE8B;
        String tipString = "tip.letter.";
        letter.update(DataComponents.LORE, ItemLore.EMPTY, lore -> {
            List<Component> lines = new ArrayList<>();
            UnaryOperator<Style> stylizer = style -> style.withItalic(false).withColor(letterColor);

            Component displayName = player.getDisplayName();
            String nameStr = displayName != null ? displayName.getString() : player.getName().getString();
            if (!nameStr.isEmpty() && nameStr.charAt(nameStr.length() - 1) == '\uE780') {
                nameStr = nameStr.substring(0, nameStr.length() - 1);
            }

            lines.add(Component.translatable(tipString + "name", nameStr)
                    .withStyle(style -> style.withItalic(false).withColor(0xFFFFFF)));
            lines.add(Component.translatable(tipString + "room").withStyle(stylizer));
            lines.add(Component.translatable(tipString + "tooltip1",
                    legacyNumber == 0 ? Component.literal(room) : Component.translatable(tipString + "room." + switch (legacyNumber) {
                        case 1 -> "grand_suite";
                        case 2, 3 -> "cabin_suite";
                        default -> "twin_cabin";
                    })).withStyle(stylizer));
            lines.add(Component.translatable(tipString + "tooltip2").withStyle(stylizer));

            return new ItemLore(lines);
        });
        player.addItem(letter);
    }

    @Override
    public void finalizeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
        GameState gameState = serverLevel.getData(ModAttachments.GAME_STATE);
        gameState.setMapEffect(ModMapEffects.HARPY_EXPRESS_LOBBY);
        gameState.getMapEffect().initializeMapEffects(serverLevel, players);
    }
}
