package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's PlayerVariablesComponent.
 * Tracks per-round innocent kill streak for revolver backfire probability; synced privately to self.
 */
public class PlayerVarsState implements INBTSerializable<CompoundTag> {
    private final Player player;
    public int innocentKills = 0;

    public PlayerVarsState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.PLAYER_VARS);
    }

    public void reset() {
        this.setInnocentKills(0);
    }

    public int getInnocentKills() {
        return this.innocentKills;
    }

    public void incrementInnocentKills() {
        this.setInnocentKills(this.innocentKills + 1);
    }

    public void setInnocentKills(int innocentKills) {
        this.innocentKills = Math.max(0, innocentKills);
        this.sync();
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("InnocentKills", this.innocentKills);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.innocentKills = tag.contains("InnocentKills") ? tag.getInt("InnocentKills") : 0;
    }
}
