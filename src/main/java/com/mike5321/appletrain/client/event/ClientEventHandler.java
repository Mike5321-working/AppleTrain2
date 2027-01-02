package com.mike5321.appletrain.client.event;

import com.mike5321.appletrain.client.gui.StoryScreen;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.cold.ColdClientController;
import com.mike5321.appletrain.client.downed.DownedClientController;
import com.mike5321.appletrain.client.downed.DownedOverlayRenderer;
import com.mike5321.appletrain.client.downed.DownedWorldEffects;
import com.mike5321.appletrain.client.gui.ColdRenderer;
import com.mike5321.appletrain.client.gui.CrosshairRenderer;
import com.mike5321.appletrain.client.gui.LobbyPlayersRenderer;
import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.gui.TimeRenderer;
import com.mike5321.appletrain.client.screen.AppleTrainTitleScreen;
import com.mike5321.appletrain.client.screen.LimitedInventoryScreen;
import com.mike5321.appletrain.client.screen.NoteScreen;
import com.mike5321.appletrain.client.screen.PassengerScreen;
import com.mike5321.appletrain.client.screen.PlayerCommissionScreen;
import com.mike5321.appletrain.client.screen.PlayerInteractionScreen;
import com.mike5321.appletrain.client.screen.PlayerTradeScreen;
import com.mike5321.appletrain.client.screen.PlayerViewScreen;
import com.mike5321.appletrain.client.screen.TitleMusicController;
import com.mike5321.appletrain.client.screen.TrainJoin;
import com.mike5321.appletrain.client.stamina.StaminaClientController;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.trunk.TrunkScreen;
import com.mike5321.appletrain.client.util.BackgroundAmbienceManager;
import com.mike5321.appletrain.client.util.ClientOptionLocker;
import com.mike5321.appletrain.client.util.EasingUtil;
import com.mike5321.appletrain.client.util.ModItemTooltips;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.item.AttackUseItem;
import com.mike5321.appletrain.network.AttackUsePayload;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.util.PoisonUtils;
import com.mojang.blaze3d.shaders.FogShape;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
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
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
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
    private static final ResourceLocation LAYER_SLEEP_OVERLAY = AppleTrainMod.id("sleep_overlay");
    private static final ResourceLocation LAYER_STAMINA_POSTFX = AppleTrainMod.id("stamina_postfx");
    private static final ResourceLocation LAYER_SHOVE_POSTFX = AppleTrainMod.id("shove_postfx");
    private static final ResourceLocation LAYER_COLD = AppleTrainMod.id("cold");
    private static final ResourceLocation LAYER_DOWNED_POSTFX = AppleTrainMod.id("downed_postfx");
    private static final ResourceLocation LAYER_CROSSHAIR = AppleTrainMod.id("crosshair");
    private static final ResourceLocation LAYER_MAIN_HUD = AppleTrainMod.id("main_hud");
    private static final ResourceLocation LAYER_DOWNED_HUD = AppleTrainMod.id("downed_hud");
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
        NeoForge.EVENT_BUS.addListener(PlayerInteractionInput::onKey);
        NeoForge.EVENT_BUS.addListener(PlayerInteractionInput::onMouseButton);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onItemTooltip);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onComputeFovModifier);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onRenderFog);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onComputeCameraAngles);
        TrunkScreen.register();
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onRenderNameTag);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(PassengerScreen::zoom);
        NeoForge.EVENT_BUS.addListener(PlayerInteractionScreen::zoom);
        NeoForge.EVENT_BUS.addListener(PlayerTradeScreen::zoom);
        NeoForge.EVENT_BUS.addListener(PlayerCommissionScreen::zoom);
        NeoForge.EVENT_BUS.addListener(PlayerViewScreen::zoom);
        NeoForge.EVENT_BUS.addListener(TrainJoin::onOpening);
        NeoForge.EVENT_BUS.addListener(TrainJoin::onRender);
        NeoForge.EVENT_BUS.addListener(TitleMusicController::onPlaySound);
        NeoForge.EVENT_BUS.addListener(ClientEventHandler::onRenderGuiLayerPre);
        NeoForge.EVENT_BUS.addListener(DownedWorldEffects::onRenderLevelStage);
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        // Sleep overlay below HUD elements (replaces InGameHudMixin.renderMiscOverlays)
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER_SLEEP_OVERLAY, ClientEventHandler::renderSleepOverlay);
        // Low-stamina vertigo / dizziness screen vignette & arterial pulse below crosshair & HUD
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER_STAMINA_POSTFX, StaminaClientController::renderPostFx);
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER_SHOVE_POSTFX, com.mike5321.appletrain.client.shove.ShoveClientController::renderPostFx);
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER_COLD, ColdRenderer::render);
        // Victim 1P near-death screen effects below crosshair & HUD
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER_DOWNED_POSTFX, DownedOverlayRenderer::renderPostFx);
        // Custom dynamic crosshair replacing vanilla crosshair for survival/adventure players
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, LAYER_CROSSHAIR, ClientEventHandler::renderCustomCrosshair);
        // Main AppleTrain HUD suite above the hotbar
        event.registerAbove(VanillaGuiLayers.HOTBAR, LAYER_MAIN_HUD, ClientEventHandler::renderMainHud);
        // Downed bleedout bar, circular rescue ring, dragger banner & bystander prompt above HUD
        event.registerAbove(LAYER_MAIN_HUD, LAYER_DOWNED_HUD, DownedOverlayRenderer::renderHud);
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
        if (client.screen instanceof PassengerScreen || client.screen instanceof PlayerInteractionScreen
                || client.screen instanceof PlayerTradeScreen || client.screen instanceof PlayerCommissionScreen
                || client.screen instanceof PlayerViewScreen
                || client.options.hideGui || !ClientStateCache.isPlayerAliveAndInSurvival()) {
            return;
        }
        LocalPlayer player = client.player;
        if (player != null) {
            PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
            if (downed.isDowned() || downed.isRescuingSomeone()) {
                return;
            }
            CrosshairRenderer.renderCrosshair(client, player, guiGraphics, deltaTracker);
        }
    }

    private static void renderMainHud(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (client.options.hideGui) {
            return;
        }
        PlayerInteractionInput.renderHoldPreview(guiGraphics, deltaTracker);
        com.mike5321.appletrain.client.gift.ClientGiftState.renderHud(guiGraphics);
        com.mike5321.appletrain.client.view.ClientViewState.renderHud(guiGraphics);
        TrainState trainState = ClientStateCache.getTrainState();
        LocalPlayer player = client.player;
        if (trainState == null || !trainState.hasHud() || player == null) {
            return;
        }
        Font font = client.font;
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        RoleNameRenderer.renderHud(font, player, guiGraphics, deltaTracker);
        TimeRenderer.renderHud(font, player, guiGraphics, partialTick);
        StoryScreen.hud(guiGraphics);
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
        if (ClientStateCache.isLocalPlayerDowned()
                && (VanillaGuiLayers.CROSSHAIR.equals(layer)
                || VanillaGuiLayers.HOTBAR.equals(layer)
                || SURVIVAL_HIDDEN_LAYERS.contains(layer))) {
            event.setCanceled(true);
            return;
        }
        if (VanillaGuiLayers.HOTBAR.equals(layer) && PassengerInventory.active(ClientStateCache.getLocalPlayer())) {
            event.setCanceled(true);
            PassengerScreen.hotbar(event.getGuiGraphics());
            return;
        }
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()
                && (VanillaGuiLayers.CHAT.equals(layer)
                || VanillaGuiLayers.DEBUG_OVERLAY.equals(layer)
                || VanillaGuiLayers.TAB_LIST.equals(layer))) {
            event.setCanceled(true);
        }
    }

    private static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && !minecraft.isPaused()) {
            ClientStateCache.tickWorldStates(minecraft.level);
            DownedClientController.tick(minecraft);
            DownedWorldEffects.tick(minecraft.level);
            StaminaClientController.tick(minecraft);
            ColdClientController.tick(minecraft.player);
            ColdRenderer.tick(minecraft.player);
            com.mike5321.appletrain.client.weapon.WeaponAnimationController.tick(minecraft.level);
            if (minecraft.player != null) {
                TimeRenderer.tick();
            }
        }
        PlayerInteractionInput.tick(minecraft);
        ClientStateCache.HAND_PARTICLE_MANAGER.tick();
        ClientOptionLocker.tick(minecraft);
        BackgroundAmbienceManager.tick(minecraft);
        TitleMusicController.tick(minecraft);
    }

    private static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        PlayerInteractionInput.reset();
        ClientStateCache.clear();
        DownedClientController.clear();
        DownedWorldEffects.clear();
        StaminaClientController.clear();
        ColdClientController.clear();
        ColdRenderer.clear();
        com.mike5321.appletrain.client.weapon.WeaponAnimationController.clear();
        RoleNameRenderer.reset();
        TimeRenderer.reset();
    }

    private static void onEntityJoinLevel(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof Player player) {
            if (player instanceof LocalPlayer) TrunkScreen.clear();
            ClientStateCache.flushPendingPlayerStates(player);
        }
    }

    private static void onInteractionKeyTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        if (ClientStateCache.isLocalPlayerDowned()) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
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
                GameState game = ClientStateCache.getGameState();
                if (game == null || game.getFade() <= 0) {
                    minecraft.setScreen(PassengerInventory.active(minecraft.player)
                            ? (purse ? PassengerScreen.openWallet(minecraft.player) : PassengerScreen.openStory(minecraft.player, false))
                            : new StoryScreen(purse));
                }
                minecraft.options.keyUse.setDown(false);
                event.setSwingHand(false);
                event.setCanceled(true);
                return;
            }
        }
        if (event.isUseItem() && minecraft.level != null && minecraft.hitResult instanceof BlockHitResult hit
                && (minecraft.level.getBlockState(hit.getBlockPos()).is(ModBlocks.TELEPHONE.get())
                || minecraft.level.getBlockState(hit.getBlockPos()).is(ModBlocks.ROOM_TRUNK.get()))) {
            // Require a fresh click to reopen a trunk or hang up the phone.
            minecraft.options.keyUse.setDown(false);
        }
        if (!event.isAttack()) {
            return;
        }
        if (minecraft.player != null && minecraft.player.getMainHandItem().getItem() instanceof AttackUseItem attackUseItem) {
            attackUseItem.triggerAttackUseClient(minecraft.player);
            PacketDistributor.sendToServer(AttackUsePayload.INSTANCE);
            minecraft.options.keyAttack.setDown(false);
            event.setSwingHand(false);
            event.setCanceled(true);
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
        if (player instanceof LocalPlayer local) {
            float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
            mult *= DownedClientController.computeFovMultiplier(local);
            mult *= StaminaClientController.computeFovMultiplier();
            mult *= com.mike5321.appletrain.client.shove.ShoveClientController.computeFovMultiplier(local, partialTick);
            mult *= ColdClientController.computeFovMultiplier(local, partialTick);
            mult *= com.mike5321.appletrain.client.weapon.WeaponAnimationController.computeFovMultiplier(local, partialTick);
        }
        if (mult != 1f) {
            event.setNewFovModifier(event.getNewFovModifier() * mult);
        }
    }

    private static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        ClientLevel level = ClientStateCache.getClientLevel();
        if (level != null && ClientStateCache.isTrainMoving() && (level.dayTime() % 24000L == 18000L)) {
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
        LocalPlayer player = ClientStateCache.getLocalPlayer();
        ClientLevel level = ClientStateCache.getClientLevel();
        if (player == null || level == null) {
            return;
        }
        float partialTick = (float) event.getPartialTick();

        // 1. V8 Downed / Drag / Rescue / Rising / Weakness + Low-Stamina Vertigo + Shove + Cold + Weapon Recoil/Thrust
        if (Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            float yawOff = DownedClientController.computeCameraYawOffsetDegrees(player, partialTick)
                    + StaminaClientController.computeCameraYawOffsetDegrees(partialTick)
                    + com.mike5321.appletrain.client.shove.ShoveClientController.computeCameraYawOffsetDegrees(player, partialTick)
                    + ColdClientController.computeCameraYawOffsetDegrees(player, partialTick)
                    + com.mike5321.appletrain.client.weapon.WeaponAnimationController.computeCameraYawOffsetDegrees(player, partialTick);
            float roll = DownedClientController.computeCameraRollDegrees(player, partialTick)
                    + StaminaClientController.computeCameraRollDegrees(partialTick)
                    + com.mike5321.appletrain.client.shove.ShoveClientController.computeCameraRollDegrees(player, partialTick)
                    + ColdClientController.computeCameraRollDegrees(player, partialTick)
                    + com.mike5321.appletrain.client.weapon.WeaponAnimationController.computeCameraRollDegrees(player, partialTick);
            float pitchOff = DownedClientController.computeCameraPitchOffsetDegrees(player, partialTick)
                    + StaminaClientController.computeCameraPitchOffsetDegrees(partialTick)
                    + com.mike5321.appletrain.client.shove.ShoveClientController.computeCameraPitchOffsetDegrees(player, partialTick)
                    + ColdClientController.computeCameraPitchOffsetDegrees(player, partialTick)
                    + com.mike5321.appletrain.client.weapon.WeaponAnimationController.computeCameraPitchOffsetDegrees(player, partialTick);
            if (yawOff != 0f) {
                event.setYaw(event.getYaw() + yawOff);
            }
            if (roll != 0f) {
                event.setRoll(event.getRoll() + roll);
            }
            if (pitchOff != 0f) {
                event.setPitch(Mth.clamp(event.getPitch() + pitchOff, -89.0F, 89.0F));
            }
        }

        // 2. Train wind can be disabled independently of the above effects.
        if (ClientConfig.isScreenShakeDisabled()) {
            return;
        }
        if (ClientStateCache.isTrainMoving() && AppleTrainMod.isSkyVisibleAdjacent(player) && AppleTrainMod.isExposedToWind(player)) {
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
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            event.setCanRender(TriState.FALSE);
        }
    }

    private static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        Player player = event.getEntity();
        Input input = event.getInput();
        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        if (downed.isDowned()) {
            input.jumping = false;
            input.shiftKeyDown = false;
            if (!downed.canCrawl()) {
                input.forwardImpulse = 0.0F;
                input.leftImpulse = 0.0F;
            }
            return;
        }
        if (downed.isRising()) {
            input.jumping = false;
            input.shiftKeyDown = false;
            input.forwardImpulse = 0.0F;
            input.leftImpulse = 0.0F;
            return;
        }
        if (downed.isDraggingSomeone()) {
            input.jumping = false;
        }
        if (player.hasData(ModAttachments.PLAYER_SHOVE) && player.getData(ModAttachments.PLAYER_SHOVE).isSliding()) {
            // Brief stumble dampening during the 6-tick shove slide prevents jumping over railings or fighting the push
            input.jumping = false;
            input.forwardImpulse *= 0.15F;
            input.leftImpulse *= 0.15F;
        }
        if (player.isUsingItem() && !player.isPassenger()) {
            // Compensate for LocalPlayer.aiStep()'s 0.2F slowdown multiplier while eating/drinking/charging knife
            input.leftImpulse *= 5.0F;
            input.forwardImpulse *= 5.0F;
        }
    }

    private static void onScreenOpening(ScreenEvent.Opening event) {
        // Leave demo controls and other mods' custom title screens intact.
        if (event.getNewScreen().getClass() == TitleScreen.class && !Minecraft.getInstance().isDemo()) {
            event.setNewScreen(new AppleTrainTitleScreen());
            return;
        }
        LocalPlayer player = ClientStateCache.getLocalPlayer();
        if (player != null && ClientStateCache.isLocalPlayerDowned()) {
            if (event.getNewScreen() instanceof InventoryScreen
                    || event.getNewScreen() instanceof CreativeModeInventoryScreen
                    || event.getNewScreen() instanceof PassengerScreen
                    || event.getNewScreen() instanceof PlayerInteractionScreen
                    || event.getNewScreen() instanceof PlayerTradeScreen
                    || event.getNewScreen() instanceof PlayerCommissionScreen
                    || event.getNewScreen() instanceof PlayerViewScreen
                    || event.getNewScreen() instanceof LimitedInventoryScreen
                    || event.getNewScreen() instanceof AbstractContainerScreen<?>
                    || event.getNewScreen() instanceof NoteScreen) {
                event.setCanceled(true);
                return;
            }
        }
        if (!(event.getNewScreen() instanceof InventoryScreen)
                && !(event.getNewScreen() instanceof CreativeModeInventoryScreen)) {
            return;
        }
        GameState game = ClientStateCache.getGameState();
        if (game != null && game.getFade() > 0) {
            event.setCanceled(true);
            return;
        }
        if (PassengerInventory.active(player)) {
            event.setNewScreen(new PassengerScreen(player));
        } else if (player != null && ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            event.setNewScreen(new LimitedInventoryScreen(player));
        }
    }
}
