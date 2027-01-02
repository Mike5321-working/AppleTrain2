package com.mike5321.appletrain.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * Private client projection of one pending face-to-face physical item gift offer.
 * Only ever sent to the sender and recipient of the offer.
 */
public record GiftOfferView(
        UUID id,
        UUID otherUuid,
        String otherName,
        boolean incoming,
        ItemStack item,
        int sourceSlot,
        long expiresAt
) {
    public static final StreamCodec<RegistryFriendlyByteBuf, GiftOfferView> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public GiftOfferView decode(RegistryFriendlyByteBuf buf) {
            UUID id = UUIDUtil.STREAM_CODEC.decode(buf);
            UUID otherUuid = UUIDUtil.STREAM_CODEC.decode(buf);
            String otherName = ByteBufCodecs.STRING_UTF8.decode(buf);
            boolean incoming = ByteBufCodecs.BOOL.decode(buf);
            ItemStack item = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            int sourceSlot = ByteBufCodecs.VAR_INT.decode(buf);
            long expiresAt = ByteBufCodecs.VAR_LONG.decode(buf);
            return new GiftOfferView(id, otherUuid, otherName, incoming, item, sourceSlot, expiresAt);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, GiftOfferView value) {
            UUIDUtil.STREAM_CODEC.encode(buf, value.id());
            UUIDUtil.STREAM_CODEC.encode(buf, value.otherUuid());
            ByteBufCodecs.STRING_UTF8.encode(buf, value.otherName());
            ByteBufCodecs.BOOL.encode(buf, value.incoming());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, value.item());
            ByteBufCodecs.VAR_INT.encode(buf, value.sourceSlot());
            ByteBufCodecs.VAR_LONG.encode(buf, value.expiresAt());
        }
    };
}
