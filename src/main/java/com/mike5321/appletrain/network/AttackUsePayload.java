package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.item.AttackUseItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record AttackUsePayload() implements CustomPacketPayload {
    public static final AttackUsePayload INSTANCE = new AttackUsePayload();
    public static final Type<AttackUsePayload> TYPE = new Type<>(AppleTrainMod.id("attackuse"));
    public static final StreamCodec<FriendlyByteBuf, AttackUsePayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(AttackUsePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.getMainHandItem().getItem() instanceof AttackUseItem attackUseItem) {
                attackUseItem.triggerAttackUseServer(player);
            }
        });
    }
}
