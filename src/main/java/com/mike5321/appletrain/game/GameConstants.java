package com.mike5321.appletrain.game;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

import java.util.HashMap;
import java.util.Map;

/**
 * Core gameplay constants and item cooldowns.
 * Note: {@link #init()} must be called during FMLCommonSetupEvent (after DeferredRegister entries are bound).
 */
public final class GameConstants {
    // Logistics
    public static final int FADE_TIME = 40;
    public static final int FADE_PAUSE = 20;

    // Blocks
    public static final int DOOR_AUTOCLOSE_TIME = getInTicks(0, 5);
    public static final int JAMMED_DOOR_TIME = getInTicks(1, 0);

    // Items (populated in init() after registries bind)
    public static final Map<Item, Integer> ITEM_COOLDOWNS = new HashMap<>();

    // Corpses
    public static final int TIME_TO_DECOMPOSITION = getInTicks(1, 0);
    public static final int DECOMPOSING_TIME = getInTicks(4, 0);

    // Timers
    public static final int FIRECRACKER_TIMER = getInTicks(0, 15);
    public static final int BLACKOUT_MIN_DURATION = getInTicks(0, 15);
    public static final int BLACKOUT_MAX_DURATION = getInTicks(0, 20);
    public static final int TIME_ON_CIVILIAN_KILL = getInTicks(1, 0);

    // Downed / Revive / Drag (aligned with V8 prototype timings)
    public static final int DOWNED_FALL_TICKS = 17;              // ~0.86s weighted forward collapse
    public static final int DOWNED_BLEEDOUT_TICKS = getInTicks(0, 30); // 30s bleedout limit
    public static final int DOWNED_GASP_INTERVAL_TICKS = 80;     // ~4.0s auto-gasp cadence
    public static final int RESCUE_NORMAL_TICKS = 100;           // 5.0s barehanded F-hold rescue
    public static final int RESCUE_MEDKIT_TICKS = 40;            // 2.0s medkit F-hold rescue
    public static final int RESCUE_RISE_TICKS = 27;              // ~1.35s smooth stand-up animation
    public static final int RESCUE_WEAKNESS_TICKS = 80;          // 4.0s post-revive weakness sway

    // Unified Stamina & Exhaustion (reduced 20% from 10s -> 8s = 160 ticks across all roles)
    public static final int MAX_SPRINT_TICKS = getInTicks(0, 8);
    public static final float SPRINT_REGEN_PER_TICK = 0.25f;
    public static final float SPRINT_PANT_THRESHOLD_RATIO = 0.40f;   // <= 40%: heavy panting & dizziness ramp up
    public static final float SPRINT_EXHAUSTION_RATIO = 0.20f;       // <= 20%: linear speed decay, cough & sprint lock
    public static final float BASE_WALK_SPEED = 0.07f;
    public static final float BASE_SPRINT_SPEED = 0.10f;
    public static final float EXHAUSTED_MIN_SPEED = 0.056f;          // -20% walk speed floor at 0% stamina

    private static boolean initialized = false;

    private GameConstants() {
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        ITEM_COOLDOWNS.clear();
        ITEM_COOLDOWNS.put(ModItems.KNIFE.get(), getInTicks(1, 0));
        ITEM_COOLDOWNS.put(ModItems.REVOLVER.get(), getInTicks(0, 10));
        ITEM_COOLDOWNS.put(ModItems.DERRINGER.get(), getInTicks(0, 0));
        ITEM_COOLDOWNS.put(ModItems.GRENADE.get(), getInTicks(5, 0));
        ITEM_COOLDOWNS.put(ModItems.LOCKPICK.get(), getInTicks(3, 0));
        ITEM_COOLDOWNS.put(ModItems.CROWBAR.get(), getInTicks(0, 10));
        ITEM_COOLDOWNS.put(ModItems.BODY_BAG.get(), getInTicks(5, 0));
        ITEM_COOLDOWNS.put(ModItems.BLACKOUT.get(), getInTicks(3, 0));
    }

    public static int getInTicks(int minutes, int seconds) {
        return (minutes * 60 + seconds) * 20;
    }

    public interface DeathReasons {
        ResourceLocation GENERIC = AppleTrainMod.id("generic");
        ResourceLocation KNIFE = AppleTrainMod.id("knife_stab");
        ResourceLocation GUN = AppleTrainMod.id("gun_shot");
        ResourceLocation BAT = AppleTrainMod.id("bat_hit");
        ResourceLocation GRENADE = AppleTrainMod.id("grenade");
        ResourceLocation POISON = AppleTrainMod.id("poison");
        ResourceLocation HYPOTHERMIA = AppleTrainMod.id("hypothermia");
        ResourceLocation FELL_OUT_OF_TRAIN = AppleTrainMod.id("fell_out_of_train");
    }
}
