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
 * S2C payload synchronizing one player-level gameplay state attachment to the owning client or tracking viewers.
 */
public record SyncPlayerStatePayload(int entityId, PlayerStateKind kind, CompoundTag data) implements CustomPacketPayload {
    public static final Type<SyncPlayerStatePayload> TYPE =
            new Type<>(AppleTrainMod.id("sync_player_state"));

    public static final StreamCodec<FriendlyByteBuf, SyncPlayerStatePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SyncPlayerStatePayload::entityId,
            PlayerStateKind.STREAM_CODEC, SyncPlayerStatePayload::kind,
            ByteBufCodecs.COMPOUND_TAG, SyncPlayerStatePayload::data,
            SyncPlayerStatePayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(SyncPlayerStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onSyncPlayerState(payload.entityId(), payload.kind(), payload.data()));
    }
}
