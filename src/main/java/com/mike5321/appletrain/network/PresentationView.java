package com.mike5321.appletrain.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Private client projection of one active face-to-face presentation (calling card, letter,
 * handwritten note, or Baiyu story proof prop). Sent strictly to the presenter and audience.
 */
public record PresentationView(
        UUID id,
        UUID otherUuid,
        String otherName,
        boolean incoming,
        int kind,
        int sourceSlot,
        String categoryTag,
        String title,
        String subtitle,
        List<String> lines,
        String verificationLine,
        ItemStack icon
) {
    public static final int KIND_CARD = 0;
    public static final int KIND_STORY_PROP = 1;
    public static final int KIND_LETTER = 2;
    public static final int KIND_NOTE = 3;

    public static final StreamCodec<RegistryFriendlyByteBuf, PresentationView> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PresentationView decode(RegistryFriendlyByteBuf buf) {
            UUID id = UUIDUtil.STREAM_CODEC.decode(buf);
            UUID otherUuid = UUIDUtil.STREAM_CODEC.decode(buf);
            String otherName = ByteBufCodecs.STRING_UTF8.decode(buf);
            boolean incoming = ByteBufCodecs.BOOL.decode(buf);
            int kind = ByteBufCodecs.VAR_INT.decode(buf);
            int sourceSlot = ByteBufCodecs.VAR_INT.decode(buf);
            String categoryTag = ByteBufCodecs.STRING_UTF8.decode(buf);
            String title = ByteBufCodecs.STRING_UTF8.decode(buf);
            String subtitle = ByteBufCodecs.STRING_UTF8.decode(buf);
            int lineCount = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, 12);
            List<String> lines = new ArrayList<>(lineCount);
            for (int i = 0; i < lineCount; i++) {
                lines.add(ByteBufCodecs.STRING_UTF8.decode(buf));
            }
            String verificationLine = ByteBufCodecs.STRING_UTF8.decode(buf);
            ItemStack icon = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            return new PresentationView(
                    id, otherUuid, otherName, incoming, kind, sourceSlot,
                    categoryTag, title, subtitle, List.copyOf(lines), verificationLine, icon
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, PresentationView value) {
            UUIDUtil.STREAM_CODEC.encode(buf, value.id());
            UUIDUtil.STREAM_CODEC.encode(buf, value.otherUuid());
            ByteBufCodecs.STRING_UTF8.encode(buf, value.otherName() == null ? "" : value.otherName());
            ByteBufCodecs.BOOL.encode(buf, value.incoming());
            ByteBufCodecs.VAR_INT.encode(buf, value.kind());
            ByteBufCodecs.VAR_INT.encode(buf, value.sourceSlot());
            ByteBufCodecs.STRING_UTF8.encode(buf, value.categoryTag() == null ? "" : value.categoryTag());
            ByteBufCodecs.STRING_UTF8.encode(buf, value.title() == null ? "" : value.title());
            ByteBufCodecs.STRING_UTF8.encode(buf, value.subtitle() == null ? "" : value.subtitle());
            List<String> lines = value.lines() == null ? List.of() : value.lines();
            int count = Math.min(lines.size(), 12);
            ByteBufCodecs.VAR_INT.encode(buf, count);
            for (int i = 0; i < count; i++) {
                String line = lines.get(i);
                ByteBufCodecs.STRING_UTF8.encode(buf, line == null ? "" : line);
            }
            ByteBufCodecs.STRING_UTF8.encode(buf, value.verificationLine() == null ? "" : value.verificationLine());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, value.icon() == null ? ItemStack.EMPTY : value.icon());
        }
    };
}
