package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

/**
 * C2S payload for starting/stopping F-hold revives and toggling/stopping dragging of downed players.
 */
public record DownedActionPayload(int action, int targetEntityId) implements CustomPacketPayload {
    public static final int ACTION_START_RESCUE = 0;
    public static final int ACTION_STOP_RESCUE = 1;
    public static final int ACTION_TOGGLE_DRAG = 2;
    public static final int ACTION_STOP_DRAG = 3;

    public static final Type<DownedActionPayload> TYPE = new Type<>(AppleTrainMod.id("downed_action"));

    public static final StreamCodec<FriendlyByteBuf, DownedActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DownedActionPayload::action,
            ByteBufCodecs.VAR_INT, DownedActionPayload::targetEntityId,
            DownedActionPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(DownedActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer actor)) {
                return;
            }
            switch (payload.action()) {
                case ACTION_START_RESCUE -> {
                    Entity target = actor.level().getEntity(payload.targetEntityId());
                    if (target instanceof ServerPlayer victim) {
                        PlayerDownedState.startRescue(actor, victim);
                    }
                }
                case ACTION_STOP_RESCUE -> PlayerDownedState.stopRescue(actor);
                case ACTION_TOGGLE_DRAG -> {
                    Entity target = actor.level().getEntity(payload.targetEntityId());
                    if (target instanceof ServerPlayer victim) {
                        PlayerDownedState.toggleDrag(actor, victim);
                    } else {
                        PlayerDownedState.stopDrag(actor);
                    }
                }
                case ACTION_STOP_DRAG -> PlayerDownedState.stopDrag(actor);
                default -> {
                }
            }
        });
    }
}
