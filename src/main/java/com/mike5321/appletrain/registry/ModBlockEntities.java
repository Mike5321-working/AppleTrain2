package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mike5321.appletrain.blockentity.ChimneyBlockEntity;
import com.mike5321.appletrain.blockentity.HornBlockEntity;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.blockentity.SprinklerBlockEntity;
import com.mike5321.appletrain.blockentity.TrimmedBedBlockEntity;
import com.mike5321.appletrain.blockentity.WheelBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AppleTrainMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SprinklerBlockEntity>> SPRINKLER = register(
            "sprinkler",
            () -> BlockEntityType.Builder.of(
                    SprinklerBlockEntity::new,
                    ModBlocks.GOLD_SPRINKLER.get(),
                    ModBlocks.STAINLESS_STEEL_SPRINKLER.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> SMALL_GLASS_DOOR = register(
            "small_glass_door",
            () -> BlockEntityType.Builder.of(
                    SmallDoorBlockEntity::createGlass,
                    ModBlocks.SMALL_GLASS_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> SMALL_WOOD_DOOR = register(
            "small_wood_door",
            () -> BlockEntityType.Builder.of(
                    SmallDoorBlockEntity::createWood,
                    ModBlocks.SMALL_WOOD_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> ANTHRACITE_STEEL_DOOR = register(
            "anthracite_steel_door",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SmallDoorBlockEntity(ModBlockEntities.ANTHRACITE_STEEL_DOOR.get(), pos, state),
                    ModBlocks.ANTHRACITE_STEEL_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> KHAKI_STEEL_DOOR = register(
            "khaki_steel_door",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SmallDoorBlockEntity(ModBlockEntities.KHAKI_STEEL_DOOR.get(), pos, state),
                    ModBlocks.KHAKI_STEEL_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> MAROON_STEEL_DOOR = register(
            "maroon_steel_door",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SmallDoorBlockEntity(ModBlockEntities.MAROON_STEEL_DOOR.get(), pos, state),
                    ModBlocks.MAROON_STEEL_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> MUNTZ_STEEL_DOOR = register(
            "muntz_steel_door",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SmallDoorBlockEntity(ModBlockEntities.MUNTZ_STEEL_DOOR.get(), pos, state),
                    ModBlocks.MUNTZ_STEEL_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SmallDoorBlockEntity>> NAVY_STEEL_DOOR = register(
            "navy_steel_door",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new SmallDoorBlockEntity(ModBlockEntities.NAVY_STEEL_DOOR.get(), pos, state),
                    ModBlocks.NAVY_STEEL_DOOR.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WheelBlockEntity>> WHEEL = register(
            "wheel",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new WheelBlockEntity(ModBlockEntities.WHEEL.get(), pos, state),
                    ModBlocks.WHEEL.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WheelBlockEntity>> RUSTED_WHEEL = register(
            "rusted_wheel",
            () -> BlockEntityType.Builder.of(
                    (pos, state) -> new WheelBlockEntity(ModBlockEntities.RUSTED_WHEEL.get(), pos, state),
                    ModBlocks.RUSTED_WHEEL.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BeveragePlateBlockEntity>> BEVERAGE_PLATE = register(
            "beverage_plate",
            () -> BlockEntityType.Builder.of(
                    BeveragePlateBlockEntity::new,
                    ModBlocks.FOOD_PLATTER.get(),
                    ModBlocks.DRINK_TRAY.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TrimmedBedBlockEntity>> TRIMMED_BED = register(
            "trimmed_bed",
            () -> BlockEntityType.Builder.of(
                    TrimmedBedBlockEntity::create,
                    ModBlocks.RED_TRIMMED_BED.get(),
                    ModBlocks.WHITE_TRIMMED_BED.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HornBlockEntity>> HORN = register(
            "horn",
            () -> BlockEntityType.Builder.of(
                    HornBlockEntity::new,
                    ModBlocks.HORN.get()
            ).build(null)
    );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ChimneyBlockEntity>> CHIMNEY = register(
            "chimney",
            () -> BlockEntityType.Builder.of(
                    ChimneyBlockEntity::new,
                    ModBlocks.CHIMNEY.get()
            ).build(null)
    );

    static {
        ResourceLocation navyDoorId = AppleTrainMod.id("navy_steel_door");
        BLOCK_ENTITIES.addAlias(AppleTrainMod.id("small_train_door"), navyDoorId);
        BLOCK_ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath("wathe", "small_train_door"), navyDoorId);
        BLOCK_ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath("trainmurdermystery", "small_train_door"), navyDoorId);
    }

    private ModBlockEntities() {
    }

    private static <T extends BlockEntity> DeferredHolder<BlockEntityType<?>, BlockEntityType<T>> register(
            String name, Supplier<BlockEntityType<T>> supplier
    ) {
        DeferredHolder<BlockEntityType<?>, BlockEntityType<T>> holder = BLOCK_ENTITIES.register(name, supplier);
        BLOCK_ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath("wathe", name), AppleTrainMod.id(name));
        BLOCK_ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath("trainmurdermystery", name), AppleTrainMod.id(name));
        return holder;
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
    }
}
