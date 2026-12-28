package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.state.sync.StateSyncManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Replaces Wathe's dev.upcraft.datasync WeaponSkinsSupporterData with a native NeoForge Player Attachment.
 * Registered with {@code copyOnDeath()} so selected knife/revolver skins persist across deaths and rounds.
 */
public class PlayerSkinState implements INBTSerializable<CompoundTag> {
    private final Player player;
    private final Map<String, String> skins = new HashMap<>();

    public PlayerSkinState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerSkins(this.player);
    }

    public @NotNull String getSkin(@NotNull String itemPath) {
        return this.skins.getOrDefault(itemPath.toLowerCase(Locale.ROOT), "default");
    }

    public void setSkin(@NotNull String itemPath, @NotNull String skinName) {
        String key = itemPath.toLowerCase(Locale.ROOT);
        String value = skinName.toLowerCase(Locale.ROOT);
        if ("default".equals(value)) {
            this.skins.remove(key);
        } else {
            this.skins.put(key, value);
        }
        this.sync();
    }

    public void replaceAll(@NotNull Map<String, String> incoming) {
        this.skins.clear();
        incoming.forEach((k, v) -> this.skins.put(k.toLowerCase(Locale.ROOT), v.toLowerCase(Locale.ROOT)));
    }

    public @NotNull Map<String, String> getAllSkins() {
        return Collections.unmodifiableMap(new HashMap<>(this.skins));
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        CompoundTag mapTag = new CompoundTag();
        for (Map.Entry<String, String> entry : this.skins.entrySet()) {
            mapTag.putString(entry.getKey(), entry.getValue());
        }
        tag.put("skins", mapTag);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.skins.clear();
        CompoundTag mapTag = tag.getCompound("skins");
        for (String key : mapTag.getAllKeys()) {
            this.skins.put(key.toLowerCase(Locale.ROOT), mapTag.getString(key).toLowerCase(Locale.ROOT));
        }
    }
}
