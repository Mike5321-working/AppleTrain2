package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Private S2C sync of active face-to-face presentations, optional live passive inspection snapshot,
 * and optional immediate UI feedback.
 */
public record ViewSyncS2CPayload(
        List<PresentationView> presentations,
        @Nullable PlayerInspectionView inspection,
        String feedback
) implements CustomPacketPayload {
    public static final Type<ViewSyncS2CPayload> TYPE = new Type<>(AppleTrainMod.id("view_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ViewSyncS2CPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ViewSyncS2CPayload decode(RegistryFriendlyByteBuf buf) {
            int count = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, 16);
            List<PresentationView> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                list.add(PresentationView.STREAM_CODEC.decode(buf));
            }
            boolean hasInspection = ByteBufCodecs.BOOL.decode(buf);
            PlayerInspectionView inspection = hasInspection ? PlayerInspectionView.STREAM_CODEC.decode(buf) : null;
            String feedback = ByteBufCodecs.STRING_UTF8.decode(buf);
            return new ViewSyncS2CPayload(List.copyOf(list), inspection, feedback);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, ViewSyncS2CPayload value) {
            List<PresentationView> list = value.presentations() == null ? List.of() : value.presentations();
            int count = Math.min(list.size(), 16);
            ByteBufCodecs.VAR_INT.encode(buf, count);
            for (int i = 0; i < count; i++) {
                PresentationView.STREAM_CODEC.encode(buf, list.get(i));
            }
            PlayerInspectionView inspection = value.inspection();
            ByteBufCodecs.BOOL.encode(buf, inspection != null);
            if (inspection != null) {
                PlayerInspectionView.STREAM_CODEC.encode(buf, inspection);
            }
            ByteBufCodecs.STRING_UTF8.encode(buf, value.feedback() == null ? "" : value.feedback());
        }
    };

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(ViewSyncS2CPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onViewSync(payload));
    }
}
