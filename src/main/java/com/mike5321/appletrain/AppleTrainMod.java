package com.mike5321.appletrain;

import com.mike5321.appletrain.block.DoorPartBlock;
import com.mike5321.appletrain.command.ModCommands;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.datagen.ModDataGenerators;
import com.mike5321.appletrain.event.GameplayEventHandler;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.gametest.ColdGameTests;
import com.mike5321.appletrain.gametest.Phase3GameplayGameTests;
import com.mike5321.appletrain.network.ModNetwork;
import com.mike5321.appletrain.registry.ModArgumentTypes;
import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModCreativeTabs;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.StateEventHandler;
import com.mike5321.appletrain.util.Scheduler;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

/**
 * Main common entrypoint for AppleTrain (NeoForge 1.21.1 port of Wathe).
 */
@Mod(AppleTrainMod.MOD_ID)
public class AppleTrainMod {
    public static final String MOD_ID = "appletrain";
    public static final Logger LOGGER = LogUtils.getLogger();

    public AppleTrainMod(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);

        // Register Phase 1 DeferredRegisters
        ModDataComponents.register(modEventBus);
        ModSounds.register(modEventBus);
        ModParticles.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModItems.register(modEventBus);
        ModBlockEntities.register(modEventBus);
        ModEntities.register(modEventBus);
        ModCreativeTabs.register(modEventBus);

        // Register Phase 2 State Attachments, Argument Types, Networking, Events, Scheduler & Commands
        ModAttachments.register(modEventBus);
        ModArgumentTypes.register(modEventBus);
        ModNetwork.register(modEventBus);
        StateEventHandler.register(modEventBus);
        GameplayEventHandler.register();
        ModCommands.register();
        com.mike5321.appletrain.scenery.SceneryWorldService.register();
        Scheduler.init();

        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(this::onRegisterGameTests);
        modEventBus.addListener(ModDataGenerators::gatherData);
    }

    private void onRegisterGameTests(final RegisterGameTestsEvent event) {
        event.register(ColdGameTests.class);
        event.register(Phase3GameplayGameTests.class);
        event.register(com.mike5321.appletrain.gametest.Phase5MultiplayerGameTests.class);
        event.register(com.mike5321.appletrain.gametest.Phase6CompatGameTests.class);
        event.register(com.mike5321.appletrain.gametest.ProceduralSceneryGameTests.class);
        event.register(com.mike5321.appletrain.train.ModularTrainGameTests.class);
        if (net.neoforged.neoforge.gametest.GameTestHooks.isGametestServer()) {
            event.register(com.mike5321.appletrain.train.TrainIntegrationGameTests.class);
            event.register(com.mike5321.appletrain.train.YardGameTests.class);
        }
    }

    public static @NotNull ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private void onCommonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            GameConstants.init();
            ModBlocks.initStrippedBranches();
            LOGGER.info("AppleTrain common setup initialized ({} blocks, {} items, {} block entities, {} entities, {} attachments).",
                    ModBlocks.BLOCKS.getEntries().size(),
                    ModItems.ITEMS.getEntries().size(),
                    ModBlockEntities.BLOCK_ENTITIES.getEntries().size(),
                    ModEntities.ENTITIES.getEntries().size(),
                    ModAttachments.ATTACHMENT_TYPES.getEntries().size());
        });
    }

    /**
     * Checks whether any diagonally adjacent horizontal position at the entity's eye level can see the sky,
     * excluding positions inside a DoorPartBlock to match original Wathe behavior.
     */
    public static boolean isSkyVisibleAdjacent(@NotNull Entity entity) {
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        BlockPos eyePos = BlockPos.containing(entity.getEyePosition());
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                mutable.set(eyePos.getX() + x, eyePos.getY(), eyePos.getZ() + z);
                if (entity.level().canSeeSky(mutable)) {
                    return !(entity.level().getBlockState(eyePos).getBlock() instanceof DoorPartBlock);
                }
            }
        }
        return false;
    }

    /**
     * Checks whether the entity is exposed to the oncoming train wind along the -X travel axis.
     */
    public static boolean isExposedToWind(@NotNull Entity entity) {
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        BlockPos eyePos = BlockPos.containing(entity.getEyePosition());
        for (int x = 0; x <= 10; x++) {
            mutable.set(eyePos.getX() - x, eyePos.getY(), eyePos.getZ());
            if (!entity.level().canSeeSky(mutable)) {
                return false;
            }
        }
        return true;
    }
}
