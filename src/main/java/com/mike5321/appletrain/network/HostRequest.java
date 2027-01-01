package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.story.HostDesk;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.Map;
import java.util.WeakHashMap;

public record HostRequest(int action, int target, long revision) implements CustomPacketPayload {
    public static final Type<HostRequest> TYPE=new Type<>(AppleTrainMod.id("host_request"));
    public static final StreamCodec<FriendlyByteBuf,HostRequest> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,HostRequest::action, ByteBufCodecs.VAR_INT,HostRequest::target,
            ByteBufCodecs.VAR_LONG,HostRequest::revision,HostRequest::new);
    @Override public Type<HostRequest> type() { return TYPE; }

    private static final Map<ServerPlayer,Integer> lastRead=new WeakHashMap<>();
    public static void handle(HostRequest req,IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (req.action==HostDesk.READ && player.tickCount-lastRead.getOrDefault(player,-20)<5) return;
            lastRead.put(player,player.tickCount);
            ctx.reply(new HostReport(HostDesk.request(player,req.action,req.target,req.revision)));
        });
    }
}
