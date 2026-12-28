package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record NoteEditPayload(String line1, String line2, String line3, String line4) implements CustomPacketPayload {
    public static final Type<NoteEditPayload> TYPE = new Type<>(AppleTrainMod.id("note"));

    public static final StreamCodec<FriendlyByteBuf, NoteEditPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, NoteEditPayload::line1,
            ByteBufCodecs.STRING_UTF8, NoteEditPayload::line2,
            ByteBufCodecs.STRING_UTF8, NoteEditPayload::line3,
            ByteBufCodecs.STRING_UTF8, NoteEditPayload::line4,
            NoteEditPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(NoteEditPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                player.getData(ModAttachments.PLAYER_NOTE)
                        .setNote(payload.line1(), payload.line2(), payload.line3(), payload.line4());
            }
        });
    }
}
