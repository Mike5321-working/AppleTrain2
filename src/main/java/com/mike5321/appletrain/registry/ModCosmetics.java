package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.game.GameplayHooks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Weapon skin registry for knives and revolvers.
 * Replaces WatheCosmetics without dev.upcraft.datasync; skins are synced via PlayerSkinState in Phase 2.
 */
public final class ModCosmetics {
    public static final ItemSkinsManager KNIFE_SKINS_MANAGER = new ItemSkinsManager();
    public static final ItemSkinsManager REVOLVER_SKINS_MANAGER = new ItemSkinsManager();

    private static boolean initialized = false;

    private ModCosmetics() {
    }

    public static synchronized void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;

        KNIFE_SKINS_MANAGER.registerKnifeSkin("default", 0xFF404040, "Kitchen Knife");
        KNIFE_SKINS_MANAGER.registerKnifeSkin("feather", 0xFFEDA400, "The Harpy's Feather");
        KNIFE_SKINS_MANAGER.registerKnifeSkin("ceremonial", 0xFFFFA93E, "Ceremonial Dagger");
        KNIFE_SKINS_MANAGER.registerKnifeSkin("pick", 0xFF8D4A51, "Ice Pick");

        REVOLVER_SKINS_MANAGER.registerRevolverSkin("default", 0xFF404040, "Revolver", null);
        REVOLVER_SKINS_MANAGER.registerRevolverSkin("duelist", 0xFFEDA400, "The Duelist", new Vec3(0.1f, 0.175f, -0.35f));
        REVOLVER_SKINS_MANAGER.registerRevolverSkin("broomhandle", 0xFF6E4B47, "Broomhandle", null);
        REVOLVER_SKINS_MANAGER.registerRevolverSkin("blundabust", 0xFF6E3B2A, "Blundabust", new Vec3(0.1f, 0.21f, -0.35f));
        REVOLVER_SKINS_MANAGER.registerRevolverSkin("western", 0xFF8E8770, "Western", null);
        REVOLVER_SKINS_MANAGER.registerRevolverSkin("bayonet", 0xFF811A2B, "Bayonet", null);
    }

    public static @NotNull String getSkinName(@NotNull ItemStack itemStack) {
        return GameplayHooks.getWeaponSkinName(itemStack);
    }

    public static ItemSkinsManager.Skin getSkin(@NotNull ItemSkinsManager skinsManager, @NotNull ItemStack itemStack) {
        return skinsManager.fromString(getSkinName(itemStack));
    }

    public static void cycleSkin(@NotNull Player player, @NotNull ItemStack itemStack, @NotNull ItemSkinsManager skinsManager) {
        if (!ServerConfig.isAllowFreeWeaponSkins()) {
            return;
        }
        ItemSkinsManager.Skin current = getSkin(skinsManager, itemStack);
        ItemSkinsManager.Skin next = skinsManager.getNext(current);
        GameplayHooks.setWeaponSkinName(player, itemStack, next.getName());
    }

    public static class ItemSkinsManager {
        public final List<Skin> skinList = new ArrayList<>();

        public Skin registerKnifeSkin(String name, int color, @Nullable String tooltipName) {
            Skin skin = new Skin(name, color, tooltipName, null);
            this.skinList.add(skin);
            return skin;
        }

        public Skin registerRevolverSkin(String name, int color, @Nullable String tooltipName, @Nullable Vec3 flashOffset) {
            Skin skin = new Skin(name, color, tooltipName, flashOffset);
            this.skinList.add(skin);
            return skin;
        }

        public Skin fromString(String name) {
            for (Skin skin : this.skinList) {
                if (skin.getName().equalsIgnoreCase(name)) {
                    return skin;
                }
            }
            return this.skinList.isEmpty() ? null : this.skinList.getFirst();
        }

        public Skin getNext(@Nullable Skin skin) {
            if (this.skinList.isEmpty()) {
                return null;
            }
            if (skin == null) {
                return this.skinList.getFirst();
            }
            return this.skinList.get((this.skinList.indexOf(skin) + 1) % this.skinList.size());
        }

        public static class Skin {
            public final String name;
            public final int color;
            public final @Nullable String tooltipName;
            public final Random random;
            public final @Nullable Vec3 flashOffset;

            public Skin(String name, int color, @Nullable String tooltipName, @Nullable Vec3 flashOffset) {
                this.name = name;
                this.color = color;
                this.tooltipName = tooltipName;
                this.flashOffset = flashOffset;
                this.random = new Random();
            }

            public String getName() {
                return this.name;
            }

            public int getColor() {
                return this.color;
            }
        }
    }
}
