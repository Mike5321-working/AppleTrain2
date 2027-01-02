package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Private S2C sync of a player's active physical item gift offers plus optional immediate UI feedback.
 */
public record GiftSyncS2CPayload(List<GiftOfferView> offers, String feedback) implements CustomPacketPayload {
    public static final Type<GiftSyncS2CPayload> TYPE = new Type<>(AppleTrainMod.id("gift_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GiftSyncS2CPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public GiftSyncS2CPayload decode(RegistryFriendlyByteBuf buf) {
            int count = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, 32);
            List<GiftOfferView> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                list.add(GiftOfferView.STREAM_CODEC.decode(buf));
            }
            String feedback = ByteBufCodecs.STRING_UTF8.decode(buf);
            return new GiftSyncS2CPayload(List.copyOf(list), feedback);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, GiftSyncS2CPayload value) {
            List<GiftOfferView> offers = value.offers();
            int count = Math.min(offers.size(), 32);
            ByteBufCodecs.VAR_INT.encode(buf, count);
            for (int i = 0; i < count; i++) {
                GiftOfferView.STREAM_CODEC.encode(buf, offers.get(i));
            }
            ByteBufCodecs.STRING_UTF8.encode(buf, value.feedback() == null ? "" : value.feedback());
        }
    };

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleClient(GiftSyncS2CPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientNetworkHooks.onGiftSync(payload));
    }
}
