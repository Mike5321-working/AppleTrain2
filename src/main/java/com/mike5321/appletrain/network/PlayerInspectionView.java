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
 * Server-projected face-to-face passive inspection snapshot of a nearby passenger.
 * When {@code lit} is false (darkness per {@code hasEnoughLight}), all identity, held-item,
 * and physiological fields are stripped on the server before transmission.
 */
public record PlayerInspectionView(
        UUID targetUuid,
        boolean lit,
        String displayName,
        String roleBadge,
        ItemStack mainHand,
        ItemStack offHand,
        List<Cue> cues
) {
    public static final int SEVERITY_CALM = 0;
    public static final int SEVERITY_NOTICE = 1;
    public static final int SEVERITY_ALERT = 2;

    public record Cue(int severity, String tag, String detail) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Cue> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public Cue decode(RegistryFriendlyByteBuf buf) {
                int severity = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), SEVERITY_CALM, SEVERITY_ALERT);
                String tag = ByteBufCodecs.STRING_UTF8.decode(buf);
                String detail = ByteBufCodecs.STRING_UTF8.decode(buf);
                return new Cue(severity, tag, detail);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, Cue value) {
                ByteBufCodecs.VAR_INT.encode(buf, value.severity());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.tag() == null ? "" : value.tag());
                ByteBufCodecs.STRING_UTF8.encode(buf, value.detail() == null ? "" : value.detail());
            }
        };
    }

    public static PlayerInspectionView obscured(UUID targetUuid) {
        return new PlayerInspectionView(targetUuid, false, "", "", ItemStack.EMPTY, ItemStack.EMPTY, List.of());
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerInspectionView> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PlayerInspectionView decode(RegistryFriendlyByteBuf buf) {
            UUID targetUuid = UUIDUtil.STREAM_CODEC.decode(buf);
            boolean lit = ByteBufCodecs.BOOL.decode(buf);
            if (!lit) {
                return obscured(targetUuid);
            }
            String displayName = ByteBufCodecs.STRING_UTF8.decode(buf);
            String roleBadge = ByteBufCodecs.STRING_UTF8.decode(buf);
            ItemStack mainHand = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            ItemStack offHand = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            int count = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, 8);
            List<Cue> cues = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                cues.add(Cue.STREAM_CODEC.decode(buf));
            }
            return new PlayerInspectionView(targetUuid, true, displayName, roleBadge, mainHand, offHand, List.copyOf(cues));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, PlayerInspectionView value) {
            UUIDUtil.STREAM_CODEC.encode(buf, value.targetUuid());
            ByteBufCodecs.BOOL.encode(buf, value.lit());
            if (!value.lit()) {
                return;
            }
            ByteBufCodecs.STRING_UTF8.encode(buf, value.displayName() == null ? "" : value.displayName());
            ByteBufCodecs.STRING_UTF8.encode(buf, value.roleBadge() == null ? "" : value.roleBadge());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, value.mainHand() == null ? ItemStack.EMPTY : value.mainHand());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, value.offHand() == null ? ItemStack.EMPTY : value.offHand());
            List<Cue> cues = value.cues() == null ? List.of() : value.cues();
            int count = Math.min(cues.size(), 8);
            ByteBufCodecs.VAR_INT.encode(buf, count);
            for (int i = 0; i < count; i++) {
                Cue.STREAM_CODEC.encode(buf, cues.get(i));
            }
        }
    };
}
