package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

public record LuggagePayload(UUID session, int mask, boolean ending, boolean won, boolean alive) implements CustomPacketPayload {
    public static final Type<LuggagePayload> TYPE = new Type<>(AppleTrainMod.id("luggage"));
    public static final StreamCodec<FriendlyByteBuf, LuggagePayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, LuggagePayload::session,
            ByteBufCodecs.VAR_INT, LuggagePayload::mask,
            ByteBufCodecs.BOOL, LuggagePayload::ending,
            ByteBufCodecs.BOOL, LuggagePayload::won,
            ByteBufCodecs.BOOL, LuggagePayload::alive, LuggagePayload::new);

    @Override
    public @NotNull Type<LuggagePayload> type() {
        return TYPE;
    }

    public static void handleClient(LuggagePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onLuggage(payload));
    }
}
