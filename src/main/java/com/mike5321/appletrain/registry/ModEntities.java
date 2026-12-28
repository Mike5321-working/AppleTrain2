package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.entity.SeatEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, AppleTrainMod.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<SeatEntity>> SEAT = register(
            "seat",
            () -> EntityType.Builder.of(SeatEntity::new, MobCategory.MISC)
                    .sized(1.0f, 1.0f)
                    .clientTrackingRange(128)
                    .noSummon()
                    .build("seat")
    );

    public static final DeferredHolder<EntityType<?>, EntityType<PlayerBodyEntity>> PLAYER_BODY = register(
            "player_body",
            () -> EntityType.Builder.of(PlayerBodyEntity::new, MobCategory.MISC)
                    .sized(1.0f, 0.25f)
                    .clientTrackingRange(128)
                    .noSummon()
                    .build("player_body")
    );

    public static final DeferredHolder<EntityType<?>, EntityType<FirecrackerEntity>> FIRECRACKER = register(
            "firecracker",
            () -> EntityType.Builder.of(FirecrackerEntity::new, MobCategory.MISC)
                    .sized(0.2f, 0.2f)
                    .clientTrackingRange(128)
                    .build("firecracker")
    );

    public static final DeferredHolder<EntityType<?>, EntityType<GrenadeEntity>> GRENADE = register(
            "grenade",
            () -> EntityType.Builder.<GrenadeEntity>of(GrenadeEntity::new, MobCategory.MISC)
                    .sized(0.2f, 0.2f)
                    .clientTrackingRange(128)
                    .build("grenade")
    );

    public static final DeferredHolder<EntityType<?>, EntityType<NoteEntity>> NOTE = register(
            "note",
            () -> EntityType.Builder.of(NoteEntity::new, MobCategory.MISC)
                    .sized(0.45f, 0.45f)
                    .clientTrackingRange(128)
                    .build("note")
    );

    private ModEntities() {
    }

    private static <T extends Entity> DeferredHolder<EntityType<?>, EntityType<T>> register(String name, Supplier<EntityType<T>> supplier) {
        DeferredHolder<EntityType<?>, EntityType<T>> holder = ENTITIES.register(name, supplier);
        ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath("wathe", name), AppleTrainMod.id(name));
        ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath("trainmurdermystery", name), AppleTrainMod.id(name));
        return holder;
    }

    public static void register(IEventBus modEventBus) {
        ENTITIES.register(modEventBus);
        modEventBus.addListener(ModEntities::onEntityAttributeCreation);
    }

    private static void onEntityAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(PLAYER_BODY.get(), PlayerBodyEntity.createAttributes().build());
    }
}
