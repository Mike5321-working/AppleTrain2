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

        if (serverLevel.getData(ModAttachments.GAME_STATE).getGameMode() == com.mike5321.appletrain.api.ModGameModes.JOURNEY) return;
        List<ServerPlayer> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled);
        for (int i = 0; i < shuffled.size(); i++) giveKey(shuffled.get(i), i % 7 + 1);
    }

    public static void giveKey(ServerPlayer player, int room) {
        ItemStack key = new ItemStack(ModItems.KEY.get());
        key.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Room " + room)
                .withStyle(Style.EMPTY.withItalic(false).withColor(0xFF8C00)))));
        player.addItem(key);
    }

    @Override
    public void finalizeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
        GameState gameState = serverLevel.getData(ModAttachments.GAME_STATE);
        gameState.setMapEffect(ModMapEffects.HARPY_EXPRESS_LOBBY);
        gameState.getMapEffect().initializeMapEffects(serverLevel, players);
    }
}
