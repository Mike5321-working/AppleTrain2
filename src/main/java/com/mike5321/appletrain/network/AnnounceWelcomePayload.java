package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record AnnounceWelcomePayload(int role, int killers, int targets) implements CustomPacketPayload {
    public static final Type<AnnounceWelcomePayload> TYPE =
            new Type<>(AppleTrainMod.id("announcewelcome"));

    public static final StreamCodec<FriendlyByteBuf, AnnounceWelcomePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AnnounceWelcomePayload::role,
            ByteBufCodecs.VAR_INT, AnnounceWelcomePayload::killers,
            ByteBufCodecs.VAR_INT, AnnounceWelcomePayload::targets,
            AnnounceWelcomePayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(AnnounceWelcomePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onAnnounceWelcome(payload.role(), payload.killers(), payload.targets()));
    }
}
