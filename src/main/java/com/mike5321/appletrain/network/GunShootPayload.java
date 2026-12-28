package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerVarsState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.util.Scheduler;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
            if (player.isSpectator()) {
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
                if (!player.isCreative()) {
                    mainHandStack.set(ModDataComponents.USED.get(), true);
                }
            }

            if (player.serverLevel().getEntity(payload.target()) instanceof Player target
                    && GameplayHooks.isPlayerAliveAndSurvival(target)
                    && target.distanceTo(player) < 65.0) {
                GameState game = player.level().getData(ModAttachments.GAME_STATE);
                Item revolver = ModItems.REVOLVER.get();
                boolean backfire = false;

                if (!player.isCreative() && mainHandStack.is(revolver)) {
                    PlayerVarsState playerVars = player.getData(ModAttachments.PLAYER_VARS);

                    if (game.isInnocent(target)) {
                        Scheduler.schedule(() -> {
                            if (player.isRemoved()
                                    || !GameplayHooks.isPlayerAliveAndSurvival(player)
                                    || !player.getInventory().contains(s -> s.is(ModItemTags.GUNS))) {
                                return;
                            }
                            player.getInventory().clearOrCountMatchingItems(
                                    s -> s.is(revolver), 1, player.inventoryMenu.getCraftSlots()
                            );
                            ItemEntity dropped = player.drop(new ItemStack(revolver), false, false);
                            if (dropped != null) {
                                dropped.setPickUpDelay(10);
                                dropped.setThrower(player);
                            }
                            PacketDistributor.sendToPlayer(player, GunDropPayload.INSTANCE);
                            player.getData(ModAttachments.PLAYER_MOOD).setMood(0f);
                        }, 4);

                        if (game.isInnocent(player)) {
                            if (player.getRandom().nextFloat() <= playerVars.getInnocentKills() * game.getBackfireChancePerInnocentKill()) {
                                backfire = true;
                                player.displayClientMessage(
                                        Component.translatable("game.backfire")
                                                .withStyle(Style.EMPTY.withColor(ChatFormatting.DARK_RED)),
                                        true
                                );
                                GameplayHooks.killPlayer(player, true, player, GameConstants.DeathReasons.GUN);
                            }
                            playerVars.incrementInnocentKills();
                        }
                    } else {
                        playerVars.setInnocentKills(0);
                    }
                }

                if (!backfire) {
                    GameplayHooks.killPlayer(target, true, player, GameConstants.DeathReasons.GUN);
                }
            }

            player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    ModSounds.ITEM_REVOLVER_SHOOT.get(), SoundSource.PLAYERS,
                    5f, 1f + player.getRandom().nextFloat() * 0.1f - 0.05f);

            PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                    player,
                    new ShootMuzzleS2CPayload(player.getStringUUID())
            );

            if (!player.isCreative()) {
                player.getCooldowns().addCooldown(
                        mainHandStack.getItem(),
                        GameConstants.ITEM_COOLDOWNS.getOrDefault(mainHandStack.getItem(), 0)
                );
            }
        });
    }
}
