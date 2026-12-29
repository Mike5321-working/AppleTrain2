package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.util.ShopEntry;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's PlayerPsychoComponent.
 * Synced to tracking players and self for psycho skin/bat rendering and armour tracking.
 */
public class PlayerPsychoState implements INBTSerializable<CompoundTag> {
    private final Player player;
    public int psychoTicks = 0;
    public int armour = 1;

    public PlayerPsychoState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.PSYCHO);
    }

    public void reset() {
        this.stopPsycho();
        this.sync();
    }

    public void clientTick() {
        if (this.psychoTicks <= 0) {
            return;
        }
        this.psychoTicks--;
        if (this.player.getMainHandItem().is(ModItems.BAT.get())) {
            return;
        }
        if (GameplayHooks.isPlayerAliveAndSurvival(this.player)) {
            for (int i = 0; i < 9; i++) {
                if (this.player.getInventory().getItem(i).is(ModItems.BAT.get())) {
                    this.player.getInventory().selected = i;
                    break;
                }
            }
        }
    }

    public void serverTick() {
        if (this.psychoTicks <= 0) {
            return;
        }
        if (this.psychoTicks == 1) {
            this.stopPsycho();
            this.sync();
        } else {
            this.psychoTicks--;
            if (GameplayHooks.isPlayerAliveAndSurvival(this.player) && !this.player.getMainHandItem().is(ModItems.BAT.get())) {
                this.selectBatHotbarSlot();
            }
            if (this.psychoTicks % 20 == 0) {
                this.sync();
            }
        }
    }

    public boolean startPsycho() {
        if (ShopEntry.insertStackInFreeSlot(this.player, new ItemStack(ModItems.BAT.get()))) {
            boolean wasActive = this.psychoTicks > 0;
            this.psychoTicks = GameConstants.PSYCHO_TIMER;
            this.armour = GameConstants.PSYCHO_MODE_ARMOUR;
            this.selectBatHotbarSlot();
            if (!wasActive && !this.player.level().isClientSide) {
                GameState gameState = this.player.level().getData(ModAttachments.GAME_STATE);
                gameState.setPsychosActive(gameState.getPsychosActive() + 1);
            }
            this.sync();
            return true;
        }
        return false;
    }

    /**
     * Snaps the player's selected hotbar slot to the Bat slot and informs the client if on server.
     */
    public void selectBatHotbarSlot() {
        for (int i = 0; i < 9; i++) {
            if (this.player.getInventory().getItem(i).is(ModItems.BAT.get())) {
                if (this.player.getInventory().selected != i) {
                    this.player.getInventory().selected = i;
                }
                if (this.player instanceof net.minecraft.server.level.ServerPlayer serverPlayer && serverPlayer.connection != null) {
                    serverPlayer.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(i));
                }
                break;
            }
        }
    }

    public void stopPsycho() {
        if (this.psychoTicks > 0 && !this.player.level().isClientSide) {
            GameState gameState = this.player.level().getData(ModAttachments.GAME_STATE);
            gameState.setPsychosActive(gameState.getPsychosActive() - 1);
        }
        this.psychoTicks = 0;
        this.armour = 0;
        this.player.getInventory().clearOrCountMatchingItems(
                stack -> stack.is(ModItems.BAT.get()),
                Integer.MAX_VALUE,
                this.player.inventoryMenu.getCraftSlots()
        );
    }

    /**
     * Clears stale psycho state (e.g. a player reconnecting after a previous round ended)
     * without decrementing the current world's {@code psychosActive} counter.
     */
    public void clearWithoutDecrementingWorldCount() {
        this.psychoTicks = 0;
        this.armour = 0;
        this.player.getInventory().clearOrCountMatchingItems(
                stack -> stack.is(ModItems.BAT.get()),
                Integer.MAX_VALUE,
                this.player.inventoryMenu.getCraftSlots()
        );
        this.sync();
    }

    public int getArmour() {
        return this.armour;
    }

    public void setArmour(int armour) {
        this.armour = armour;
        this.sync();
    }

    public int getPsychoTicks() {
        return this.psychoTicks;
    }

    public void setPsychoTicks(int ticks) {
        boolean wasActive = this.psychoTicks > 0;
        boolean nowActive = ticks > 0;
        this.psychoTicks = Math.max(0, ticks);
        if (wasActive != nowActive && !this.player.level().isClientSide) {
            GameState gameState = this.player.level().getData(ModAttachments.GAME_STATE);
            gameState.setPsychosActive(gameState.getPsychosActive() + (nowActive ? 1 : -1));
        }
        this.sync();
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("psychoTicks", this.psychoTicks);
        tag.putInt("armour", this.armour);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.psychoTicks = tag.contains("psychoTicks") ? tag.getInt("psychoTicks") : 0;
        this.armour = tag.contains("armour") ? tag.getInt("armour") : 1;
    }
}
