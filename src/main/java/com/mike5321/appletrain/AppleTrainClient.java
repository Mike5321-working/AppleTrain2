package com.mike5321.appletrain;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.BackgroundAmbienceManager;
import com.mike5321.appletrain.client.util.ClientOptionLocker;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.item.AttackUseItem;
import com.mike5321.appletrain.network.AttackUsePayload;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredBlock;

import java.util.List;

/**
 * Client-only entrypoint for AppleTrain.
 * Registers the native NeoForge config screen, block render layers, client state/network handlers, and ticking.
 */
@Mod(value = AppleTrainMod.MOD_ID, dist = Dist.CLIENT)
public class AppleTrainClient {
    public AppleTrainClient(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        ClientStateCache.installClientHandlers();

        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::onConfigLoading);
        modEventBus.addListener(this::onConfigReloading);

        NeoForge.EVENT_BUS.addListener(this::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(this::onClientLoggingOut);
        NeoForge.EVENT_BUS.addListener(this::onInteractionKeyTriggered);
    }

    private void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            configureOptionLocks();
            registerBlockRenderLayers();
            AppleTrainMod.LOGGER.info("AppleTrain client setup initialized.");
        });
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

    private void onClientTickPost(final ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && !minecraft.isPaused()) {
            ClientStateCache.tickWorldStates(minecraft.level);
        }
        ClientOptionLocker.tick(minecraft);
        BackgroundAmbienceManager.tick(minecraft);
    }

    private void onClientLoggingOut(final ClientPlayerNetworkEvent.LoggingOut event) {
        ClientStateCache.clear();
    }

    private void onInteractionKeyTriggered(final InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.getMainHandItem().getItem() instanceof AttackUseItem attackUseItem) {
            attackUseItem.triggerAttackUseClient(minecraft.player);
            PacketDistributor.sendToServer(AttackUsePayload.INSTANCE);
            minecraft.options.keyAttack.setDown(false);
            event.setSwingHand(false);
            event.setCanceled(true);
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
        if (minecraft != null && minecraft.options != null) {
            ClientOptionLocker.applyOrRestoreImmediately(minecraft);
        }
    }
}
