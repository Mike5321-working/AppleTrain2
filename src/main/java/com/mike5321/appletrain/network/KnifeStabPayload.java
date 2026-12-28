package com.mike5321.appletrain.network;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record KnifeStabPayload(int target) implements CustomPacketPayload {
    public static final Type<KnifeStabPayload> TYPE = new Type<>(AppleTrainMod.id("knifestab"));

    public static final StreamCodec<FriendlyByteBuf, KnifeStabPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, KnifeStabPayload::target,
            KnifeStabPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(KnifeStabPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
                return;
            }
            if (!(player.getMainHandItem().is(ModItems.KNIFE.get()) || player.getOffhandItem().is(ModItems.KNIFE.get()))) {
                return;
            }
            if (!player.isCreative() && player.getCooldowns().isOnCooldown(ModItems.KNIFE.get())) {
                return;
            }
            if (!(player.serverLevel().getEntity(payload.target()) instanceof Player target)) {
                return;
            }
            if (!GameplayHooks.isPlayerAliveAndSurvival(target) || target.distanceTo(player) > 3.0) {
                return;
            }
            GameplayHooks.killPlayer(target, true, player, GameConstants.DeathReasons.KNIFE);
            target.level().playSound(null, target.getX(), target.getEyeY(), target.getZ(),
                    ModSounds.ITEM_KNIFE_STAB.get(), SoundSource.PLAYERS, 1.0f, 1.0f);
            player.swing(InteractionHand.MAIN_HAND, true);
            if (!player.isCreative()
                    && player.level().getData(ModAttachments.GAME_STATE).getGameMode() != ModGameModes.LOOSE_ENDS) {
                player.getCooldowns().addCooldown(
                        ModItems.KNIFE.get(),
                        GameConstants.ITEM_COOLDOWNS.getOrDefault(ModItems.KNIFE.get(), 0)
                );
            }
        });
    }
}
