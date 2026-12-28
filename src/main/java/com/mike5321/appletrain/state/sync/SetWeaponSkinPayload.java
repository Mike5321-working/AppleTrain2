package com.mike5321.appletrain.state.sync;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * C2S payload sent when a player selects a weapon skin in the inventory (including creative mode).
 * Validated server-side against {@link ServerConfig#isAllowFreeWeaponSkins()} and {@link ModCosmetics}.
 */
public record SetWeaponSkinPayload(String itemPath, String skinName) implements CustomPacketPayload {
    public static final Type<SetWeaponSkinPayload> TYPE =
            new Type<>(AppleTrainMod.id("set_weapon_skin"));

    public static final StreamCodec<FriendlyByteBuf, SetWeaponSkinPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, SetWeaponSkinPayload::itemPath,
            ByteBufCodecs.STRING_UTF8, SetWeaponSkinPayload::skinName,
            SetWeaponSkinPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(SetWeaponSkinPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!ServerConfig.isAllowFreeWeaponSkins()) {
                return;
            }
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            String path = payload.itemPath().toLowerCase(Locale.ROOT);
            ModCosmetics.ItemSkinsManager manager = switch (path) {
                case "knife" -> ModCosmetics.KNIFE_SKINS_MANAGER;
                case "revolver", "derringer" -> ModCosmetics.REVOLVER_SKINS_MANAGER;
                default -> null;
            };
            if (manager == null) {
                return;
            }
            ModCosmetics.ItemSkinsManager.Skin validated = manager.fromString(payload.skinName());
            if (validated != null) {
                player.getData(ModAttachments.PLAYER_SKIN).setSkin(path, validated.getName());
            }
        });
    }
}
