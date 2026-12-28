package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.item.KnifeItem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record KnifeStabPayload(int target) implements CustomPacketPayload {
    public static final Type<KnifeStabPayload> TYPE = new Type<>(AppleTrainMod.id("knifestab"));

    public static final StreamCodec<FriendlyByteBuf, KnifeStabPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, KnifeStabPayload::target,
            KnifeStabPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(KnifeStabPayload payload, IPayloadContext context) {
        // Protocol v1 clients also send this after vanilla RELEASE_USE_ITEM. Never award a second hit.
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.isUsingItem()
                    && player.getUseItem().getItem() instanceof KnifeItem
                    && KnifeItem.getKnifeTarget(player) instanceof EntityHitResult hit
                    && hit.getEntity().getId() == payload.target()) {
                player.releaseUsingItem();
            }
        });
    }
}
