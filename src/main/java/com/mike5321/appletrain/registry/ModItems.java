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

    // Unified train & arena authoring tools: 1 Console UI + 1 In-world Wand
    public static final DeferredItem<TrainToolItem> TRAIN_CONSOLE = registerTool("train_console",
            () -> new TrainToolItem("console", false, new Item.Properties().stacksTo(1)));
    public static final DeferredItem<TrainToolItem> TRAIN_WAND = registerTool("train_wand",
            () -> new TrainToolItem("wand", true, new Item.Properties().stacksTo(1)));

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
    public static final DeferredItem<Item> MEDKIT = registerEquipment("medkit", () -> new com.mike5321.appletrain.item.MedkitItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> HOST_BOOK = ITEMS.register("host_book", com.mike5321.appletrain.item.HostBookItem::new);
    public static final DeferredItem<Item> STORY_PROP = register("story_prop", () -> new Item(new Item.Properties().stacksTo(10)));
    public static final DeferredItem<Item> STORY_PURSE = register("story_purse", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> LETTER = registerEquipment("letter", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> BLACKOUT = register("blackout", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> POISON_VIAL = registerEquipment("poison_vial", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> SCORPION = registerEquipment("scorpion", () -> new Item(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> OLD_FASHIONED = registerEquipment("old_fashioned", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> MOJITO = registerEquipment("mojito", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> MARTINI = registerEquipment("martini", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> COSMOPOLITAN = registerEquipment("cosmopolitan", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> CHAMPAGNE = registerEquipment("champagne", () -> new CocktailItem(new Item.Properties().stacksTo(1).food(Foods.HONEY_BOTTLE)));
    public static final DeferredItem<Item> NOTE = registerEquipment("note", () -> new NoteItem(new Item.Properties().stacksTo(4)));

    static {
        TOOLS_TAB_ITEMS.add(HOST_BOOK);
        OPERATOR_TAB_ITEMS.add(HOST_BOOK);
        ITEMS.addAlias(AppleTrainMod.id("small_train_door"), AppleTrainMod.id("navy_steel_door"));
    }

    private ModItems() {
    }

    public static <T extends Item> DeferredItem<T> register(String name, Supplier<T> supplier) {
        return ITEMS.register(name, supplier);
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

    public static boolean isTrainWand(ItemStack stack) {
        return stack.is(TRAIN_WAND.get());
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
