package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.command.argument.GameModeArgumentType;
import com.mike5321.appletrain.command.argument.MapEffectArgumentType;
import com.mike5321.appletrain.command.argument.TimeOfDayArgumentType;
import com.mike5321.appletrain.command.argument.TrainIdArgumentType;
import net.minecraft.commands.synchronization.ArgumentTypeInfo;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.commands.synchronization.SingletonArgumentInfo;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registers AppleTrain's custom Brigadier command argument types.
 */
public final class ModArgumentTypes {
    public static final DeferredRegister<ArgumentTypeInfo<?, ?>> ARGUMENT_TYPES =
            DeferredRegister.create(Registries.COMMAND_ARGUMENT_TYPE, AppleTrainMod.MOD_ID);

    public static final DeferredHolder<ArgumentTypeInfo<?, ?>, SingletonArgumentInfo<TimeOfDayArgumentType>> TIME_OF_DAY =
            ARGUMENT_TYPES.register("timeofday", () -> ArgumentTypeInfos.registerByClass(
                    TimeOfDayArgumentType.class,
                    SingletonArgumentInfo.contextFree(TimeOfDayArgumentType::timeOfDay)
            ));

    public static final DeferredHolder<ArgumentTypeInfo<?, ?>, SingletonArgumentInfo<GameModeArgumentType>> GAME_MODE =
            ARGUMENT_TYPES.register("gamemode", () -> ArgumentTypeInfos.registerByClass(
                    GameModeArgumentType.class,
                    SingletonArgumentInfo.contextFree(GameModeArgumentType::gameMode)
            ));

    public static final DeferredHolder<ArgumentTypeInfo<?, ?>, SingletonArgumentInfo<MapEffectArgumentType>> MAP_EFFECT =
            ARGUMENT_TYPES.register("mapeffect", () -> ArgumentTypeInfos.registerByClass(
                    MapEffectArgumentType.class,
                    SingletonArgumentInfo.contextFree(MapEffectArgumentType::mapEffect)
            ));

    public static final DeferredHolder<ArgumentTypeInfo<?, ?>, SingletonArgumentInfo<TrainIdArgumentType>> TRAIN_ID =
            ARGUMENT_TYPES.register("train_id", () -> ArgumentTypeInfos.registerByClass(
                    TrainIdArgumentType.class,
                    SingletonArgumentInfo.contextFree(TrainIdArgumentType::trainId)
            ));

    private ModArgumentTypes() {
    }

    public static void register(IEventBus modEventBus) {
        ARGUMENT_TYPES.register(modEventBus);
    }
}
