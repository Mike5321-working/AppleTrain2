package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record PoisonOverlayPayload(String translationKey) implements CustomPacketPayload {
    public static final Type<PoisonOverlayPayload> TYPE =
            new Type<>(AppleTrainMod.id("poisoned_text"));

    public static final StreamCodec<FriendlyByteBuf, PoisonOverlayPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, PoisonOverlayPayload::translationKey,
            PoisonOverlayPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(PoisonOverlayPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onPoisonOverlay(payload.translationKey()));
    }
}
