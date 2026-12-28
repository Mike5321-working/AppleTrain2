package com.mike5321.appletrain.game;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.player.PlayerShopState;
import com.mike5321.appletrain.util.ShopEntry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Core gameplay constants, item cooldowns, and killer shop catalog.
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

    // Task Variables
    public static final float MOOD_GAIN = 0.5f;
    public static final float MOOD_DRAIN = 1f / getInTicks(4, 0);
    public static final int TIME_TO_FIRST_TASK = getInTicks(0, 30);
    public static final int MIN_TASK_COOLDOWN = getInTicks(0, 30);
    public static final int MAX_TASK_COOLDOWN = getInTicks(1, 0);
    public static final int SLEEP_TASK_DURATION = getInTicks(0, 8);
    public static final int OUTSIDE_TASK_DURATION = getInTicks(0, 8);
    public static final float MID_MOOD_THRESHOLD = 0.55f;
    public static final float DEPRESSIVE_MOOD_THRESHOLD = 0.2f;
    public static final float ITEM_PSYCHOSIS_CHANCE = 0.5f;
    public static final int ITEM_PSYCHOSIS_REROLL_TIME = 200;

    // Shop Variables (populated in init() after registries bind)
    public static final List<ShopEntry> SHOP_ENTRIES = new ArrayList<>();
    public static final int MONEY_START = 100;
    public static final Function<Long, Integer> PASSIVE_MONEY_TICKER = time -> {
        if (time % getInTicks(0, 10) == 0) {
            return 5;
        }
        return 0;
    };
    public static final int MONEY_PER_KILL = 100;
    public static final int PSYCHO_MODE_ARMOUR = 1;

    // Timers
    public static final int PSYCHO_TIMER = getInTicks(0, 30);
    public static final int FIRECRACKER_TIMER = getInTicks(0, 15);
    public static final int BLACKOUT_MIN_DURATION = getInTicks(0, 15);
    public static final int BLACKOUT_MAX_DURATION = getInTicks(0, 20);
    public static final int TIME_ON_CIVILIAN_KILL = getInTicks(1, 0);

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
        ITEM_COOLDOWNS.put(ModItems.PSYCHO_MODE.get(), getInTicks(5, 0));
        ITEM_COOLDOWNS.put(ModItems.BLACKOUT.get(), getInTicks(3, 0));

        SHOP_ENTRIES.clear();
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.KNIFE.get()), 100, ShopEntry.Type.WEAPON));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.REVOLVER.get()), 300, ShopEntry.Type.WEAPON));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.GRENADE.get()), 350, ShopEntry.Type.WEAPON));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.PSYCHO_MODE.get()), 300, ShopEntry.Type.WEAPON) {
            @Override
            public boolean onBuy(@NotNull Player player) {
                return PlayerShopState.usePsychoMode(player);
            }
        });
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.POISON_VIAL.get()), 100, ShopEntry.Type.POISON));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.SCORPION.get()), 50, ShopEntry.Type.POISON));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.FIRECRACKER.get()), 10, ShopEntry.Type.TOOL));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.LOCKPICK.get()), 50, ShopEntry.Type.TOOL));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.CROWBAR.get()), 25, ShopEntry.Type.TOOL));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.BODY_BAG.get()), 200, ShopEntry.Type.TOOL));
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.BLACKOUT.get()), 200, ShopEntry.Type.TOOL) {
            @Override
            public boolean onBuy(@NotNull Player player) {
                return PlayerShopState.useBlackout(player);
            }
        });
        SHOP_ENTRIES.add(new ShopEntry(new ItemStack(ModItems.NOTE.get(), 4), 10, ShopEntry.Type.TOOL));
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
        ResourceLocation FELL_OUT_OF_TRAIN = AppleTrainMod.id("fell_out_of_train");
    }
}
