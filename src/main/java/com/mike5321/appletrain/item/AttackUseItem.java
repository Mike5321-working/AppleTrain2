package com.mike5321.appletrain.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

public interface AttackUseItem {
    void triggerAttackUseClient(Player player);

    void triggerAttackUseServer(ServerPlayer player);
}
