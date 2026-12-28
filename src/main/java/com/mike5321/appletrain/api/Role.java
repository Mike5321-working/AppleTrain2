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
    private final MoodType moodType;
    private final int maxSprintTime;
    private final boolean canSeeTime;

    public enum MoodType {
        NONE, REAL, FAKE
    }

    /**
     * @param identifier    the mod id and name of the role
     * @param color         the role announcement color
     * @param innocent      whether the gun drops when shot and counts as a civilian for win conditions
     * @param canUseKiller  whether the player can see and use killer features (shop, instinct, etc.)
     * @param moodType      the mood behavior for this role
     * @param maxSprintTime maximum sprint time in ticks (-1 for unlimited)
     * @param canSeeTime    whether this role can see the game timer
     */
    public Role(ResourceLocation identifier, int color, boolean innocent, boolean canUseKiller,
                MoodType moodType, int maxSprintTime, boolean canSeeTime) {
        this.identifier = identifier;
        this.color = color;
        this.innocent = innocent;
        this.canUseKiller = canUseKiller;
        this.moodType = moodType;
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

    public MoodType getMoodType() {
        return this.moodType;
    }

    public int getMaxSprintTime() {
        return this.maxSprintTime;
    }

    public boolean canSeeTime() {
        return this.canSeeTime;
    }
}
