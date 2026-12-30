package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, AppleTrainMod.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> BUILDING_TAB = CREATIVE_TABS.register(
            "building",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + AppleTrainMod.MOD_ID + ".building"))
                    .icon(() -> new ItemStack(ModBlocks.TARNISHED_GOLD_PILLAR.get()))
                    .displayItems((params, output) -> {
                        for (Supplier<? extends Item> item : ModItems.BUILDING_TAB_ITEMS) {
                            output.accept(item.get());
                        }
                    })
                    .build()
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> DECORATION_TAB = CREATIVE_TABS.register(
            "decoration",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + AppleTrainMod.MOD_ID + ".decoration"))
                    .withTabsBefore(BUILDING_TAB.getId())
                    .icon(() -> new ItemStack(ModBlocks.TARNISHED_GOLD_VENT_SHAFT.get()))
                    .displayItems((params, output) -> {
                        for (Supplier<? extends Item> item : ModItems.DECORATION_TAB_ITEMS) {
                            output.accept(item.get());
                        }
                    })
                    .build()
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> EQUIPMENT_TAB = CREATIVE_TABS.register(
            "equipment",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + AppleTrainMod.MOD_ID + ".equipment"))
                    .withTabsBefore(DECORATION_TAB.getId())
                    .icon(() -> new ItemStack(ModItems.KEY.get()))
                    .displayItems((params, output) -> {
                        for (Supplier<? extends Item> item : ModItems.EQUIPMENT_TAB_ITEMS) {
                            output.accept(item.get());
                        }
                    })
                    .build()
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TOOLS_TAB = CREATIVE_TABS.register(
            "tools",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + AppleTrainMod.MOD_ID + ".tools"))
                    .withTabsBefore(EQUIPMENT_TAB.getId())
                    .icon(() -> new ItemStack(ModItems.TRAIN_CONTROLLER.get()))
                    .displayItems((params, output) -> {
                        for (Supplier<? extends Item> item : ModItems.TOOLS_TAB_ITEMS) {
                            output.accept(item.get());
                        }
                    })
                    .build()
    );

    private ModCreativeTabs() {
    }

    public static void register(IEventBus modEventBus) {
        CREATIVE_TABS.register(modEventBus);
        modEventBus.addListener(ModCreativeTabs::onBuildCreativeModeTabContents);
    }

    private static void onBuildCreativeModeTabContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.OP_BLOCKS) {
            for (Supplier<? extends Item> item : ModItems.OPERATOR_TAB_ITEMS) {
                event.accept(item.get());
            }
        }
    }
}
