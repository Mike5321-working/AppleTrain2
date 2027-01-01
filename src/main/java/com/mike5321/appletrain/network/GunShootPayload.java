package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.game.WeaponTargeting;
import com.mike5321.appletrain.item.PistolItem;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record GunShootPayload(int target) implements CustomPacketPayload {
    public static final Type<GunShootPayload> TYPE = new Type<>(AppleTrainMod.id("gunshoot"));

    public static final StreamCodec<FriendlyByteBuf, GunShootPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GunShootPayload::target,
            GunShootPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(GunShootPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            payload.fire(player);
        });
    }

    public void fire(ServerPlayer player) {
        if (!WeaponTargeting.canFight(player)) {
            return;
        }
        ItemStack mainHandStack = player.getMainHandItem();
        if (!mainHandStack.is(ModItemTags.GUNS)) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(mainHandStack.getItem())) {
            return;
        }

        player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.ITEM_REVOLVER_CLICK.get(), SoundSource.PLAYERS,
                0.5f, 1f + player.getRandom().nextFloat() * 0.1f - 0.05f);

        // Cancel if derringer has already been fired
        if (mainHandStack.is(ModItems.DERRINGER.get())) {
            boolean isUsed = mainHandStack.getOrDefault(ModDataComponents.USED.get(), false);
            if (isUsed) {
                return;
            }
            mainHandStack.set(ModDataComponents.USED.get(), true);
        }

        // A stale or mismatched client hint counts as a miss, including ammo and cooldown.
        if (PistolItem.getGunTarget(player) instanceof EntityHitResult hit
                && hit.getEntity() instanceof Player target && target.getId() == this.target()
                && WeaponTargeting.canBeTargeted(target)) {
            GameplayHooks.killPlayer(target, true, player, GameConstants.DeathReasons.GUN);
        }

        player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.ITEM_REVOLVER_SHOOT.get(), SoundSource.PLAYERS,
                5f, 1f + player.getRandom().nextFloat() * 0.1f - 0.05f);

        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new ShootMuzzleS2CPayload(player.getStringUUID())
        );

        player.getCooldowns().addCooldown(
                mainHandStack.getItem(),
                GameConstants.ITEM_COOLDOWNS.getOrDefault(mainHandStack.getItem(), 0)
        );
    }
}
