package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Custom item DataComponentTypes for AppleTrain (owner UUID, poisoner UUID, single-use spent flag).
 */
public final class ModDataComponents {
    public static final DeferredRegister.DataComponents DATA_COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, AppleTrainMod.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> OWNER =
            DATA_COMPONENTS.registerComponentType("owner", builder -> builder
                    .persistent(Codec.STRING)
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> POISONER =
            DATA_COMPONENTS.registerComponentType("poisoner", builder -> builder
                    .persistent(Codec.STRING)
                    // Keep the component's wire format, but never transmit the server's kill credit.
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8.map(ignored -> "", ignored -> "")));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> USED =
            DATA_COMPONENTS.registerComponentType("used", builder -> builder
                    .persistent(Codec.BOOL)
                    .networkSynchronized(ByteBufCodecs.BOOL));

    private ModDataComponents() {
    }

    public static void register(IEventBus modEventBus) {
        DATA_COMPONENTS.register(modEventBus);
    }
}
