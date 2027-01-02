package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.gift.PlayerGiftService;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.state.ModAttachments;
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
 * C2S payload dispatching face-to-face Hold-F gift actions (both the 36 Baiyu pure-item story
 * handoffs and non-story physical item gifting).
 */
public record GiftActionC2SPayload(int kind, UUID targetUuid, int slot, String tokenOrKey) implements CustomPacketPayload {
    public static final int OFFER_ITEM = 0;
    public static final int ACCEPT_ITEM = 1;
    public static final int CANCEL_ITEM = 2;
    public static final int STORY_OFFER = 3;
    public static final int STORY_CONFIRM = 4;
    public static final int STORY_CANCEL = 5;
    public static final int WITNESS_MEET = 6;
    public static final int WITNESS_REPAIR = 7;
    public static final int WITNESS_ACCEPT = 8;
    public static final int WITNESS_DECLINE = 9;

    public static final Type<GiftActionC2SPayload> TYPE = new Type<>(AppleTrainMod.id("gift_action"));

    public static final StreamCodec<FriendlyByteBuf, GiftActionC2SPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GiftActionC2SPayload::kind,
            UUIDUtil.STREAM_CODEC, GiftActionC2SPayload::targetUuid,
            ByteBufCodecs.VAR_INT, GiftActionC2SPayload::slot,
            ByteBufCodecs.STRING_UTF8, GiftActionC2SPayload::tokenOrKey,
            GiftActionC2SPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(GiftActionC2SPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer actor)) {
                return;
            }
            var server = actor.serverLevel().getServer();
            ServerPlayer target = server.getPlayerList().getPlayer(payload.targetUuid());
            switch (payload.kind()) {
                case OFFER_ITEM -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerGiftService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    PlayerGiftService.offerItem(actor, target, payload.slot());
                }
                case ACCEPT_ITEM -> {
                    UUID offerId = parseUuid(payload.tokenOrKey());
                    if (offerId == null || target == null || target.level() != actor.level()) {
                        PlayerGiftService.syncPlayer(actor, "该赠送请求已失效。");
                        return;
                    }
                    PlayerGiftService.acceptItem(actor, target, offerId);
                }
                case CANCEL_ITEM -> {
                    UUID offerId = parseUuid(payload.tokenOrKey());
                    if (offerId == null) {
                        PlayerGiftService.syncPlayer(actor, "该赠送请求已失效。");
                        return;
                    }
                    PlayerGiftService.cancelItem(actor, offerId);
                }
                case STORY_OFFER -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerGiftService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    JourneyState journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
                    JourneyState.GiftOutcome outcome = journey.initiateStoryGift(actor, target, payload.tokenOrKey());
                    PlayerGiftService.syncPlayer(actor, outcome.message());
                }
                case STORY_CONFIRM, STORY_CANCEL -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerGiftService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    JourneyState journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
                    boolean accept = payload.kind() == STORY_CONFIRM;
                    JourneyState.GiftOutcome outcome = journey.respondStoryGift(actor, target, payload.tokenOrKey(), accept);
                    PlayerGiftService.syncPlayer(actor, outcome.message());
                }
                case WITNESS_MEET, WITNESS_REPAIR -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerGiftService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    JourneyState journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
                    boolean repair = payload.kind() == WITNESS_REPAIR;
                    JourneyState.GiftOutcome outcome = journey.initiateFaceToFaceWitness(actor, target, repair);
                    PlayerGiftService.syncPlayer(actor, outcome.message());
                }
                case WITNESS_ACCEPT -> {
                    if (target == null || target.level() != actor.level()) {
                        PlayerGiftService.syncPlayer(actor, "对方已离开附近。");
                        return;
                    }
                    JourneyState journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
                    JourneyState.GiftOutcome outcome = journey.respondFaceToFaceWitness(actor, target, payload.tokenOrKey(), true);
                    PlayerGiftService.syncPlayer(actor, outcome.message());
                }
                case WITNESS_DECLINE -> {
                    JourneyState journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
                    JourneyState.GiftOutcome outcome = journey.respondFaceToFaceWitness(actor, target, payload.tokenOrKey(), false);
                    PlayerGiftService.syncPlayer(actor, outcome.message());
                }
                default -> {
                }
            }
        });
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
