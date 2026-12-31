package com.mike5321.appletrain.api;

import net.minecraft.resources.ResourceLocation;

/**
 * Defines a playable role on the train (civilian, vigilante, killer, etc.).
 */
public final class Role {
    private final ResourceLocation identifier;
    private final int color;
    private final boolean innocent;
    private final boolean canUseKiller;
    private final int maxSprintTime;
    private final boolean canSeeTime;

    /**
     * @param identifier    the mod id and name of the role
     * @param color         the role announcement color
     * @param innocent      whether the gun drops when shot and counts as a civilian for win conditions
     * @param canUseKiller  whether the player belongs to the killer team (cohort tags, poison markers, etc.)
     * @param maxSprintTime maximum sprint time in ticks (-1 for unlimited)
     * @param canSeeTime    whether this role can see the game timer
     */
    public Role(ResourceLocation identifier, int color, boolean innocent, boolean canUseKiller,
                int maxSprintTime, boolean canSeeTime) {
        this.identifier = identifier;
        this.color = color;
        this.innocent = innocent;
        this.canUseKiller = canUseKiller;
        this.maxSprintTime = maxSprintTime;
        this.canSeeTime = canSeeTime;
    }

    public ResourceLocation identifier() {
        return this.identifier;
    }

    public int color() {
        return this.color;
    }

    public boolean isInnocent() {
        return this.innocent;
    }

    public boolean canUseKiller() {
        return this.canUseKiller;
    }

    public int getMaxSprintTime() {
        return this.maxSprintTime;
    }

    public boolean canSeeTime() {
        return this.canSeeTime;
    }
}
