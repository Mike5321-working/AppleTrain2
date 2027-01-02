package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.view.PlayerViewService;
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
 * C2S payload dispatching Hold-F {@code RootSlot.VIEW} passive inspection watches and active
 * face-to-face presentations (passenger calling card, letter, handwritten note, or Baiyu proof prop).
 */
public record ViewActionC2SPayload(int action, UUID targetUuid, int slot) implements CustomPacketPayload {
    public static final int INSPECT_OPEN = 0;
    public static final int INSPECT_CLOSE = 1;
    public static final int PRESENT_CARD = 2;
    public static final int PRESENT_SLOT = 3;
    public static final int RETRACT = 4;

    public static final Type<ViewActionC2SPayload> TYPE = new Type<>(AppleTrainMod.id("view_action"));

    public static final StreamCodec<FriendlyByteBuf, ViewActionC2SPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ViewActionC2SPayload::action,
            UUIDUtil.STREAM_CODEC, ViewActionC2SPayload::targetUuid,
            ByteBufCodecs.VAR_INT, ViewActionC2SPayload::slot,
            ViewActionC2SPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(ViewActionC2SPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer actor)) {
                return;
            }
            var server = actor.serverLevel().getServer();
            ServerPlayer target = server.getPlayerList().getPlayer(payload.targetUuid());
            switch (payload.action()) {
                case INSPECT_OPEN -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerViewService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    PlayerViewService.openInspection(actor, target);
                }
                case INSPECT_CLOSE -> PlayerViewService.closeInspection(actor);
                case PRESENT_CARD -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerViewService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    PlayerViewService.presentCard(actor, target);
                }
                case PRESENT_SLOT -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerViewService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    PlayerViewService.presentSlot(actor, target, payload.slot());
                }
                case RETRACT -> PlayerViewService.retract(actor);
                default -> {
                }
            }
        });
    }
}
