package com.mike5321.appletrain.state.sync;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.network.ClientNetworkHooks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

/**
 * S2C payload synchronizing gameplay-relevant server config toggles to connected clients.
 */
public record SyncServerConfigPayload(boolean enforceGameplayRestrictions, boolean allowFreeWeaponSkins) implements CustomPacketPayload {
    public static final Type<SyncServerConfigPayload> TYPE =
            new Type<>(AppleTrainMod.id("sync_server_config"));

    public static final StreamCodec<FriendlyByteBuf, SyncServerConfigPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, SyncServerConfigPayload::enforceGameplayRestrictions,
            ByteBufCodecs.BOOL, SyncServerConfigPayload::allowFreeWeaponSkins,
            SyncServerConfigPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(SyncServerConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onSyncServerConfig(
                payload.enforceGameplayRestrictions(),
                payload.allowFreeWeaponSkins()
        ));
    }
}
