package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record TaskCompletePayload() implements CustomPacketPayload {
    public static final TaskCompletePayload INSTANCE = new TaskCompletePayload();
    public static final Type<TaskCompletePayload> TYPE = new Type<>(AppleTrainMod.id("taskcomplete"));
    public static final StreamCodec<FriendlyByteBuf, TaskCompletePayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(TaskCompletePayload payload, IPayloadContext context) {
        context.enqueueWork(ClientNetworkHooks::onTaskComplete);
    }
}
