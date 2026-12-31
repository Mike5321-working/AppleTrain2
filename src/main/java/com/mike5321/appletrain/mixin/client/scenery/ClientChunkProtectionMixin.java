package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents vanilla {@code ChunkMap} packets from overwriting or unloading active staged scenery
 * chunks mid-journey, while deferring vanilla chunks so they restore cleanly once the journey ends.
 */
@Mixin(ClientPacketListener.class)
public class ClientChunkProtectionMixin {
    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"), cancellable = true)
    private void appletrain$deferVanillaChunkInStagingBand(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        if (SceneryClientManager.isProtectedStagingSlot(packet.getX(), packet.getZ())) {
            SceneryClientManager.deferVanillaChunkPacket(packet);
            ci.cancel();
        }
    }

    @Inject(method = "handleForgetLevelChunk", at = @At("HEAD"), cancellable = true)
    private void appletrain$preventStagingChunkDrop(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        if (SceneryClientManager.isProtectedStagingSlot(packet.pos().x, packet.pos().z)) {
            SceneryClientManager.removeDeferredVanillaChunk(packet.pos().x, packet.pos().z);
            ci.cancel();
        }
    }
}
