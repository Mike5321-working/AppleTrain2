package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;



/**
 * Prevents vanilla {@code ChunkMap} packets from overwriting, unloading, or shrinking active
 * staged scenery chunks mid-journey.
 *
 * <p>CRITICAL: Every hook injects strictly AFTER {@code PacketUtils.ensureRunningOnSameThread}
 * so deferred chunk maps are mutated exclusively on the main client render thread (never on the
 * Netty network I/O thread).
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientChunkProtectionMixin {
    private static final String ENSURE_MAIN_THREAD =
            "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread("
                    + "Lnet/minecraft/network/protocol/Packet;"
                    + "Lnet/minecraft/network/PacketListener;"
                    + "Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @Shadow
    private ClientLevel level;

    @Inject(
            method = "handleLevelChunkWithLight",
            at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD, shift = At.Shift.AFTER),
            cancellable = true
    )
    private void appletrain$deferVanillaChunkInStagingBand(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        if (SceneryClientManager.isProtectedStagingSlot(packet.getX(), packet.getZ())) {
            SceneryClientManager.deferVanillaChunkPacket(this.level, packet);
            ci.cancel();
        }
    }

    @Inject(
            method = "handleForgetLevelChunk",
            at = @At(value = "INVOKE", target = ENSURE_MAIN_THREAD, shift = At.Shift.AFTER),
            cancellable = true
    )
    private void appletrain$preventStagingChunkDrop(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        if (SceneryClientManager.isProtectedStagingSlot(packet.pos().x, packet.pos().z)) {
            SceneryClientManager.removeDeferredVanillaChunk(packet.pos().x, packet.pos().z);
            ci.cancel();
        }
    }

    // Clamp before the cache is resized. Shrinking and expanding it again loses the outer slots.
    @ModifyArg(method = "handleSetChunkCacheRadius", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;updateViewRadius(I)V"))
    private int appletrain$preserveSceneryChunkStorageRadius(int original) {
        return SceneryClientManager.isViewCapacityPrimed()
                ? Math.max(original, SceneryClientManager.storageRadius()) : original;
    }
}
