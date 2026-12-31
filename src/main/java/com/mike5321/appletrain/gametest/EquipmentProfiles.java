package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.game.GameConstants;

/** Synthetic capabilities for item and extension tests only. Never registered or dealt. */
final class EquipmentProfiles {
    static final Role SHOP = new Role(AppleTrainMod.id("test_shop"), 0, false, true, Role.MoodType.FAKE, -1, true);
    static final Role RESTRICTED = new Role(AppleTrainMod.id("test_restricted"), 0, true, false,
            Role.MoodType.REAL, GameConstants.getInTicks(0,10), false);
    private EquipmentProfiles() {}
}
