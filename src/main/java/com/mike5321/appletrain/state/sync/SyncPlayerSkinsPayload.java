package com.mike5321.appletrain.state.sync;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.network.ClientNetworkHooks;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * S2C payload synchronizing a player's selected weapon skins to all connected clients.
 */
public record SyncPlayerSkinsPayload(UUID playerId, Map<String, String> skins) implements CustomPacketPayload {
    public static final Type<SyncPlayerSkinsPayload> TYPE =
            new Type<>(AppleTrainMod.id("sync_player_skins"));

    public static final StreamCodec<FriendlyByteBuf, SyncPlayerSkinsPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SyncPlayerSkinsPayload::playerId,
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.STRING_UTF8), SyncPlayerSkinsPayload::skins,
            SyncPlayerSkinsPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(SyncPlayerSkinsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onSyncPlayerSkins(payload.playerId(), payload.skins()));
    }
}
