package com.mike5321.appletrain.mixin;

import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.game.story.JourneyState;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(
            method = "handlePlayerAction",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
                    shift = At.Shift.AFTER
            ),
            cancellable = true
    )
    private void appletrain$preventBoundDropOrSwapServer(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        ServerboundPlayerActionPacket.Action action = packet.getAction();
        if (action != ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND
                && action != ServerboundPlayerActionPacket.Action.DROP_ITEM
                && action != ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS) {
            return;
        }
        if (!GameplayHooks.isPlayerAliveAndSurvival(this.player)) {
            return;
        }
        if (JourneyState.boundItem(this.player.getMainHandItem())) {
            this.player.inventoryMenu.sendAllDataToRemote();
            ci.cancel();
        }
    }

    // Bound cargo can only change hands via the bilateral journey transaction.
    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
            shift = At.Shift.AFTER), cancellable = true)
    private void appletrain$protectCargo(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        var menu = this.player.containerMenu;
        int slot = packet.getSlotNum();
        int swap = packet.getButtonNum();
        if (JourneyState.boundItem(menu.getCarried())
                || slot >= 0 && slot < menu.slots.size() && JourneyState.boundItem(menu.getSlot(slot).getItem())
                || packet.getClickType() == ClickType.SWAP && swap >= 0 && swap < 9
                    && JourneyState.boundItem(this.player.getInventory().getItem(swap))) {
            menu.sendAllDataToRemote();
            ci.cancel();
        }
    }
}
