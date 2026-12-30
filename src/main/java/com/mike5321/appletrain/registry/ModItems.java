package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.item.BatItem;
import com.mike5321.appletrain.item.BodyBagItem;
import com.mike5321.appletrain.item.CocktailItem;
import com.mike5321.appletrain.item.CrowbarItem;
import com.mike5321.appletrain.item.DerringerItem;
import com.mike5321.appletrain.item.FirecrackerItem;
import com.mike5321.appletrain.item.GrenadeItem;
import com.mike5321.appletrain.item.KeyItem;
import com.mike5321.appletrain.item.KnifeItem;
import com.mike5321.appletrain.item.LockpickItem;
import com.mike5321.appletrain.item.NoteItem;
import com.mike5321.appletrain.item.RevolverItem;
import com.mike5321.appletrain.item.TrainToolItem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.Foods;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tiers;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AppleTrainMod.MOD_ID);

    public static final List<Supplier<? extends Item>> BUILDING_TAB_ITEMS = new ArrayList<>();
    public static final List<Supplier<? extends Item>> DECORATION_TAB_ITEMS = new ArrayList<>();
    public static final List<Supplier<? extends Item>> EQUIPMENT_TAB_ITEMS = new ArrayList<>();
    public static final List<Supplier<? extends Item>> TOOLS_TAB_ITEMS = new ArrayList<>();
    public static final List<Supplier<? extends Item>> OPERATOR_TAB_ITEMS = new ArrayList<>();

    // Categorized train & mapmaking tools (bound to dedicated stage/category UIs on right-click)
    public static final DeferredItem<TrainToolItem> WORKSHOP_PASS = registerTool("workshop_pass",
            () -> new TrainToolItem("workshop", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> TRAIN_CONTROLLER = registerTool("train_controller",
            () -> new TrainToolItem("templates", true, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> COMPONENT_MARKER = registerTool("component_marker",
            () -> new TrainToolItem("markers", true, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> TRAIN_BLUEPRINT = registerTool("train_blueprint",
            () -> new TrainToolItem("blueprint", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> ROUTE_PLANNER = registerTool("route_planner",
            () -> new TrainToolItem("route", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> TRAIN_REMOTE = registerTool("train_remote",
            () -> new TrainToolItem("dispatch", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> POWER_TABLET = registerTool("power_tablet",
            () -> new TrainToolItem("power", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> EVENT_DIRECTOR = registerTool("event_director",
            () -> new TrainToolItem("events", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> MATCH_FLAG = registerTool("match_flag",
            () -> new TrainToolItem("match", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> YARD_PASS = registerTool("yard_pass",
            () -> new TrainToolItem("yard", false, new Item.Properties().stacksTo(1)));

    public static final DeferredItem<Item> KEY = registerEquipment("key", () -> new KeyItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> LOCKPICK = registerEquipment("lockpick", () -> new LockpickItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> KNIFE = registerEquipment(KnifeItem.ITEM_ID.getPath(), () -> new KnifeItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> BAT = registerEquipment("bat", () -> new BatItem(
            new Item.Properties().stacksTo(1).attributes(AxeItem.createAttributes(Tiers.WOOD, 0.0F, -3.0F))
    ));
    public static final DeferredItem<Item> CROWBAR = registerEquipment("crowbar", () -> new CrowbarItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> GRENADE = registerEquipment("grenade", () -> new GrenadeItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> THROWN_GRENADE = register("thrown_grenade", () -> new GrenadeItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> FIRECRACKER = registerEquipment("firecracker", () -> new FirecrackerItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> REVOLVER = registerEquipment("revolver", () -> new RevolverItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> DERRINGER = registerEquipment("derringer", () -> new DerringerItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> BODY_BAG = registerEquipment("body_bag", () -> new BodyBagItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> LETTER = registerEquipment("letter", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> BLACKOUT = register("blackout", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> PSYCHO_MODE = register("psycho_mode", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> POISON_VIAL = registerEquipment("poison_vial", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> SCORPION = registerEquipment("scorpion", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> OLD_FASHIONED = registerEquipment("old_fashioned", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> MOJITO = registerEquipment("mojito", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> MARTINI = registerEquipment("martini", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> COSMOPOLITAN = registerEquipment("cosmopolitan", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> CHAMPAGNE = registerEquipment("champagne", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> NOTE = registerEquipment("note", () -> new NoteItem(new Item.Properties().stacksTo(4)));

    static {
        ResourceLocation navyDoorId = AppleTrainMod.id("navy_steel_door");
        ITEMS.addAlias(AppleTrainMod.id("small_train_door"), navyDoorId);
        ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("wathe", "small_train_door"), navyDoorId);
        ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("trainmurdermystery", "small_train_door"), navyDoorId);
    }

    private ModItems() {
    }

    public static <T extends Item> DeferredItem<T> register(String name, Supplier<T> supplier) {
        DeferredItem<T> item = ITEMS.register(name, supplier);
        addLegacyAliases(name);
        return item;
    }

    private static <T extends Item> DeferredItem<T> registerEquipment(String name, Supplier<T> supplier) {
        DeferredItem<T> item = register(name, supplier);
        EQUIPMENT_TAB_ITEMS.add(item);
        return item;
    }

    private static <T extends Item> DeferredItem<T> registerTool(String name, Supplier<T> supplier) {
        DeferredItem<T> item = ITEMS.register(name, supplier);
        TOOLS_TAB_ITEMS.add(item);
        return item;
    }

    public static boolean isWorkshopSelectionTool(ItemStack stack) {
        return stack.is(TRAIN_CONTROLLER.get()) || stack.is(COMPONENT_MARKER.get());
    }

    public static void addLegacyAliases(String path) {
        ResourceLocation target = AppleTrainMod.id(path);
        ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("wathe", path), target);
        ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath("trainmurdermystery", path), target);
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
