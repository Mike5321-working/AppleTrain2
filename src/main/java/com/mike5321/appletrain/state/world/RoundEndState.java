package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/** Public result of the service. Individual scores stay in the owner's story view. */
public final class RoundEndState implements INBTSerializable<CompoundTag> {
    private final Level level;
    private String outcome = "";

    public RoundEndState(Level level) { this.level = level; }
    public void clear() { setOutcome(""); }
    public String getOutcome() { return outcome; }
    public void setOutcome(String outcome) {
        this.outcome = outcome;
        StateSyncManager.syncWorldState(level, WorldStateKind.ROUND_END);
    }

    @Override public @NotNull CompoundTag serializeNBT(@NotNull HolderLookup.Provider provider) {
        CompoundTag data = new CompoundTag();
        data.putString("Outcome", outcome);
        return data;
    }

    @Override public void deserializeNBT(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag data) {
        outcome = data.getString("Outcome");
    }
}
