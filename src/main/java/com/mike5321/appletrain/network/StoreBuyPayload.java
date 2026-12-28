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

public record StoreBuyPayload(int index) implements CustomPacketPayload {
    public static final Type<StoreBuyPayload> TYPE = new Type<>(AppleTrainMod.id("storebuy"));

    public static final StreamCodec<FriendlyByteBuf, StoreBuyPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, StoreBuyPayload::index,
            StoreBuyPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(StoreBuyPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                boolean allowed = player.isCreative()
                        || (com.mike5321.appletrain.game.GameplayHooks.isPlayerAliveAndSurvival(player)
                        && player.level().getData(ModAttachments.GAME_STATE).canUseKillerFeatures(player));
                if (allowed) {
                    player.getData(ModAttachments.PLAYER_SHOP).tryBuy(payload.index());
                }
            }
        });
    }
}
