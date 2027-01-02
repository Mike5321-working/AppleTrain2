package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.Util;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * C2S payload for hold-F face-to-face player commissions:
 * proposing, accepting (locking escrow), declining, cancelling, 3rd-party check-in,
 * submitting completion, face-to-face approval (releasing escrow), returning, and abandoning.
 */
public record PlayerCommissionActionPayload(
        int action,
        UUID targetUuid,
        String commissionId,
        int kind,
        int condition,
        int subjectCardId,
        int reward,
        String note
) implements CustomPacketPayload {
    public static final int ACTION_PROPOSE = 0;
    public static final int ACTION_ACCEPT = 1;
    public static final int ACTION_DECLINE = 2;
    public static final int ACTION_CANCEL = 3;
    public static final int ACTION_CHECKIN_SUBJECT = 4;
    public static final int ACTION_SUBMIT = 5;
    public static final int ACTION_APPROVE = 6;
    public static final int ACTION_RETURN = 7;
    public static final int ACTION_ABANDON = 8;

    public static final Type<PlayerCommissionActionPayload> TYPE =
            new Type<>(AppleTrainMod.id("player_commission_action"));

    public static final StreamCodec<FriendlyByteBuf, PlayerCommissionActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.action);
                buf.writeUUID(payload.targetUuid);
                buf.writeUtf(payload.commissionId, 64);
                buf.writeVarInt(payload.kind);
                buf.writeVarInt(payload.condition);
                buf.writeVarInt(payload.subjectCardId);
                buf.writeVarInt(payload.reward);
                buf.writeUtf(payload.note, 96);
            },
            buf -> new PlayerCommissionActionPayload(
                    buf.readVarInt(),
                    buf.readUUID(),
                    buf.readUtf(64),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readUtf(96)
            )
    );

    public static PlayerCommissionActionPayload propose(UUID targetUuid, int kind, int condition,
                                                        int subjectCardId, int reward, String note) {
        return new PlayerCommissionActionPayload(
                ACTION_PROPOSE, targetUuid, "", kind, condition, subjectCardId, reward, note == null ? "" : note);
    }

    public static PlayerCommissionActionPayload accept(UUID targetUuid, String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_ACCEPT, targetUuid, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    public static PlayerCommissionActionPayload decline(String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_DECLINE, Util.NIL_UUID, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    public static PlayerCommissionActionPayload cancel(String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_CANCEL, Util.NIL_UUID, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    public static PlayerCommissionActionPayload checkInSubject(UUID subjectUuid, String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_CHECKIN_SUBJECT, subjectUuid, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    public static PlayerCommissionActionPayload submit(String commissionId, String proofNote) {
        return new PlayerCommissionActionPayload(
                ACTION_SUBMIT, Util.NIL_UUID, commissionId == null ? "" : commissionId, 0, 0, 0, 0,
                proofNote == null ? "" : proofNote);
    }

    public static PlayerCommissionActionPayload approve(UUID contractorUuid, String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_APPROVE, contractorUuid, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    public static PlayerCommissionActionPayload returnForRevision(String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_RETURN, Util.NIL_UUID, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    public static PlayerCommissionActionPayload abandon(String commissionId) {
        return new PlayerCommissionActionPayload(
                ACTION_ABANDON, Util.NIL_UUID, commissionId == null ? "" : commissionId, 0, 0, 0, 0, "");
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(PlayerCommissionActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer actor)) {
                return;
            }
            var journey = actor.serverLevel().getData(ModAttachments.JOURNEY);
            switch (payload.action()) {
                case ACTION_PROPOSE -> journey.proposeCommission(
                        actor, payload.targetUuid(), payload.kind(), payload.condition(),
                        payload.subjectCardId(), payload.reward(), payload.note());
                case ACTION_ACCEPT -> journey.acceptCommission(actor, payload.targetUuid(), payload.commissionId());
                case ACTION_DECLINE -> journey.declineCommission(actor, payload.commissionId());
                case ACTION_CANCEL -> journey.cancelCommission(actor, payload.commissionId());
                case ACTION_CHECKIN_SUBJECT -> journey.checkInCommissionSubject(actor, payload.targetUuid(), payload.commissionId());
                case ACTION_SUBMIT -> journey.submitCommission(actor, payload.commissionId(), payload.note());
                case ACTION_APPROVE -> journey.approveCommission(actor, payload.targetUuid(), payload.commissionId());
                case ACTION_RETURN -> journey.returnCommission(actor, payload.commissionId());
                case ACTION_ABANDON -> journey.abandonCommission(actor, payload.commissionId());
                default -> {
                }
            }
        });
    }
}
