package com.mike5321.appletrain.api;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameConstants;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry of all built-in and extension roles.
 */
public final class ModRoles {
    public static final List<Role> ROLES = new ArrayList<>();
    public static final Map<ResourceLocation, Role> ROLES_BY_ID = new LinkedHashMap<>();

    public static final Role DISCOVERY_CIVILIAN = registerRole(new Role(
            AppleTrainMod.id("discovery_civilian"), 0x36E51B, true, false, Role.MoodType.NONE, -1, true));
    public static final Role CIVILIAN = registerRole(new Role(
            AppleTrainMod.id("civilian"), 0x36E51B, true, false, Role.MoodType.REAL, GameConstants.getInTicks(0, 10), false));
    public static final Role VIGILANTE = registerRole(new Role(
            AppleTrainMod.id("vigilante"), 0x1B8AE5, true, false, Role.MoodType.REAL, GameConstants.getInTicks(0, 10), false));
    public static final Role KILLER = registerRole(new Role(
            AppleTrainMod.id("killer"), 0xC13838, false, true, Role.MoodType.FAKE, -1, true));
    public static final Role SECRET_KILLER = registerRole(new Role(
            AppleTrainMod.id("secret_killer"), 0xC13838, false, true, Role.MoodType.FAKE, -1, true));
    public static final Role LOOSE_END = registerRole(new Role(
            AppleTrainMod.id("loose_end"), 0x9F0000, false, false, Role.MoodType.NONE, -1, false));

    private ModRoles() {
    }

    public static Role registerRole(Role role) {
        ROLES.add(role);
        ROLES_BY_ID.put(role.identifier(), role);
        return role;
    }

    public static @Nullable Role fromId(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        Role direct = ROLES_BY_ID.get(id);
        if (direct != null) {
            return direct;
        }
        if ("wathe".equals(id.getNamespace()) || "trainmurdermystery".equals(id.getNamespace())) {
            return ROLES_BY_ID.get(AppleTrainMod.id(id.getPath()));
        }
        return null;
    }
}
