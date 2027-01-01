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

    public static final Role TRAVELER = registerRole(new Role(
            AppleTrainMod.id("traveler"), 0xDEC999, GameConstants.MAX_SPRINT_TICKS, true));

    private ModRoles() {
    }

    public static Role registerRole(Role role) {
        ROLES.add(role);
        ROLES_BY_ID.put(role.identifier(), role);
        return role;
    }

    public static @Nullable Role fromId(@Nullable ResourceLocation id) {
        return id != null ? ROLES_BY_ID.get(id) : null;
    }
}
