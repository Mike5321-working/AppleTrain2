package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record ShootMuzzleS2CPayload(String shooterId) implements CustomPacketPayload {
    public static final Type<ShootMuzzleS2CPayload> TYPE =
            new Type<>(AppleTrainMod.id("shoot_muzzle_s2c"));

    public static final StreamCodec<FriendlyByteBuf, ShootMuzzleS2CPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ShootMuzzleS2CPayload::shooterId,
            ShootMuzzleS2CPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(ShootMuzzleS2CPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onShootMuzzle(payload.shooterId()));
    }
}
