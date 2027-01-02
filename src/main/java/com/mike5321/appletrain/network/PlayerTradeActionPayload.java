package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.Util;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * C2S payload for hold-F face-to-face story trade proposals, voluntary coin transfers,
 * and pending bill confirmation / cancellation.
 */
public record PlayerTradeActionPayload(int action, UUID targetUuid, String keyOrToken, int amount)
        implements CustomPacketPayload {
    public static final int ACTION_PROPOSE_TRADE = 0;
    public static final int ACTION_PROPOSE_TRANSFER = 1;
    public static final int ACTION_CONFIRM_BILL = 2;
    public static final int ACTION_CANCEL_BILL = 3;

    public static final Type<PlayerTradeActionPayload> TYPE =
            new Type<>(AppleTrainMod.id("player_trade_action"));

    public static final StreamCodec<FriendlyByteBuf, PlayerTradeActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PlayerTradeActionPayload::action,
            UUIDUtil.STREAM_CODEC, PlayerTradeActionPayload::targetUuid,
            ByteBufCodecs.stringUtf8(128), PlayerTradeActionPayload::keyOrToken,
            ByteBufCodecs.VAR_INT, PlayerTradeActionPayload::amount,
            PlayerTradeActionPayload::new
    );

    public static PlayerTradeActionPayload proposeTrade(UUID targetUuid, String key) {
        return new PlayerTradeActionPayload(ACTION_PROPOSE_TRADE, targetUuid, key == null ? "" : key, 0);
    }

    public static PlayerTradeActionPayload proposeTransfer(UUID targetUuid, int amount) {
        return new PlayerTradeActionPayload(ACTION_PROPOSE_TRANSFER, targetUuid, "", amount);
    }

    public static PlayerTradeActionPayload confirmBill(String token) {
        return new PlayerTradeActionPayload(ACTION_CONFIRM_BILL, Util.NIL_UUID, token == null ? "" : token, 0);
    }

    public static PlayerTradeActionPayload cancelBill(String token) {
        return new PlayerTradeActionPayload(ACTION_CANCEL_BILL, Util.NIL_UUID, token == null ? "" : token, 0);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(PlayerTradeActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer actor)) {
                return;
            }
            var journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
            switch (payload.action()) {
                case ACTION_PROPOSE_TRADE -> journey.proposeFaceToFaceTrade(actor, payload.targetUuid(), payload.keyOrToken());
                case ACTION_PROPOSE_TRANSFER -> journey.proposeFaceToFaceTransfer(actor, payload.targetUuid(), payload.amount());
                case ACTION_CONFIRM_BILL -> journey.trade(actor, payload.keyOrToken(), true);
                case ACTION_CANCEL_BILL -> journey.trade(actor, payload.keyOrToken(), false);
                default -> {
                }
            }
        });
    }
}
