package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

/**
 * S2C payload broadcast to the pusher, target, and nearby viewers whenever a shove succeeds.
 * Synchronizes pusher/target animations, directional recoil, spatial &amp; 1P audio,
 * pusher cooldown &amp; deducted stamina, and victim client-side edge-safe slide prediction.
 */
public record ShoveEventS2CPayload(
        int pusherEntityId,
        int targetEntityId,
        float dirX,
        float dirZ,
        float pushYawDeg,
        float pusherNewStaminaTicks,
        int pusherCooldownTicks,
        boolean enforcePlayArea
) implements CustomPacketPayload {
    public static final Type<ShoveEventS2CPayload> TYPE = new Type<>(AppleTrainMod.id("shove_event"));

    public static final StreamCodec<FriendlyByteBuf, ShoveEventS2CPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.pusherEntityId());
                buf.writeVarInt(payload.targetEntityId());
                buf.writeFloat(payload.dirX());
                buf.writeFloat(payload.dirZ());
                buf.writeFloat(payload.pushYawDeg());
                buf.writeFloat(payload.pusherNewStaminaTicks());
                buf.writeVarInt(payload.pusherCooldownTicks());
                buf.writeBoolean(payload.enforcePlayArea());
            },
            buf -> new ShoveEventS2CPayload(
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readBoolean()
            )
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(ShoveEventS2CPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onShoveEvent(payload));
    }
}
