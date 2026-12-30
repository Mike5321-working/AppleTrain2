package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

public record PackPayload(UUID session, int mask) implements CustomPacketPayload {
    public static final Type<PackPayload> TYPE = new Type<>(AppleTrainMod.id("pack"));
    public static final StreamCodec<FriendlyByteBuf, PackPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, PackPayload::session,
            ByteBufCodecs.VAR_INT, PackPayload::mask, PackPayload::new);

    @Override
    public @NotNull Type<PackPayload> type() {
        return TYPE;
    }

    public static void handleServer(PackPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                var level = player.serverLevel();
                var game = level.getData(ModAttachments.GAME_STATE);
                if (game.getGameStatus() == GameState.GameStatus.STARTING
                        && level.getData(ModAttachments.MAP_VARIABLES).getReadyArea().contains(player.position())) {
                    game.boarding().choose(player.getUUID(), payload.session(), payload.mask());
                }
            }
        });
    }
}
