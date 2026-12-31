package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record TrunkAction(long session, Kind kind, int piece, int x, int z, int angle) implements CustomPacketPayload {
    public enum Kind { PING, GRAB, MOVE, RELEASE, TAKE, RETURN, CANCEL, CLOSE }
    public static final Type<TrunkAction> TYPE = new Type<>(AppleTrainMod.id("trunk_action"));
    public static final StreamCodec<FriendlyByteBuf, TrunkAction> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeLong(p.session);
                buf.writeEnum(p.kind);
                buf.writeByte(p.piece).writeShort(p.x).writeShort(p.z).writeShort(p.angle);
            },
            b -> new TrunkAction(b.readLong(), b.readEnum(Kind.class), b.readByte(), b.readShort(), b.readShort(), b.readShort()));

    @Override public Type<TrunkAction> type() { return TYPE; }

    public static void handleServer(TrunkAction action, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                player.serverLevel().getData(ModAttachments.TRUNKS).act(player, action);
            }
        });
    }
}
