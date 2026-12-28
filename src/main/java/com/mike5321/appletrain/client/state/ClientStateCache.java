package com.mike5321.appletrain.client.state;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.event.CanSeePoisonEvent;
import com.mike5321.appletrain.client.particle.HandParticle;
import com.mike5321.appletrain.client.render.HandParticleManager;
import com.mike5321.appletrain.client.render.MatrixParticleManager;
import com.mike5321.appletrain.client.render.ModRenderTypes;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.item.RevolverItem;
import com.mike5321.appletrain.network.ClientNetworkHooks;
import com.mike5321.appletrain.network.GunShootPayload;
import com.mike5321.appletrain.network.KnifeStabPayload;
import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.player.PlayerShopState;
import com.mike5321.appletrain.state.player.PlayerVarsState;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.SetWeaponSkinPayload;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.GameTimeState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.RoundEndState;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.util.ClientHooks;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Null-safe client state mirror, S2C payload receiver, and client VFX/HUD state store.
 * Prevents join-frame and dimension-switch NPEs that occurred with raw static fields in WatheClient,
 * and caches synced weapon skins, player skin infos, and server config values across render distances.
 */
public final class ClientStateCache {
    public static final ResourceLocation GUNSHOT_TEXTURE = AppleTrainMod.id("textures/particle/gunshot.png");

    public static final HandParticleManager HAND_PARTICLE_MANAGER = new HandParticleManager();
    public static final List<UUID> SECRET_MURDER_FAKE_COHORTS = new ArrayList<>();
    public static final Map<UUID, PlayerInfo> PLAYER_ENTRIES_CACHE = new ConcurrentHashMap<>();
    private static final int MAX_PENDING_PLAYER_STATES = 64;
    private static final Map<Integer, Map<PlayerStateKind, CompoundTag>> PENDING_PLAYER_STATES = new ConcurrentHashMap<>();

    public static final KeyMapping INSTINCT_KEY = new KeyMapping(
            "key." + AppleTrainMod.MOD_ID + ".instinct",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_ALT,
            "category." + AppleTrainMod.MOD_ID + ".keybinds"
    );

    public static float prevInstinctLightLevel = -0.04f;
    public static float instinctLightLevel = -0.04f;

    private static float masterSoundLevel = 1.0f;
    private static boolean prevGameRunning = false;
    private static boolean secretMurderCohortsInitialized = false;

    private static final Map<UUID, Map<String, String>> PLAYER_SKINS_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean enforceGameplayRestrictions = true;
    private static volatile boolean allowFreeWeaponSkins = true;

    private static volatile Runnable onTaskCompleteCallback = () -> {};
    private static volatile WelcomeCallback onWelcomeCallback = (role, killers, targets) -> {};
    private static volatile Runnable onEndingCallback = () -> {};
    private static volatile Runnable openNoteScreenCallback = () -> {};

    @FunctionalInterface
    public interface WelcomeCallback {
        void onWelcome(int roleIndex, int killers, int targets);
    }

    private ClientStateCache() {
    }

    public static void setUiCallbacks(
            @NotNull Runnable taskComplete,
            @NotNull WelcomeCallback welcome,
            @NotNull Runnable ending,
            @NotNull Runnable openNoteScreen
    ) {
        onTaskCompleteCallback = taskComplete;
        onWelcomeCallback = welcome;
        onEndingCallback = ending;
        openNoteScreenCallback = openNoteScreen;
    }

    public static void clear() {
        PLAYER_SKINS_CACHE.clear();
        PLAYER_ENTRIES_CACHE.clear();
        PENDING_PLAYER_STATES.clear();
        SECRET_MURDER_FAKE_COHORTS.clear();
        secretMurderCohortsInitialized = false;
        HAND_PARTICLE_MANAGER.clear();
        MatrixParticleManager.clear();
        prevInstinctLightLevel = -0.04f;
        instinctLightLevel = -0.04f;
        prevGameRunning = false;
        enforceGameplayRestrictions = true;
        allowFreeWeaponSkins = true;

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

    public static boolean isAllowFreeWeaponSkins() {
        return allowFreeWeaponSkins;
    }

    public static boolean shouldEnforceRestrictionsForLocalPlayer() {
        return enforceGameplayRestrictions && isPlayerAliveAndInSurvival();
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

    public static @Nullable RoundEndState getRoundEnd() {
        ClientLevel level = getClientLevel();
        return level != null ? level.getData(ModAttachments.ROUND_END) : null;
    }

    public static @Nullable PlayerMoodState getLocalMood() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_MOOD) : null;
    }

    public static @Nullable PlayerShopState getLocalShop() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_SHOP) : null;
    }

    public static @Nullable PlayerPoisonState getLocalPoison() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_POISON) : null;
    }

    public static @Nullable PlayerPsychoState getLocalPsycho() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_PSYCHO) : null;
    }

    public static @Nullable PlayerNoteState getLocalNote() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_NOTE) : null;
    }

    public static @Nullable PlayerVarsState getLocalVars() {
        LocalPlayer player = getLocalPlayer();
        return player != null ? player.getData(ModAttachments.PLAYER_VARS) : null;
    }

    public static float getTrainSpeed() {
        TrainState train = getTrainState();
        return train != null ? train.getSpeed() : 0f;
    }

    public static boolean isTrainMoving() {
        TrainState train = getTrainState();
        return train != null && train.getSpeed() > 0;
    }

    public static boolean isPlayerAliveAndInSurvival() {
        return GameFunctions.isPlayerAliveAndSurvival(getLocalPlayer());
    }

    public static boolean isPlayerSpectatingOrCreative() {
        return GameFunctions.isPlayerSpectatingOrCreative(getLocalPlayer());
    }

    public static boolean isKiller() {
        GameState game = getGameState();
        LocalPlayer player = getLocalPlayer();
        return game != null && player != null && game.canUseKillerFeatures(player);
    }

    public static boolean isInstinctEnabled() {
        return INSTINCT_KEY.isDown() && ((isKiller() && isPlayerAliveAndInSurvival()) || isPlayerSpectatingOrCreative());
    }

    public static boolean shouldDisableHudAndDebug() {
        if (!enforceGameplayRestrictions) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        return client == null || (client.player != null && !client.player.isCreative() && !client.player.isSpectator());
    }

    public static int getInstinctHighlight(@Nullable Entity target) {
        if (target == null || !isInstinctEnabled()) {
            return -1;
        }
        if (target instanceof ItemEntity || target instanceof NoteEntity || target instanceof FirecrackerEntity) {
            return 0xDB9D00;
        }
        if (target instanceof Player player) {
            if (GameFunctions.isPlayerSpectatingOrCreative(player)) {
                return -1;
            }
            GameState game = getGameState();
            if (game == null) {
                return -1;
            }
            if (game.isRole(player, ModRoles.SECRET_KILLER)) {
                if (SECRET_MURDER_FAKE_COHORTS.contains(target.getUUID())) {
                    return 0xDD0000;
                } else {
                    return 0x4EDD35;
                }
            }
            if (game.isInnocent(player)) {
                float mood = player.getData(ModAttachments.PLAYER_MOOD).getMood();
                if (mood < GameConstants.DEPRESSIVE_MOOD_THRESHOLD) {
                    return 0x171DC6;
                } else if (mood < GameConstants.MID_MOOD_THRESHOLD) {
                    return 0x1FAFAF;
                } else {
                    return 0x4EDD35;
                }
            } else {
                return 0xDD0000;
            }
        }
        return -1;
    }

    public static @NotNull String getWeaponSkin(@NotNull UUID ownerUuid, @NotNull String itemPath) {
        Map<String, String> map = PLAYER_SKINS_CACHE.get(ownerUuid);
        if (map != null) {
            return map.getOrDefault(itemPath.toLowerCase(Locale.ROOT), "default");
        }
        ClientLevel level = getClientLevel();
        if (level != null) {
            Player player = level.getPlayerByUUID(ownerUuid);
            if (player != null) {
                return player.getData(ModAttachments.PLAYER_SKIN).getSkin(itemPath);
            }
        }
        return "default";
    }

    public static void tickWorldStates(@NotNull ClientLevel level) {
        GameState gameState = level.getData(ModAttachments.GAME_STATE);
        TrainState trainState = level.getData(ModAttachments.TRAIN_STATE);

        gameState.clientTick();
        trainState.clientTick();
        level.getData(ModAttachments.BLACKOUT_STATE).clientTick();
        level.getData(ModAttachments.GAME_TIME).tick();
        level.getData(ModAttachments.AUTO_START).tick();

        // Smooth instinct night-vision light level transition
        prevInstinctLightLevel = instinctLightLevel;
        if (isInstinctEnabled()) {
            instinctLightLevel += 0.1f;
        } else {
            instinctLightLevel -= 0.1f;
        }
        instinctLightLevel = Mth.clamp(instinctLightLevel, -0.04f, 0.5f);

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
        if (!prevGameRunning && gameState.isRunning() && localPlayer != null) {
            boolean isPsycho = localPlayer.getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() > 0;
            if (!isPsycho && gameState.getFade() > 0) {
                localPlayer.getInventory().selected = 8;
            }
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

        // Populate fake killer cohort list once per Secret Murder round from synced SECRET_KILLER roles
        if (gameState.getGameMode() == ModGameModes.SECRET_MURDER && gameState.isRunning() && localPlayer != null) {
            if (!secretMurderCohortsInitialized) {
                List<UUID> secretKillers = gameState.getAllWithRole(ModRoles.SECRET_KILLER);
                if (!secretKillers.isEmpty()) {
                    SECRET_MURDER_FAKE_COHORTS.clear();
                    SECRET_MURDER_FAKE_COHORTS.addAll(computeSecretMurderFakeCohorts(
                            secretKillers,
                            localPlayer.getUUID(),
                            gameState.getKillerDividend(),
                            level.random
                    ));
                    secretMurderCohortsInitialized = true;
                }
            }
        } else if (secretMurderCohortsInitialized || !SECRET_MURDER_FAKE_COHORTS.isEmpty()) {
            SECRET_MURDER_FAKE_COHORTS.clear();
            secretMurderCohortsInitialized = false;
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
     * Selects fake killer cohorts for the local player in Secret Murder mode.
     * Matches the server's total fake killer count {@code max(1, floor(totalSecretKillers / dividend))},
     * yielding {@code fakeKillerCount - 1} distinct other players to highlight as fake teammates.
     */
    public static @NotNull List<UUID> computeSecretMurderFakeCohorts(
            @NotNull List<UUID> secretKillers,
            @NotNull UUID localPlayerId,
            int killerDividend,
            @NotNull RandomSource random
    ) {
        return com.mike5321.appletrain.game.gamemode.SecretMurderGameMode.computeFakeCohorts(
                secretKillers, localPlayerId, killerDividend, random
        );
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
            case MOOD -> player.getData(ModAttachments.PLAYER_MOOD).readSyncTag(data);
            case SHOP -> player.getData(ModAttachments.PLAYER_SHOP).deserializeNBT(provider, data);
            case POISON -> player.getData(ModAttachments.PLAYER_POISON).deserializeNBT(provider, data);
            case PSYCHO -> player.getData(ModAttachments.PLAYER_PSYCHO).deserializeNBT(provider, data);
            case NOTE -> player.getData(ModAttachments.PLAYER_NOTE).deserializeNBT(provider, data);
            case PLAYER_VARS -> player.getData(ModAttachments.PLAYER_VARS).deserializeNBT(provider, data);
        }
    }

    public static void installClientHandlers() {
        ClientNetworkHooks.setHandler(new NetworkHandler());
        ClientHooks.setHandler(new ClientInteractionHandler());
    }

    private static final class NetworkHandler implements ClientNetworkHooks.Handler {
        @Override
        public void onSyncWorldState(@NotNull WorldStateKind kind, @NotNull CompoundTag data) {
            ClientLevel level = getClientLevel();
            if (level == null) {
                return;
            }
            var provider = level.registryAccess();
            switch (kind) {
                case GAME -> level.getData(ModAttachments.GAME_STATE).deserializeNBT(provider, data);
                case TRAIN -> level.getData(ModAttachments.TRAIN_STATE).deserializeNBT(provider, data);
                case MAP_VARIABLES -> level.getData(ModAttachments.MAP_VARIABLES).deserializeNBT(provider, data);
                case BLACKOUT -> level.getData(ModAttachments.BLACKOUT_STATE).readSyncTag(data);
                case GAME_TIME -> level.getData(ModAttachments.GAME_TIME).deserializeNBT(provider, data);
                case AUTO_START -> level.getData(ModAttachments.AUTO_START).deserializeNBT(provider, data);
                case ROUND_END -> level.getData(ModAttachments.ROUND_END).deserializeNBT(provider, data);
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
        public void onSyncPlayerSkins(@NotNull UUID playerId, @NotNull Map<String, String> skins) {
            Map<String, String> copy = new ConcurrentHashMap<>();
            skins.forEach((k, v) -> copy.put(k.toLowerCase(Locale.ROOT), v.toLowerCase(Locale.ROOT)));
            PLAYER_SKINS_CACHE.put(playerId, copy);

            ClientLevel level = getClientLevel();
            if (level != null) {
                Player player = level.getPlayerByUUID(playerId);
                if (player != null) {
                    player.getData(ModAttachments.PLAYER_SKIN).replaceAll(copy);
                }
            }
        }

        @Override
        public void onSyncServerConfig(boolean enforceRestrictions, boolean freeWeaponSkins) {
            enforceGameplayRestrictions = enforceRestrictions;
            allowFreeWeaponSkins = freeWeaponSkins;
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
        public void onGunDrop() {
            LocalPlayer player = getLocalPlayer();
            if (player != null) {
                player.getInventory().clearOrCountMatchingItems(
                        s -> s.is(ModItemTags.GUNS), 1, player.inventoryMenu.getCraftSlots()
                );
            }
        }

        @Override
        public void onTaskComplete() {
            onTaskCompleteCallback.run();
        }

        @Override
        public void onAnnounceWelcome(int roleIndex, int killers, int targets) {
            onWelcomeCallback.onWelcome(roleIndex, killers, targets);
        }

        @Override
        public void onAnnounceEnding() {
            onEndingCallback.run();
        }
    }

    private static final class ClientInteractionHandler implements ClientHooks.Handler {
        @Override
        public void onBeveragePlateClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable String poisoner) {
            LocalPlayer localPlayer = getLocalPlayer();
            if (localPlayer == null || poisoner == null) {
                return;
            }
            if (!isKiller() && !CanSeePoisonEvent.check(localPlayer)) {
                return;
            }
            GameState game = level.getData(ModAttachments.GAME_STATE);
            if (game.getGameMode() == ModGameModes.SECRET_MURDER
                    && !poisoner.equalsIgnoreCase(localPlayer.getStringUUID())) {
                return;
            }
            if (Mth.nextInt(level.getRandom(), 0, 20) < 17) {
                return;
            }
            level.addParticle(
                    ModParticles.POISON.get(),
                    pos.getX() + 0.5,
                    pos.getY(),
                    pos.getZ() + 0.5,
                    0.0, 0.05, 0.0
            );
        }

        @Override
        public void onTrimmedBedClientTick(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, boolean hasScorpion, @Nullable UUID poisoner) {
            LocalPlayer localPlayer = getLocalPlayer();
            if (localPlayer == null || !hasScorpion) {
                return;
            }
            if (!isKiller() && !CanSeePoisonEvent.check(localPlayer)) {
                return;
            }
            if (Mth.nextInt(level.getRandom(), 0, 20) < 17) {
                return;
            }
            GameState game = level.getData(ModAttachments.GAME_STATE);
            if (game.getGameMode() == ModGameModes.SECRET_MURDER
                    && poisoner != null
                    && !poisoner.equals(localPlayer.getUUID())) {
                return;
            }
            level.addParticle(
                    ModParticles.POISON.get(),
                    pos.getX() + 0.5,
                    pos.getY() + 0.5,
                    pos.getZ() + 0.5,
                    0.0, 0.05, 0.0
            );
        }

        @Override
        public void openNoteScreen(@NotNull Player player) {
            openNoteScreenCallback.run();
        }

        @Override
        public void onPistolShootClient(@NotNull Player player, @NotNull ItemStack stack, ClientHooks.GunKind kind, int targetEntityId) {
            PacketDistributor.sendToServer(new GunShootPayload(targetEntityId));
            boolean used = stack.getOrDefault(ModDataComponents.USED.get(), false);
            if (used) {
                return;
            }
            Vec3 flashOffset;
            if (kind == ClientHooks.GunKind.DERRINGER) {
                flashOffset = new Vec3(0.1f, 0.2f, -0.2f);
            } else {
                ModCosmetics.ItemSkinsManager.Skin skin = ModCosmetics.getSkin(ModCosmetics.REVOLVER_SKINS_MANAGER, stack);
                flashOffset = (skin != null && skin.flashOffset != null) ? skin.flashOffset : RevolverItem.DEFAULT_FLASH_OFFSET;
            }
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

        @Override
        public void onKnifeStabClient(@NotNull Player player, @NotNull Entity target) {
            PacketDistributor.sendToServer(new KnifeStabPayload(target.getId()));
        }

        @Override
        public @NotNull String getClientWeaponSkin(@NotNull UUID ownerUuid, @NotNull String itemPath) {
            return ClientStateCache.getWeaponSkin(ownerUuid, itemPath);
        }

        @Override
        public void sendSetWeaponSkin(@NotNull String itemPath, @NotNull String skinName) {
            PacketDistributor.sendToServer(new SetWeaponSkinPayload(itemPath, skinName));
        }

        @Override
        public boolean isAllowFreeWeaponSkins() {
            return ClientStateCache.isAllowFreeWeaponSkins();
        }
    }
}
