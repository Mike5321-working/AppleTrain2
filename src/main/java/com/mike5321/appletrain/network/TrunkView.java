package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** Full small snapshots let a late viewer join halfway through a drag. No player inventory is sent. */
public record TrunkView(BlockPos pos, long session, String room, Event event, String actor, int piece,
                        List<Prop> props) implements CustomPacketPayload {
    public enum Event { OPEN, WATCH, UPDATE, GRAB, RELEASE, TAKE, RETURN, CLOSE, SHUT, FULL, MISSING, BUSY }
    public record Prop(int x, int z, int angle, int height, boolean gone, String hand) {}
    public static final Type<TrunkView> TYPE = new Type<>(AppleTrainMod.id("trunk_view"));
    public static final StreamCodec<FriendlyByteBuf, TrunkView> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBlockPos(p.pos);
                buf.writeLong(p.session);
                buf.writeUtf(p.room);
                buf.writeEnum(p.event);
                buf.writeUtf(p.actor);
                buf.writeByte(p.piece);
                buf.writeCollection(p.props, (b, item) -> {
                    b.writeShort(item.x).writeShort(item.z).writeShort(item.angle).writeShort(item.height).writeBoolean(item.gone);
                    b.writeUtf(item.hand);
                });
            },
            b -> new TrunkView(b.readBlockPos(), b.readLong(), b.readUtf(), b.readEnum(Event.class), b.readUtf(), b.readByte(),
                    b.readList(s -> new Prop(s.readShort(), s.readShort(), s.readShort(), s.readShort(), s.readBoolean(), s.readUtf()))));

    @Override public Type<TrunkView> type() { return TYPE; }

    public static void handleClient(TrunkView view, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.trunk(view));
    }
}
