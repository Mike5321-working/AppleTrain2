package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's PlayerNoteComponent.
 * Synced privately to the owning player only.
 */
public class PlayerNoteState implements INBTSerializable<CompoundTag> {
    private final Player player;
    public String[] text = new String[]{"", "", "", ""};
    public boolean written = false;

    public PlayerNoteState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.NOTE);
    }

    public void reset() {
        this.text = new String[]{"", "", "", ""};
        this.written = false;
        this.sync();
    }

    public void setNote(@NotNull String line1, @NotNull String line2, @NotNull String line3, @NotNull String line4) {
        this.text = new String[]{line1, line2, line3, line4};
        this.written = !line1.isEmpty() || !line2.isEmpty() || !line3.isEmpty() || !line4.isEmpty();
        this.sync();
    }

    public String[] getLines() {
        return this.text;
    }

    public boolean isWritten() {
        return this.written;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putString("line1", this.text[0]);
        tag.putString("line2", this.text[1]);
        tag.putString("line3", this.text[2]);
        tag.putString("line4", this.text[3]);
        tag.putBoolean("written", this.written);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.text[0] = tag.getString("line1");
        this.text[1] = tag.getString("line2");
        this.text[2] = tag.getString("line3");
        this.text[3] = tag.getString("line4");
        this.written = tag.getBoolean("written");
    }
}
