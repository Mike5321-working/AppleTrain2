package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record DialTelephonePayload(int source, String target) implements CustomPacketPayload {
    public static final int MAX_LENGTH = 17; // @ plus a player name
    public static final Type<DialTelephonePayload> TYPE = new Type<>(AppleTrainMod.id("dial_telephone"));
    public static final StreamCodec<FriendlyByteBuf, DialTelephonePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DialTelephonePayload::source,
            ByteBufCodecs.stringUtf8(MAX_LENGTH), DialTelephonePayload::target,
            DialTelephonePayload::new);

    @Override
    public Type<DialTelephonePayload> type() {
        return TYPE;
    }

    public static void handleServer(DialTelephonePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer caller) {
                caller.serverLevel().getData(ModAttachments.TELEPHONES).dial(caller, payload.source(), payload.target());
            }
        });
    }
}
