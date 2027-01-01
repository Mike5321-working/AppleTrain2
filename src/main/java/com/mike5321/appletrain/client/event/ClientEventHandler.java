package com.mike5321.appletrain.client.event;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.gui.CrosshairRenderer;
import com.mike5321.appletrain.client.gui.LobbyPlayersRenderer;
import com.mike5321.appletrain.client.gui.MoodRenderer;
import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.gui.StoryScreen;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.client.gui.StoreRenderer;
import com.mike5321.appletrain.client.gui.TimeRenderer;
import com.mike5321.appletrain.client.screen.LimitedInventoryScreen;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.BackgroundAmbienceManager;
import com.mike5321.appletrain.client.util.ClientOptionLocker;
import com.mike5321.appletrain.client.util.EasingUtil;
import com.mike5321.appletrain.client.util.ModItemTooltips;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.item.AttackUseItem;
import com.mike5321.appletrain.network.AttackUsePayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.util.PoisonUtils;
import com.mojang.blaze3d.shaders.FogShape;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Set;

/**
 * Native NeoForge client event listeners replacing Wathe's Fabric client mixins
 * (HUD overlays, tooltips, fog, FOV pulse, wind camera shake, nametags, movement input, screen interception).
 */
public final class ClientEventHandler {
    private static final int TOOLTIP_BACKGROUND = 0xFF160902;
    private static final int TOOLTIP_BORDER_START = 0xFFC5A244;
    private static final int TOOLTIP_BORDER_END = 0xFF815A15;

    private static final ResourceLocation LAYER_SLEEP_OVERLAY = AppleTrainMod.id("sleep_overlay");
    private static final ResourceLocation LAYER_CROSSHAIR = AppleTrainMod.id("crosshair");
    private static final ResourceLocation LAYER_MAIN_HUD = AppleTrainMod.id("main_hud");
    private static final ResourceLocation LAYER_GAME_FADE = AppleTrainMod.id("game_fade");

    private static final Set<ResourceLocation> SURVIVAL_HIDDEN_LAYERS = Set.of(
            VanillaGuiLayers.CROSSHAIR,
            VanillaGuiLayers.PLAYER_HEALTH,
            VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.FOOD_LEVEL,
            VanillaGuiLayers.VEHICLE_HEALTH,
            VanillaGuiLayers.AIR_LEVEL,
            VanillaGuiLayers.EXPERIENCE_BAR,
            VanillaGuiLayers.EXPERIENCE_LEVEL
    );

    private static final ImprovedNoise WIND_NOISE = new ImprovedNoise(RandomSource.create());

    private ClientEventHandler() {
    }

    public static void registerGameEvents() {
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onClientLoggingOut);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onInteractionKeyTriggered);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onTooltipColor);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onItemTooltip);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onComputeFovModifier);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onRenderFog);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onComputeCameraAngles);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onRenderNameTag);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onRenderGuiLayerPre);
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        // Sleep overlay below HUD elements (replaces InGameHudMixin.renderMiscOverlays)
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER_SLEEP_OVERLAY, ClientEventHandler::renderSleepOverlay);
        // Custom dynamic crosshair replacing vanilla crosshair for survival/adventure players
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, LAYER_CROSSHAIR, ClientEventHandler::renderCustomCrosshair);
        // Main AppleTrain HUD suite above the hotbar
        event.registerAbove(VanillaGuiLayers.HOTBAR, LAYER_MAIN_HUD, ClientEventHandler::renderMainHud);
        // Full-screen black game start/stop fade on top of every other layer
        event.registerAboveAll(LAYER_GAME_FADE, ClientEventHandler::renderGameFade);
    }

    private static void renderSleepOverlay(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || player.getSleepTimer() <= 0) {
            return;
        }
        client.getProfiler().push("appletrainSleep");
        float f = (float) player.getSleepTimer();
        float g = Math.min(1f, f / 30f);
        if (f > 100f) {
            g = 1f - (f - 100f) / 10f;
        }
        float fadeAlpha = Mth.lerp(Mth.clamp(EasingUtil.SINE_IN.ease(g, 0f, 1f, 1f), 0f, 1f), 0f, 1f);
        int argb = FastColor.ARGB32.colorFromFloat(fadeAlpha, 0.04f, 0f, 0.08f);
        guiGraphics.fill(RenderType.guiOverlay(), 0, 0, guiGraphics.guiWidth(), guiGraphics.guiHeight(), argb);
        client.getProfiler().pop();
    }

    private static void renderCustomCrosshair(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (client.options.hideGui || !ClientStateCache.isPlayerAliveAndInSurvival()) {
            return;
        }
        LocalPlayer player = client.player;
        if (player != null) {
            CrosshairRenderer.renderCrosshair(client, player, guiGraphics, deltaTracker);
        }
    }

    private static void renderMainHud(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (client.options.hideGui) {
            return;
        }
        TrainState trainState = ClientStateCache.getTrainState();
        LocalPlayer player = client.player;
        if (trainState == null || !trainState.hasHud() || player == null) {
            return;
        }
        Font font = client.font;
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        MoodRenderer.renderHud(player, font, guiGraphics, deltaTracker);
        RoleNameRenderer.renderHud(font, player, guiGraphics, deltaTracker);
        StoryScreen.hud(guiGraphics);
        if (client.screen == null) {
            StoreRenderer.renderHud(font, player, guiGraphics, partialTick);
        }
        TimeRenderer.renderHud(font, player, guiGraphics, partialTick);
        LobbyPlayersRenderer.renderHud(font, player, guiGraphics);
    }

    private static void renderGameFade(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        GameState game = ClientStateCache.getGameState();
        if (game == null) {
            return;
        }
        float fadeIn = game.getFade();
        if (fadeIn > 0f) {
            Minecraft client = Minecraft.getInstance();
            client.getProfiler().push("appletrainFade");
            float fadeAlpha = Mth.clamp(fadeIn / GameConstants.FADE_TIME, 0f, 1f);
            int argb = FastColor.ARGB32.colorFromFloat(fadeAlpha, 0f, 0f, 0f);
            guiGraphics.fill(RenderType.guiOverlay(), 0, 0, guiGraphics.guiWidth(), guiGraphics.guiHeight(), argb);
            client.getProfiler().pop();
        }
    }

    private static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        ResourceLocation layer = event.getName();
        if (VanillaGuiLayers.SLEEP_OVERLAY.equals(layer)) {
            event.setCanceled(true);
            return;
        }
        if (ClientStateCache.isPlayerAliveAndInSurvival() && SURVIVAL_HIDDEN_LAYERS.contains(layer)) {
            event.setCanceled(true);
            return;
        }
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()
                && (VanillaGuiLayers.DEBUG_OVERLAY.equals(layer)
                || VanillaGuiLayers.TAB_LIST.equals(layer))) {
            event.setCanceled(true);
        }
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && !minecraft.isPaused()) {
            ClientStateCache.tickWorldStates(minecraft.level);
            if (minecraft.player != null) {
                StoreRenderer.tick();
                TimeRenderer.tick();
            }
        }
        ClientStateCache.HAND_PARTICLE_MANAGER.tick();
        while (ClientStateCache.STORY_KEY.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null && !ClientStateCache.story.isEmpty()) {
                minecraft.setScreen(new StoryScreen());
            }
        }
        ClientOptionLocker.tick(minecraft);
        BackgroundAmbienceManager.tick(minecraft);
    }

    private static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientStateCache.clear();
        MoodRenderer.reset();
        RoleNameRenderer.reset();
        StoreRenderer.reset();
        TimeRenderer.reset();
    }

    private static void onEntityJoinLevel(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof Player player) {
            ClientStateCache.flushPendingPlayerStates(player);
        }
    }

    private static void onInteractionKeyTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (event.isUseItem() && minecraft.player!=null && minecraft.screen==null
                && minecraft.player.getMainHandItem().is(ModItems.HOST_BOOK.get())) {
            minecraft.setScreen(new com.mike5321.appletrain.client.gui.HostScreen());
            minecraft.options.keyUse.setDown(false);
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (event.isUseItem() && minecraft.player!=null && minecraft.screen==null && ClientStateCache.story.contains("wallet")) {
            var stack=minecraft.player.getMainHandItem();
            boolean purse=stack.is(ModItems.STORY_PURSE.get());
            if (purse || stack.is(ModItems.STORY_PROP.get())) {
                minecraft.setScreen(new StoryScreen(purse));
                minecraft.options.keyUse.setDown(false);
                event.setSwingHand(false);
                event.setCanceled(true);
                return;
            }
        }
        if (!event.isAttack()) return;
        if (minecraft.player != null && minecraft.player.getMainHandItem().getItem() instanceof AttackUseItem attackUseItem) {
            attackUseItem.triggerAttackUseClient(minecraft.player);
            PacketDistributor.sendToServer(AttackUsePayload.INSTANCE);
            minecraft.options.keyAttack.setDown(false);
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    private static void onTooltipColor(RenderTooltipEvent.Color event) {
        if (ClientStateCache.isPlayerAliveAndInSurvival()) {
            event.setBackground(TOOLTIP_BACKGROUND);
            event.setBorderStart(TOOLTIP_BORDER_START);
            event.setBorderEnd(TOOLTIP_BORDER_END);
        }
    }

    private static void onItemTooltip(ItemTooltipEvent event) {
        ModItemTooltips.appendTooltips(event.getItemStack(), event.getToolTip());
    }

    private static void onComputeFovModifier(ComputeFovModifierEvent event) {
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        PlayerPoisonState poisonState = player.getData(ModAttachments.PLAYER_POISON);
        float mult = PoisonUtils.getFovMultiplier(1f, poisonState);
        if (mult != 1f) {
            event.setNewFovModifier(event.getNewFovModifier() * mult);
        }
    }

    private static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        ClientLevel level = ClientStateCache.getClientLevel();
        if (level != null && ClientStateCache.isTrainMoving() && (level.getDayTime() % 24000L == 18000L)) {
            event.setRed(6f / 255f);
            event.setGreen(6f / 255f);
            event.setBlue(11f / 255f);
        }
    }

    private static void onRenderFog(ViewportEvent.RenderFog event) {
        TrainState train = ClientStateCache.getTrainState();
        if (train != null && train.isFoggy()) {
            event.setNearPlaneDistance(0f);
            event.setFarPlaneDistance(ClientStateCache.isTrainMoving() ? 130f : 200f);
            event.setFogShape(FogShape.SPHERE);
            event.setCanceled(true);
        }
    }

    private static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!ClientStateCache.isTrainMoving() || ClientConfig.isScreenShakeDisabled()) {
            return;
        }
        LocalPlayer player = ClientStateCache.getLocalPlayer();
        ClientLevel level = ClientStateCache.getClientLevel();
        if (player == null || level == null) {
            return;
        }
        if (AppleTrainMod.isSkyVisibleAdjacent(player) && AppleTrainMod.isExposedToWind(player)) {
            float partialTick = (float) event.getPartialTick();
            float yawOffset = 1.5f * sampleWindNoise(level, partialTick, 10);
            float pitchOffset = 1.5f * sampleWindNoise(level, partialTick, -10);
            event.setYaw(event.getYaw() + yawOffset);
            event.setPitch(event.getPitch() + pitchOffset);
        }
    }

    private static float sampleWindNoise(ClientLevel level, float partialTick, int offset) {
        float intensity = 0.2f;
        float max = intensity * 2f;
        double sampleX = ((level.getGameTime() % 24000L) + partialTick) / intensity;
        float sampled = (float) WIND_NOISE.noise(sampleX, offset, 0.0) * 1.5f;
        return sampled * max;
    }

    private static void onRenderNameTag(RenderNameTagEvent event) {
        if (!(event.getEntity() instanceof Player targetPlayer)) {
            return;
        }
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            event.setCanRender(TriState.FALSE);
            return;
        }
    }

    private static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        Player player = event.getEntity();
        if (player.isUsingItem() && !player.isPassenger()) {
            // Compensate for LocalPlayer.aiStep()'s 0.2F slowdown multiplier while eating/drinking/charging knife
            Input input = event.getInput();
            input.leftImpulse *= 5.0F;
            input.forwardImpulse *= 5.0F;
        }
    }

    private static void onScreenOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof InventoryScreen)
                && !(event.getNewScreen() instanceof CreativeModeInventoryScreen)) {
            return;
        }
        GameState game = ClientStateCache.getGameState();
        if (game != null && game.getFade() > 0) {
            event.setCanceled(true);
            return;
        }
        LocalPlayer player = ClientStateCache.getLocalPlayer();
        if (player != null && ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            event.setNewScreen(new LimitedInventoryScreen(player));
        }
    }
}
