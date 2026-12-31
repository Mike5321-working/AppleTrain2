package com.mike5321.appletrain.state;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.player.PlayerShopState;
import com.mike5321.appletrain.state.player.PlayerSkinState;
import com.mike5321.appletrain.state.player.PlayerVarsState;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.GameTimeState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.RoundEndState;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Registers all NeoForge Data AttachmentTypes replacing Wathe's 14 world/player CCA components
 * plus the native {@link PlayerSkinState} attachment (replaces DataSync weapon skins).
 */
public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AppleTrainMod.MOD_ID);

    // Persisted on the level, intentionally absent from the broadcast WorldStateKind list.
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<JourneyState>> JOURNEY =
            ATTACHMENT_TYPES.register("journey", () -> AttachmentType.serializable(JourneyState::new).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<GameState>> GAME_STATE =
            ATTACHMENT_TYPES.register("game", () -> AttachmentType.serializable(holder -> new GameState(requireLevel(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<TrainState>> TRAIN_STATE =
            ATTACHMENT_TYPES.register("train", () -> AttachmentType.serializable(holder -> new TrainState(requireLevel(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<MapVariablesState>> MAP_VARIABLES =
            ATTACHMENT_TYPES.register("map_variables", () -> AttachmentType.serializable(holder -> new MapVariablesState(requireLevel(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<BlackoutState>> BLACKOUT_STATE =
            ATTACHMENT_TYPES.register("blackout", () -> AttachmentType.serializable(holder -> new BlackoutState(requireLevel(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<GameTimeState>> GAME_TIME =
            ATTACHMENT_TYPES.register("game_time", () -> AttachmentType.serializable(holder -> new GameTimeState(requireLevel(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<AutoStartState>> AUTO_START =
            ATTACHMENT_TYPES.register("auto_start", () -> AttachmentType.serializable(holder -> new AutoStartState(requireLevel(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<RoundEndState>> ROUND_END =
            ATTACHMENT_TYPES.register("round_end", () -> AttachmentType.serializable(holder -> new RoundEndState(requireLevel(holder))).build());

    // ---- 6 Gameplay Player-level Attachments (NEVER_COPY on death) ----
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerMoodState>> PLAYER_MOOD =
            ATTACHMENT_TYPES.register("player_mood", () -> AttachmentType.serializable(holder -> new PlayerMoodState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerShopState>> PLAYER_SHOP =
            ATTACHMENT_TYPES.register("player_shop", () -> AttachmentType.serializable(holder -> new PlayerShopState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerPoisonState>> PLAYER_POISON =
            ATTACHMENT_TYPES.register("player_poison", () -> AttachmentType.serializable(holder -> new PlayerPoisonState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerPsychoState>> PLAYER_PSYCHO =
            ATTACHMENT_TYPES.register("player_psycho", () -> AttachmentType.serializable(holder -> new PlayerPsychoState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerNoteState>> PLAYER_NOTE =
            ATTACHMENT_TYPES.register("player_note", () -> AttachmentType.serializable(holder -> new PlayerNoteState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerVarsState>> PLAYER_VARS =
            ATTACHMENT_TYPES.register("player_vars", () -> AttachmentType.serializable(holder -> new PlayerVarsState(requirePlayer(holder))).build());

    // ---- 1 Persistent Cosmetic Player-level Attachment (copyOnDeath enabled) ----
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerSkinState>> PLAYER_SKIN =
            ATTACHMENT_TYPES.register("player_skin", () -> AttachmentType.serializable(holder -> new PlayerSkinState(requirePlayer(holder)))
                    .copyOnDeath()
                    .build());

    private ModAttachments() {
    }

    public static void register(IEventBus modEventBus) {
        ATTACHMENT_TYPES.register(modEventBus);
    }

    private static Level requireLevel(IAttachmentHolder holder) {
        if (holder instanceof Level level) {
            return level;
        }
        throw new IllegalArgumentException("World attachment requires a Level holder, got: " + holder);
    }

    private static Player requirePlayer(IAttachmentHolder holder) {
        if (holder instanceof Player player) {
            return player;
        }
        throw new IllegalArgumentException("Player attachment requires a Player holder, got: " + holder);
    }
}
