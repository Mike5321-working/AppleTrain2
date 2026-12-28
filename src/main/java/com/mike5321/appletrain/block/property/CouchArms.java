package com.mike5321.appletrain.block.property;

import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.NotNull;

public enum CouchArms implements StringRepresentable {
    LEFT("left"),
    RIGHT("right"),
    SINGLE("single"),
    NO_ARMS("no_arms");

    private final String name;

    CouchArms(String name) {
        this.name = name;
    }

    @Override
    public String toString() {
        return this.name;
    }

    @Override
    public @NotNull String getSerializedName() {
        return this.name;
    }
}
