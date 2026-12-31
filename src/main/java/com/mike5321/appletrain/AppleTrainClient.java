package com.mike5321.appletrain;

import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.client.event.ClientEventHandler;
import com.mike5321.appletrain.client.gui.RoundTextRenderer;
import com.mike5321.appletrain.client.gui.WindowFrost;
import com.mike5321.appletrain.client.model.ModModelLayers;
import com.mike5321.appletrain.client.model.item.WeaponPerspectiveModelLoader;
import com.mike5321.appletrain.client.particle.BlackSmokeParticle;
import com.mike5321.appletrain.client.particle.FlashParticle;
import com.mike5321.appletrain.client.particle.PoisonParticle;
import com.mike5321.appletrain.client.particle.SnowflakeParticle;
import com.mike5321.appletrain.client.render.blockentity.HornBlockEntityRenderer;
import com.mike5321.appletrain.client.trunk.RoomTrunkRenderer;
import com.mike5321.appletrain.client.render.blockentity.PlateBlockEntityRenderer;
import com.mike5321.appletrain.client.render.blockentity.SmallDoorBlockEntityRenderer;
import com.mike5321.appletrain.client.render.blockentity.WheelBlockEntityRenderer;
import com.mike5321.appletrain.client.render.entity.FirecrackerEntityRenderer;
import com.mike5321.appletrain.client.render.entity.NoteEntityRenderer;
import com.mike5321.appletrain.client.render.entity.PlayerBodyEntityRenderer;
import com.mike5321.appletrain.client.screen.NoteScreen;
import com.mike5321.appletrain.client.screen.TitleTrainScene;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.train.TrainClient;
import com.mike5321.appletrain.client.util.BackgroundAmbienceManager;
import com.mike5321.appletrain.client.util.ClientOptionLocker;
import com.mike5321.appletrain.compat.ClientCompatVerifier;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.registries.DeferredBlock;

import java.util.List;

/**
 * Client-only entrypoint for AppleTrain.
 * Registers the native NeoForge config screen, block render layers, keybinds, particles,
 * entity/block-entity renderers, weapon perspective models, GUI layers, ambience, and client events.
 */
@Mod(value = AppleTrainMod.MOD_ID, dist = Dist.CLIENT)
public class AppleTrainClient {
    public AppleTrainClient(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        ClientStateCache.installClientHandlers();
        TrainClient.register(modEventBus);
        ClientStateCache.setUiCallbacks(
                (roleIndex, killers, targets) -> {
                    if (roleIndex >= 0 && roleIndex < RoleAnnouncementTexts.ROLE_ANNOUNCEMENT_TEXTS.size()) {
                        RoundTextRenderer.startWelcome(RoleAnnouncementTexts.ROLE_ANNOUNCEMENT_TEXTS.get(roleIndex), killers, targets);
                    }
                },
                RoundTextRenderer::startEnd,
                () -> Minecraft.getInstance().setScreen(new NoteScreen())
        );

        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::onConfigLoading);
        modEventBus.addListener(this::onConfigReloading);
        modEventBus.addListener(this::onRegisterKeyMappings);
        modEventBus.addListener(this::onRegisterParticleProviders);
        modEventBus.addListener(ModModelLayers::onRegisterLayerDefinitions);
        modEventBus.addListener(this::onRegisterRenderers);
        modEventBus.addListener(WeaponPerspectiveModelLoader::onRegisterAdditional);
        modEventBus.addListener(WeaponPerspectiveModelLoader::onModifyBakingResult);
        modEventBus.addListener(ClientEventHandler::onRegisterGuiLayers);
        modEventBus.addListener(TitleTrainScene::registerShader);
        modEventBus.addListener(WindowFrost::registerShader);

        ClientEventHandler.registerGameEvents();
        ClientCompatVerifier.registerIfEnabled();
        com.mike5321.appletrain.client.scenery.SceneryClientManager.register();
    }

    private void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            configureOptionLocks();
            registerBlockRenderLayers();
            registerBackgroundAmbience();
            AppleTrainMod.LOGGER.info("AppleTrain client setup initialized.");
        });
    }

    private void onRegisterKeyMappings(final RegisterKeyMappingsEvent event) {
        event.register(ClientStateCache.REVIVE_KEY);
        event.register(ClientStateCache.DRAG_KEY);
    }

    private void onRegisterParticleProviders(final RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ModParticles.SNOWFLAKE.get(), SnowflakeParticle.Provider::new);
        event.registerSpriteSet(ModParticles.GUNSHOT.get(), FlashParticle.GunshotProvider::new);
        event.registerSpriteSet(ModParticles.EXPLOSION.get(), FlashParticle.ExplosionProvider::new);
        event.registerSpriteSet(ModParticles.BIG_EXPLOSION.get(), FlashParticle.BigExplosionProvider::new);
        event.registerSpriteSet(ModParticles.POISON.get(), PoisonParticle.Provider::new);
        event.registerSpriteSet(ModParticles.BLACK_SMOKE.get(), BlackSmokeParticle.Provider::new);
        event.registerSpriteSet(ModParticles.DUST_PUFF.get(), com.mike5321.appletrain.client.particle.DownedSoftParticle.DustPuffProvider::new);
        event.registerSpriteSet(ModParticles.COLD_BREATH.get(), com.mike5321.appletrain.client.particle.DownedSoftParticle.DustPuffProvider::new);
        event.registerSpriteSet(ModParticles.DUST_MOTE.get(), com.mike5321.appletrain.client.particle.DownedSoftParticle.DustMoteProvider::new);
        event.registerSpriteSet(ModParticles.HEAL_SPARK.get(), com.mike5321.appletrain.client.particle.DownedSoftParticle.HealSparkProvider::new);
    }

    private void onRegisterRenderers(final EntityRenderersEvent.RegisterRenderers event) {
        // Entity renderers
        event.registerEntityRenderer(ModEntities.SEAT.get(), NoopRenderer::new);
        event.registerEntityRenderer(ModEntities.FIRECRACKER.get(), FirecrackerEntityRenderer::new);
        event.registerEntityRenderer(ModEntities.GRENADE.get(), ThrownItemRenderer::new);
        event.registerEntityRenderer(ModEntities.NOTE.get(), NoteEntityRenderer::new);
        event.registerEntityRenderer(ModEntities.PLAYER_BODY.get(), ctx -> new PlayerBodyEntityRenderer(ctx, false));

        // Block entity renderers
        event.registerBlockEntityRenderer(
                ModBlockEntities.SMALL_GLASS_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/small_glass_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.SMALL_WOOD_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/small_wood_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.ANTHRACITE_STEEL_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/anthracite_steel_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.KHAKI_STEEL_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/khaki_steel_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.MAROON_STEEL_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/maroon_steel_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.MUNTZ_STEEL_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/muntz_steel_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.NAVY_STEEL_DOOR.get(),
                ctx -> new SmallDoorBlockEntityRenderer(AppleTrainMod.id("textures/entity/navy_steel_door.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.WHEEL.get(),
                ctx -> new WheelBlockEntityRenderer(AppleTrainMod.id("textures/entity/wheel.png"), ctx)
        );
        event.registerBlockEntityRenderer(
                ModBlockEntities.RUSTED_WHEEL.get(),
                ctx -> new WheelBlockEntityRenderer(AppleTrainMod.id("textures/entity/rusted_wheel.png"), ctx)
        );
        event.registerBlockEntityRenderer(ModBlockEntities.BEVERAGE_PLATE.get(), PlateBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.HORN.get(), HornBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.ROOM_TRUNK.get(), RoomTrunkRenderer::new);
    }

    private static void registerBackgroundAmbience() {
        BackgroundAmbienceManager.register(
                ModSounds.AMBIENT_TRAIN_INSIDE,
                player -> ClientStateCache.isTrainMoving() && !AppleTrainMod.isSkyVisibleAdjacent(player),
                20
        );
        BackgroundAmbienceManager.register(
                ModSounds.AMBIENT_TRAIN_OUTSIDE,
                player -> ClientStateCache.isTrainMoving() && AppleTrainMod.isSkyVisibleAdjacent(player),
                20
        );
    }

    @SuppressWarnings("deprecation")
    private static void registerBlockRenderLayers() {
        List<DeferredBlock<Block>> cutoutBlocks = List.of(
                ModBlocks.STAINLESS_STEEL_VENT_HATCH,
                ModBlocks.DARK_STEEL_VENT_HATCH,
                ModBlocks.TARNISHED_GOLD_VENT_HATCH,
                ModBlocks.METAL_SHEET_WALKWAY,
                ModBlocks.STAINLESS_STEEL_LADDER,
                ModBlocks.COCKPIT_DOOR,
                ModBlocks.METAL_SHEET_DOOR,
                ModBlocks.GOLDEN_GLASS_PANEL,
                ModBlocks.CULLING_GLASS,
                ModBlocks.STAINLESS_STEEL_WALKWAY,
                ModBlocks.DARK_STEEL_WALKWAY,
                ModBlocks.PANEL_STRIPES,
                ModBlocks.RAIL_BEAM,
                ModBlocks.TRIMMED_RAILING_POST,
                ModBlocks.DIAGONAL_TRIMMED_RAILING,
                ModBlocks.TRIMMED_RAILING,
                ModBlocks.TRIMMED_EBONY_STAIRS,
                ModBlocks.WHITE_LOUNGE_COUCH,
                ModBlocks.WHITE_OTTOMAN,
                ModBlocks.WHITE_TRIMMED_BED,
                ModBlocks.BLUE_LOUNGE_COUCH,
                ModBlocks.GREEN_LOUNGE_COUCH,
                ModBlocks.BAR_STOOL,
                ModBlocks.WALL_LAMP,
                ModBlocks.SMALL_BUTTON,
                ModBlocks.ELEVATOR_BUTTON,
                ModBlocks.STAINLESS_STEEL_SPRINKLER,
                ModBlocks.GOLD_SPRINKLER,
                ModBlocks.GOLD_ORNAMENT,
                ModBlocks.WHEEL,
                ModBlocks.RUSTED_WHEEL,
                ModBlocks.BARRIER_PANEL,
                ModBlocks.FOOD_PLATTER,
                ModBlocks.DRINK_TRAY,
                ModBlocks.LIGHT_BARRIER,
                ModBlocks.HORN
        );
        for (DeferredBlock<Block> block : cutoutBlocks) {
            ItemBlockRenderTypes.setRenderLayer(block.get(), RenderType.cutout());
        }

        List<DeferredBlock<Block>> translucentBlocks = List.of(
                ModBlocks.RHOMBUS_GLASS,
                ModBlocks.PRIVACY_GLASS_PANEL,
                ModBlocks.CULLING_BLACK_HULL,
                ModBlocks.CULLING_WHITE_HULL,
                ModBlocks.HULL_GLASS,
                ModBlocks.RHOMBUS_HULL_GLASS
        );
        for (DeferredBlock<Block> block : translucentBlocks) {
            ItemBlockRenderTypes.setRenderLayer(block.get(), RenderType.translucent());
        }
    }

    private void onConfigLoading(final ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == ClientConfig.SPEC) {
            syncLockedRenderDistance();
        }
    }

    private void onConfigReloading(final ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == ClientConfig.SPEC) {
            syncLockedRenderDistance();
        }
    }

    private static void configureOptionLocks() {
        ClientOptionLocker.lockGamma(0.0);
        ClientOptionLocker.lockRenderDistance(ClientConfig.getLockedRenderDistance());
        ClientOptionLocker.lockShowSubtitles(false);
        ClientOptionLocker.lockAutoJump(false);
        ClientOptionLocker.lockCloudStatus(CloudStatus.OFF);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.MUSIC, 0.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.RECORDS, 0.1);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.WEATHER, 1.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.BLOCKS, 1.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.HOSTILE, 1.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.NEUTRAL, 1.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.PLAYERS, 1.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.AMBIENT, 1.0);
        ClientOptionLocker.lockSoundCategoryVolume(SoundSource.VOICE, 1.0);
    }

    private static void syncLockedRenderDistance() {
        int lockedRenderDistance = ClientConfig.getLockedRenderDistance();
        ClientOptionLocker.lockRenderDistance(lockedRenderDistance);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            Runnable applyTask = () -> {
                if (minecraft.options != null) {
                    ClientOptionLocker.applyOrRestoreImmediately(minecraft);
                }
            };
            if (minecraft.isSameThread()) {
                applyTask.run();
            } else {
                minecraft.execute(applyTask);
            }
        }
    }
}
