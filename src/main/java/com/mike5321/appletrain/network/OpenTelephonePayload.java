package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

public record OpenTelephonePayload(int number, List<Integer> directory) implements CustomPacketPayload {
    public static final int LIMIT = 256;
    public static final Type<OpenTelephonePayload> TYPE = new Type<>(AppleTrainMod.id("open_telephone"));
    public static final StreamCodec<FriendlyByteBuf, OpenTelephonePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, OpenTelephonePayload::number,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(LIMIT)), OpenTelephonePayload::directory,
            OpenTelephonePayload::new);

    @Override
    public Type<OpenTelephonePayload> type() {
        return TYPE;
    }

    public static void handleClient(OpenTelephonePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.openTelephone(payload));
    }
}
