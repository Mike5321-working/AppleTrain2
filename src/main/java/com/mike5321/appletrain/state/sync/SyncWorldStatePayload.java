package com.mike5321.appletrain.state.sync;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.network.ClientNetworkHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

/**
 * S2C payload synchronizing one world-level state attachment to clients.
 */
public record SyncWorldStatePayload(WorldStateKind kind, CompoundTag data) implements CustomPacketPayload {
    public static final Type<SyncWorldStatePayload> TYPE =
            new Type<>(AppleTrainMod.id("sync_world_state"));

    public static final StreamCodec<FriendlyByteBuf, SyncWorldStatePayload> STREAM_CODEC = StreamCodec.composite(
            WorldStateKind.STREAM_CODEC, SyncWorldStatePayload::kind,
            ByteBufCodecs.COMPOUND_TAG, SyncWorldStatePayload::data,
            SyncWorldStatePayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(SyncWorldStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onSyncWorldState(payload.kind(), payload.data()));
    }
}
