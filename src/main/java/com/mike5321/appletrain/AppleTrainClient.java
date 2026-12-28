package com.mike5321.appletrain;

import com.mike5321.appletrain.client.util.BackgroundAmbienceManager;
import com.mike5321.appletrain.client.util.ClientOptionLocker;
import com.mike5321.appletrain.config.ClientConfig;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client-only entrypoint for AppleTrain.
 * Registers the native NeoForge config screen and hooks client option locking & background ambience ticking.
 */
@Mod(value = AppleTrainMod.MOD_ID, dist = Dist.CLIENT)
public class AppleTrainClient {
    public AppleTrainClient(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::onConfigLoading);
        modEventBus.addListener(this::onConfigReloading);

        NeoForge.EVENT_BUS.addListener(this::onClientTickPost);
    }

    private void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            configureOptionLocks();
            AppleTrainMod.LOGGER.info("AppleTrain client setup initialized.");
        });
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
        ClientOptionLocker.tick(minecraft);
        BackgroundAmbienceManager.tick(minecraft);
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
