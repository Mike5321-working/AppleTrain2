package com.mike5321.appletrain.client.state;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.event.CanSeePoisonEvent;
import com.mike5321.appletrain.client.particle.HandParticle;
import com.mike5321.appletrain.client.render.HandParticleManager;
import com.mike5321.appletrain.client.render.MatrixParticleManager;
import com.mike5321.appletrain.client.render.ModRenderTypes;
import com.mike5321.appletrain.client.screen.LuggageScreen;
import com.mike5321.appletrain.client.screen.TelephoneScreen;
import com.mike5321.appletrain.client.trunk.TrunkScreen;
import com.mike5321.appletrain.network.TrunkView;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.item.RevolverItem;
import com.mike5321.appletrain.network.ClientNetworkHooks;
import com.mike5321.appletrain.network.GunShootPayload;
import com.mike5321.appletrain.network.LuggagePayload;
import com.mike5321.appletrain.network.OpenTelephonePayload;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.player.PlayerVarsState;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.GameTimeState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.util.ClientHooks;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Null-safe client state mirror, S2C payload receiver, and client VFX/HUD state store.
 */
public final class ClientStateCache {
    public static final ResourceLocation GUNSHOT_TEXTURE = AppleTrainMod.id("textures/particle/gunshot.png");

    public static final HandParticleManager HAND_PARTICLE_MANAGER = new HandParticleManager();
    public static final Map<UUID, PlayerInfo> PLAYER_ENTRIES_CACHE = new ConcurrentHashMap<>();
    private static final int MAX_PENDING_PLAYER_STATES = 64;
    private static final Map<Integer, Map<PlayerStateKind, CompoundTag>> PENDING_PLAYER_STATES = new ConcurrentHashMap<>();

    public static final KeyMapping REVIVE_KEY = new KeyMapping(
            "key." + AppleTrainMod.MOD_ID + ".revive",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F,
            "category." + AppleTrainMod.MOD_ID + ".keybinds"
    );

    public static final KeyMapping DRAG_KEY = new KeyMapping(
            "key." + AppleTrainMod.MOD_ID + ".drag",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "category." + AppleTrainMod.MOD_ID + ".keybinds"
    );

    public static final KeyMapping CONSOLE_KEY = new KeyMapping(
            "key." + AppleTrainMod.MOD_ID + ".console",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "category." + AppleTrainMod.MOD_ID + ".keybinds"
    );

    public static CompoundTag story = new CompoundTag();
    // G opens the card unless the player is interacting with a downed passenger.
    public static final KeyMapping STORY_KEY = DRAG_KEY;

    private static float masterSoundLevel = 1.0f;
    private static boolean prevGameRunning = false;

    private static volatile boolean enforceGameplayRestrictions = true;

    private static volatile Runnable openNoteScreenCallback = () -> {};

    private static @Nullable LuggagePayload pendingLuggage;
    private static int pendingLuggageTicks;

    private ClientStateCache() {
    }

    public static void setOpenNoteScreenCallback(@NotNull Runnable openNoteScreen) {
        openNoteScreenCallback = openNoteScreen;
    }

    public static void clear() {
        story = new CompoundTag();
        com.mike5321.appletrain.client.gift.ClientGiftState.clear();
        com.mike5321.appletrain.client.view.ClientViewState.clear();
        TrunkScreen.clear();
        pendingLuggage = null;
        pendingLuggageTicks = 0;
        com.mike5321.appletrain.client.scenery.SceneryClientManager.clear();
        PLAYER_ENTRIES_CACHE.clear();
        PENDING_PLAYER_STATES.clear();
        HAND_PARTICLE_MANAGER.clear();
        MatrixParticleManager.clear();
        com.mike5321.appletrain.client.weapon.WeaponAnimationController.clear();
        prevGameRunning = false;
        enforceGameplayRestrictions = true;

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.options != null && mc.getSoundManager() != null) {
            float configuredMaster = mc.options.getSoundSourceVolume(SoundSource.MASTER);
            masterSoundLevel = configuredMaster;
            mc.getSoundManager().updateSourceVolume(SoundSource.MASTER, configuredMaster);
        }
    }

    public static boolean isEnforceGameplayRestrictions() {
        return enforceGameplayRestrictions;
    }

    public static boolean shouldEnforceRestrictionsForLocalPlayer() {
        Minecraft client = Minecraft.getInstance();
        return GameFunctions.shouldRestrictGameplay(enforceGameplayRestrictions, client.player,
                client.gameMode != null ? client.gameMode.getPlayerMode() : null);
    }

    public static @Nullable ClientLevel getClientLevel() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.level : null;
    }

    public static @Nullable LocalPlayer getLocalPlayer() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.player : null;
    }

    public static @Nullable GameState getGameState() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.GAME_STATE) : null;
    }

    public static @Nullable TrainState getTrainState() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.TRAIN_STATE) : null;
    }

    public static @Nullable MapVariablesState getMapVariables() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.MAP_VARIABLES) : null;
    }

    public static @Nullable BlackoutState getBlackoutState() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.BLACKOUT_STATE) : null;
    }

    public static @Nullable GameTimeState getGameTime() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.GAME_TIME) : null;
    }

    public static @Nullable AutoStartState getAutoStart() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.AUTO_START) : null;
    }

    public static @Nullable PlayerPoisonState getLocalPoison() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_POISON) : null;
    }

    public static @Nullable PlayerNoteState getLocalNote() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_NOTE) : null;
    }

    public static @Nullable PlayerVarsState getLocalVars() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_VARS) : null;
    }

    public static @Nullable com.mike5321.appletrain.state.player.PlayerDownedState getLocalDowned() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_DOWNED) : null;
    }

    public static boolean isLocalPlayerDowned() {
        var d = getLocalDowned();
        return d != null && d.isDowned();
    }

    public static float getTrainSpeed() {
        TrainState train = getTrainState();
        return train != null ? train.getSpeed() : 0f;
    }

    public static boolean isTrainMoving() {
        TrainState train = getTrainState();
        return train != null && train.hasLocalEffects() && train.getSpeed() > 0 && (train.view() == null
                || getLocalPlayer() != null && train.view().nearby(getLocalPlayer().position(), 20));
    }

    public static boolean isPlayerAliveAndInSurvival() {
        LocalPlayer player = getLocalPlayer();
        return player != null && GameFunctions.isPlayerAliveAndSurvival(player)
                && com.mike5321.appletrain.train.TrainService.inRound(player);
    }

    public static boolean isPlayerSpectatingOrCreative() {
        return GameFunctions.isPlayerSpectatingOrCreative(getLocalPlayer());
    }

    public static boolean shouldDisableHudAndDebug() {
        return shouldEnforceRestrictionsForLocalPlayer();
    }

    public static void tickWorldStates(@NotNull ClientLevel level) {
        GameState gameState = level.getData(ModAttachments.GAME_STATE);
        TrainState trainState = level.getData(ModAttachments.TRAIN_STATE);

        gameState.clientTick();
        trainState.clientTick();
        level.getData(ModAttachments.BLACKOUT_STATE).clientTick();
        level.getData(ModAttachments.GAME_TIME).tick();
        if (!trainState.modular()) level.getData(ModAttachments.AUTO_START).tick();

        Minecraft minecraft = Minecraft.getInstance();
        ClientPacketListener connection = minecraft.getConnection();
        if (connection != null) {
            for (AbstractClientPlayer player : level.players()) {
                PlayerInfo info = connection.getPlayerInfo(player.getUUID());
                if (info != null) {
                    PLAYER_ENTRIES_CACHE.put(player.getUUID(), info);
                }
            }
        }

        LocalPlayer localPlayer = minecraft.player;
        if (pendingLuggage != null && localPlayer != null
                && !(minecraft.screen instanceof ReceivingLevelScreen)) {
            GameState.GameStatus expected = pendingLuggage.ending()
                    ? GameState.GameStatus.INACTIVE : GameState.GameStatus.STARTING;
            if (gameState.getGameStatus() == expected) {
                minecraft.setScreen(new LuggageScreen(gameState, pendingLuggage));
                pendingLuggage = null;
                pendingLuggageTicks = 0;
            } else if ((!pendingLuggage.ending() && gameState.isRunning()) || ++pendingLuggageTicks > 40) {
                pendingLuggage = null;
                pendingLuggageTicks = 0;
            }
        }
        if (!prevGameRunning && gameState.isRunning() && localPlayer != null && gameState.getFade() > 0
                && !localPlayer.getMainHandItem().is(com.mike5321.appletrain.registry.ModItems.HOST_BOOK.get())) {
            localPlayer.getInventory().selected = PassengerInventory.active(localPlayer) ? 0 : 8;
        }
        prevGameRunning = gameState.isRunning();

        // Fade master audio with game start / stop fade
        if (gameState.getFade() > 0) {
            float volume = Mth.clampedMap(gameState.getFade(), 0f, GameConstants.FADE_TIME, masterSoundLevel, 0f);
            minecraft.getSoundManager().updateSourceVolume(SoundSource.MASTER, volume);
        } else {
            minecraft.getSoundManager().updateSourceVolume(SoundSource.MASTER, masterSoundLevel);
            masterSoundLevel = minecraft.options.getSoundSourceVolume(SoundSource.MASTER);
        }

        // Spawn blizzard snowflake particles around player when train is moving and snowing
        if (isTrainMoving() && trainState.isSnowing() && localPlayer != null) {
            RandomSource random = localPlayer.getRandom();
            Vec3 playerVel = localPlayer.getDeltaMovement();
            for (int i = 0; i < 200; i++) {
                double px = localPlayer.getX() - 20.0 + random.nextFloat() + playerVel.x;
                double py = localPlayer.getY() + (random.nextFloat() * 2f - 1f) * 10.0 + playerVel.y;
                double pz = localPlayer.getZ() + (random.nextFloat() * 2f - 1f) * 10.0 + playerVel.z;
                if (level.canSeeSky(BlockPos.containing(px, py, pz))) {
                    level.addParticle(ModParticles.SNOWFLAKE.get(), px, py, pz, 2.0 + playerVel.x, playerVel.y, playerVel.z);
                }
            }
        }
    }

    /**
     * Applies any buffered S2C player state packets that arrived slightly before the remote player entity joined the client level.
     */
    public static void flushPendingPlayerStates(@NotNull Player player) {
        Map<PlayerStateKind, CompoundTag> pending = PENDING_PLAYER_STATES.remove(player.getId());
        if (pending == null || pending.isEmpty()) {
            return;
        }
        var provider = player.level().registryAccess();
        pending.forEach((kind, data) -> applyPlayerState(player, kind, data, provider));
    }

    private static void applyPlayerState(
            @NotNull Player player,
            @NotNull PlayerStateKind kind,
            @NotNull CompoundTag data,
            @NotNull net.minecraft.core.HolderLookup.Provider provider
    ) {
        switch (kind) {
            case POISON -> player.getData(ModAttachments.PLAYER_POISON).deserializeNBT(provider, data);
            case NOTE -> player.getData(ModAttachments.PLAYER_NOTE).deserializeNBT(provider, data);
            case PLAYER_VARS -> player.getData(ModAttachments.PLAYER_VARS).deserializeNBT(provider, data);
            case STORY -> { if (player == Minecraft.getInstance().player) story = data.copy(); }
            case DOWNED -> player.getData(ModAttachments.PLAYER_DOWNED).deserializeNBT(provider, data);
        }
    }

    public static void installClientHandlers() {
        ClientNetworkHooks.setHandler(new NetworkHandler());
        ClientHooks.setHandler(new ClientInteractionHandler());
    }

    private static final class NetworkHandler implements ClientNetworkHooks.Handler {
        @Override public void onHostReport(CompoundTag data) {
            if (Minecraft.getInstance().screen instanceof com.mike5321.appletrain.client.gui.HostScreen screen)
                screen.update(data);
        }

        @Override
        public void onSyncWorldState(@NotNull WorldStateKind kind, @NotNull CompoundTag data) {
            ClientLevel level = getClientLevel();
            if (level == null) {
                return;
            }
            var provider = level.registryAccess();
            switch (kind) {
                case GAME -> {
                    GameState game = level.getData(ModAttachments.GAME_STATE);
                    game.deserializeNBT(provider, data);
                    if (game.getGameMode() != ModGameModes.BAIYU && !story.isEmpty()) story = new CompoundTag();
                }
                case TRAIN -> level.getData(ModAttachments.TRAIN_STATE).deserializeNBT(provider, data);
                case MAP_VARIABLES -> level.getData(ModAttachments.MAP_VARIABLES).deserializeNBT(provider, data);
                case BLACKOUT -> level.getData(ModAttachments.BLACKOUT_STATE).readSyncTag(data);
                case GAME_TIME -> level.getData(ModAttachments.GAME_TIME).deserializeNBT(provider, data);
                case AUTO_START -> level.getData(ModAttachments.AUTO_START).deserializeNBT(provider, data);
            }
        }

        @Override
        public void onSyncPlayerState(int entityId, @NotNull PlayerStateKind kind, @NotNull CompoundTag data) {
            ClientLevel level = getClientLevel();
            if (level == null) {
                return;
            }
            Entity entity = level.getEntity(entityId);
            if (!(entity instanceof Player player)) {
                if (PENDING_PLAYER_STATES.size() >= MAX_PENDING_PLAYER_STATES) {
                    PENDING_PLAYER_STATES.clear();
                }
                PENDING_PLAYER_STATES
                        .computeIfAbsent(entityId, ignored -> new ConcurrentHashMap<>())
                        .put(kind, data.copy());
                return;
            }
            applyPlayerState(player, kind, data, level.registryAccess());
        }

        @Override
        public void onSyncServerConfig(boolean enforceRestrictions) {
            enforceGameplayRestrictions = enforceRestrictions;
        }

        @Override
        public void onShootMuzzle(@NotNull String shooterId) {
            Minecraft client = Minecraft.getInstance();
            if (client.level == null || client.player == null) {
                return;
            }
            UUID uuid;
            try {
                uuid = UUID.fromString(shooterId);
            } catch (IllegalArgumentException ignored) {
                return;
            }
            Player shooter = client.level.getPlayerByUUID(uuid);
            if (shooter == null) {
                return;
            }
            com.mike5321.appletrain.client.weapon.WeaponAnimationController.onShootMuzzle(shooter);
            if (shooter.getUUID().equals(client.player.getUUID())
                    && client.options.getCameraType() == CameraType.FIRST_PERSON) {
                return;
            }
            Vec3 muzzlePos = MatrixParticleManager.getMuzzlePosForPlayer(shooter);
            if (muzzlePos != null) {
                client.level.addParticle(ModParticles.GUNSHOT.get(), muzzlePos.x, muzzlePos.y, muzzlePos.z, 0.0, 0.0, 0.0);
            }
        }

        @Override
        public void onPoisonOverlay(@NotNull String translationKey) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.gui != null) {
                mc.gui.setOverlayMessage(Component.translatable(translationKey), false);
            }
        }

        @Override
        public void trunk(TrunkView payload) {
            TrunkScreen.receive(payload);
        }

        @Override
        public void openTelephone(OpenTelephonePayload payload) {
            Minecraft.getInstance().setScreen(new TelephoneScreen(payload));
        }

        @Override
        public void onLuggage(LuggagePayload payload) {
            pendingLuggage = payload;
            pendingLuggageTicks = 0;
        }

        @Override
        public void onShoveEvent(@NotNull com.mike5321.appletrain.network.ShoveEventS2CPayload payload) {
            com.mike5321.appletrain.client.shove.ShoveClientController.onShoveEvent(payload);
        }

        @Override
        public void onGiftSync(@NotNull com.mike5321.appletrain.network.GiftSyncS2CPayload payload) {
            com.mike5321.appletrain.client.gift.ClientGiftState.onSync(payload);
        }

        @Override
        public void onViewSync(@NotNull com.mike5321.appletrain.network.ViewSyncS2CPayload payload) {
            com.mike5321.appletrain.client.view.ClientViewState.onSync(payload);
        }
    }

    private static final class ClientInteractionHandler implements ClientHooks.Handler {
        @Override
        public void onBeveragePlateClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable UUID marker) {
            if (marker != null) {
                showPoisonParticle(level, pos, 0.0, marker);
            }
        }

        @Override
        public void onTrimmedBedClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, boolean hasScorpion, @Nullable UUID marker) {
            if (hasScorpion) {
                showPoisonParticle(level, pos, 0.5, marker);
            }
        }

        private void showPoisonParticle(Level level, BlockPos pos, double height, @Nullable UUID marker) {
            LocalPlayer player = getLocalPlayer();
            if (player == null || Mth.nextInt(level.getRandom(), 0, 20) < 17) {
                return;
            }
            boolean visible = (marker != null && level.getData(ModAttachments.GAME_STATE).matchesPoisonMarker(marker))
                    || CanSeePoisonEvent.check(player);
            if (visible) {
                level.addParticle(ModParticles.POISON.get(), pos.getX() + 0.5, pos.getY() + height,
                        pos.getZ() + 0.5, 0.0, 0.05, 0.0);
            }
        }

        @Override
        public void openNoteScreen(@NotNull Player player) {
            openNoteScreenCallback.run();
        }

        @Override
        public void onPistolShootClient(@NotNull Player player, @NotNull ItemStack stack, ClientHooks.GunKind kind, int targetEntityId) {
            PacketDistributor.sendToServer(new GunShootPayload(targetEntityId));
            boolean used = stack.getOrDefault(ModDataComponents.USED.get(), false);
            com.mike5321.appletrain.client.weapon.WeaponAnimationController.triggerLocalGunShot(player, kind, used);
            if (used) {
                return;
            }
            Vec3 flashOffset = kind == ClientHooks.GunKind.DERRINGER
                    ? new Vec3(0.1f, 0.2f, -0.2f)
                    : RevolverItem.DEFAULT_FLASH_OFFSET;
            HandParticle handParticle = new HandParticle()
                    .setTexture(GUNSHOT_TEXTURE)
                    .setPos((float) flashOffset.x(), (float) flashOffset.y(), (float) flashOffset.z())
                    .setMaxAge(3)
                    .setSize(0.5f)
                    .setVelocity(0f, 0f, 0f)
                    .setLight(15, 15)
                    .setAlpha(1f, 0.1f)
                    .setYRot(player.getRandom().nextFloat() * 360f)
                    .setRenderType(ModRenderTypes::additive);
            HAND_PARTICLE_MANAGER.spawn(handParticle);
        }
    }
}
