package com.mike5321.appletrain.api;

import net.minecraft.resources.ResourceLocation;

/**
 * Defines a playable role on the train.
 */
public final class Role {
    private final ResourceLocation identifier;
    private final int color;
    private final int maxSprintTime;
    private final boolean canSeeTime;

    /**
     * @param identifier    the mod id and name of the role
     * @param color         the role display color
     * @param maxSprintTime maximum sprint time in ticks (-1 for unlimited)
     * @param canSeeTime    whether this role can see the game timer
     */
    public Role(ResourceLocation identifier, int color, int maxSprintTime, boolean canSeeTime) {
        this.identifier = identifier;
        this.color = color;
        this.maxSprintTime = maxSprintTime;
        this.canSeeTime = canSeeTime;
    }

    public ResourceLocation identifier() {
        return this.identifier;
    }

    public int color() {
        return this.color;
    }

    public int getMaxSprintTime() {
        return this.maxSprintTime;
    }

    public boolean canSeeTime() {
        return this.canSeeTime;
    }
}
