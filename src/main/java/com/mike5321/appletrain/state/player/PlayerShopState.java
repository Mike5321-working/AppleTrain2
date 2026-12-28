package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.util.ShopEntry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's PlayerShopComponent.
 * Synced privately to the owning player only.
 */
public class PlayerShopState implements INBTSerializable<CompoundTag> {
    private final Player player;
    public int balance = 0;

    public PlayerShopState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.SHOP);
    }

    public void reset() {
        this.balance = 0;
        this.sync();
    }

    public int getBalance() {
        return this.balance;
    }

    public void addToBalance(int amount) {
        this.setBalance(this.balance + amount);
    }

    public void setBalance(int amount) {
        this.balance = Math.max(0, amount);
        this.sync();
    }

    public void tryBuy(int index) {
        if (index < 0 || index >= GameConstants.SHOP_ENTRIES.size()) {
            return;
        }
        ShopEntry entry = GameConstants.SHOP_ENTRIES.get(index);
        if (!FMLEnvironment.production && this.balance < entry.price()) {
            this.balance = entry.price() * 10;
        }
        if (this.balance >= entry.price()
                && !this.player.getCooldowns().isOnCooldown(entry.stack().getItem())
                && entry.onBuy(this.player)) {
            this.balance -= entry.price();
            if (this.player instanceof ServerPlayer serverPlayer) {
                serverPlayer.connection.send(new ClientboundSoundPacket(
                        ModSounds.UI_SHOP_BUY,
                        SoundSource.PLAYERS,
                        serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
                        1.0f, 0.9f + this.player.getRandom().nextFloat() * 0.2f,
                        serverPlayer.getRandom().nextLong()
                ));
            }
        } else {
            this.player.displayClientMessage(Component.literal("Purchase Failed").withStyle(ChatFormatting.DARK_RED), true);
            if (this.player instanceof ServerPlayer serverPlayer) {
                serverPlayer.connection.send(new ClientboundSoundPacket(
                        ModSounds.UI_SHOP_BUY_FAIL,
                        SoundSource.PLAYERS,
                        serverPlayer.getX(), serverPlayer.getY(), serverPlayer.getZ(),
                        1.0f, 0.9f + this.player.getRandom().nextFloat() * 0.2f,
                        serverPlayer.getRandom().nextLong()
                ));
            }
        }
        this.sync();
    }

    public static boolean useBlackout(@NotNull Player player) {
        player.getCooldowns().addCooldown(
                ModItems.BLACKOUT.get(),
                GameConstants.ITEM_COOLDOWNS.getOrDefault(ModItems.BLACKOUT.get(), 0)
        );
        return player.level().getData(ModAttachments.BLACKOUT_STATE).triggerBlackout();
    }

    public static boolean usePsychoMode(@NotNull Player player) {
        player.getCooldowns().addCooldown(
                ModItems.PSYCHO_MODE.get(),
                GameConstants.ITEM_COOLDOWNS.getOrDefault(ModItems.PSYCHO_MODE.get(), 0)
        );
        return player.getData(ModAttachments.PLAYER_PSYCHO).startPsycho();
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Balance", this.balance);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.balance = tag.getInt("Balance");
    }
}
