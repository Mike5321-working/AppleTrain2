package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.ShoveSystem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

/**
 * C2S payload sent when a player taps [F] in-game to shove another standing player forward.
 */
public record ShoveRequestC2SPayload(int targetEntityId) implements CustomPacketPayload {
    public static final Type<ShoveRequestC2SPayload> TYPE = new Type<>(AppleTrainMod.id("shove_request"));

    public static final StreamCodec<FriendlyByteBuf, ShoveRequestC2SPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ShoveRequestC2SPayload::targetEntityId,
            ShoveRequestC2SPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(ShoveRequestC2SPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer actor)) {
                return;
            }
            Entity entity = actor.level().getEntity(payload.targetEntityId());
            if (entity instanceof ServerPlayer target) {
                ShoveSystem.tryShove(actor, target);
            }
        });
    }
}
