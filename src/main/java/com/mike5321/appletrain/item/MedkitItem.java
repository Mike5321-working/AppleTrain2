package com.mike5321.appletrain.item;

import net.minecraft.world.item.Item;

/**
 * Portable train medical kit. Holding it while pressing [F] on a downed player cuts
 * rescue time from 5.0 seconds down to 2.0 seconds and consumes the kit upon completion.
 */
public class MedkitItem extends Item {
    public MedkitItem(Properties properties) {
        super(properties);
    }
}
