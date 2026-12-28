package com.mike5321.appletrain.client.state;

import com.mike5321.appletrain.network.ClientNetworkHooks;
import com.mike5321.appletrain.network.GunShootPayload;
import com.mike5321.appletrain.network.KnifeStabPayload;
import com.mike5321.appletrain.registry.ModItemTags;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Null-safe client state mirror and S2C payload receiver.
 * Prevents join-frame and dimension-switch NPEs that occurred with raw static fields in WatheClient,
 * and caches synced weapon skins & server config values across render distances.
 */
public final class ClientStateCache {
    private static final Map<UUID, Map<String, String>> PLAYER_SKINS_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean enforceGameplayRestrictions = true;
    private static volatile boolean allowFreeWeaponSkins = true;

    private ClientStateCache() {
    }

    public static void clear() {
        PLAYER_SKINS_CACHE.clear();
        enforceGameplayRestrictions = true;
        allowFreeWeaponSkins = true;
    }

    public static boolean isEnforceGameplayRestrictions() {
        return enforceGameplayRestrictions;
    }

    public static boolean isAllowFreeWeaponSkins() {
        return allowFreeWeaponSkins;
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

    public static boolean isTrainMoving() {
        TrainState train = getTrainState();
        return train != null && train.getSpeed() > 0;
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
        level.getData(ModAttachments.GAME_STATE).clientTick();
        level.getData(ModAttachments.TRAIN_STATE).clientTick();
        level.getData(ModAttachments.BLACKOUT_STATE).clientTick();
        level.getData(ModAttachments.GAME_TIME).tick();
        level.getData(ModAttachments.AUTO_START).tick();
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
                return;
            }
            var provider = level.registryAccess();
            switch (kind) {
                case MOOD -> player.getData(ModAttachments.PLAYER_MOOD).readSyncTag(data);
                case SHOP -> player.getData(ModAttachments.PLAYER_SHOP).deserializeNBT(provider, data);
                case POISON -> player.getData(ModAttachments.PLAYER_POISON).deserializeNBT(provider, data);
                case PSYCHO -> player.getData(ModAttachments.PLAYER_PSYCHO).deserializeNBT(provider, data);
                case NOTE -> player.getData(ModAttachments.PLAYER_NOTE).deserializeNBT(provider, data);
                case PLAYER_VARS -> player.getData(ModAttachments.PLAYER_VARS).deserializeNBT(provider, data);
            }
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

        // Phase 4 HUD/VFX handlers (ShootMuzzleS2CPayload, TaskCompletePayload, AnnounceWelcomePayload, AnnounceEndingPayload)
        // will override/extend these hooks when RoundTextRenderer, MoodRenderer, and MatrixParticleManager are ported.
    }

    private static final class ClientInteractionHandler implements ClientHooks.Handler {
        @Override
        public void onPistolShootClient(@NotNull Player player, @NotNull ItemStack stack, ClientHooks.GunKind kind, int targetEntityId) {
            PacketDistributor.sendToServer(new GunShootPayload(targetEntityId));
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
    }
}
