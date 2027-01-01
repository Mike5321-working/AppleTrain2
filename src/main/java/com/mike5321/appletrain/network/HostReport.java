package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record HostReport(CompoundTag data) implements CustomPacketPayload {
    public static final Type<HostReport> TYPE=new Type<>(AppleTrainMod.id("host_report"));
    public static final StreamCodec<FriendlyByteBuf,HostReport> CODEC=StreamCodec.composite(
            ByteBufCodecs.COMPOUND_TAG,HostReport::data,HostReport::new);
    @Override public Type<HostReport> type() { return TYPE; }

    public static void handle(HostReport report,IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientNetworkHooks.onHostReport(report.data));
    }
}
