package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record AnnounceEndingPayload() implements CustomPacketPayload {
    public static final AnnounceEndingPayload INSTANCE = new AnnounceEndingPayload();
    public static final Type<AnnounceEndingPayload> TYPE = new Type<>(AppleTrainMod.id("announceending"));
    public static final StreamCodec<FriendlyByteBuf, AnnounceEndingPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(AnnounceEndingPayload payload, IPayloadContext context) {
        context.enqueueWork(ClientNetworkHooks::onAnnounceEnding);
    }
}
