package com.mike5321.appletrain.mixin;

import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;

    @Shadow
    private boolean clientIsFloating;

    @Shadow
    public abstract void resetPosition();

    @Inject(
            method = "handleMovePlayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;isPassenger()Z"
            ),
            cancellable = true
    )
    private void appletrain$keepServerDraggedPosition(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!this.player.isPassenger()
                && this.player.hasData(ModAttachments.PLAYER_DOWNED)
                && this.player.getData(ModAttachments.PLAYER_DOWNED).isBeingDragged()) {
            float yRot = Mth.wrapDegrees(packet.getYRot(this.player.getYRot()));
            float xRot = Mth.wrapDegrees(packet.getXRot(this.player.getXRot()));
            this.player.setYRot(yRot);
            this.player.setXRot(xRot);
            this.player.setYHeadRot(yRot);
            this.resetPosition();
            this.clientIsFloating = false;
            this.player.serverLevel().getChunkSource().move(this.player);
            ci.cancel();
        }
    }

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
