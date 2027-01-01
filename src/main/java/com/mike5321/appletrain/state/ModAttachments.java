package com.mike5321.appletrain.state;

import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerPoisonState;
import com.mike5321.appletrain.state.player.PlayerVarsState;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.BlackoutState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.GameTimeState;
import com.mike5321.appletrain.state.world.HeatSources;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.TelephoneExchange;
import com.mike5321.appletrain.state.world.RoomTrunks;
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
 * Registers all NeoForge Data AttachmentTypes for world and player gameplay states.
 */
public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AppleTrainMod.MOD_ID);

    // ---- World-level Attachments (Level) ----
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<HeatSources>> HEAT_SOURCES =
            ATTACHMENT_TYPES.register("heat_sources", () -> AttachmentType.serializable(HeatSources::new).build());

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

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<RoomTrunks>> TRUNKS =
            ATTACHMENT_TYPES.register("trunks", () -> AttachmentType.serializable(holder -> new RoomTrunks(requireLevel(holder))).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<TelephoneExchange>> TELEPHONES =
            ATTACHMENT_TYPES.register("telephones", () -> AttachmentType.serializable(holder -> new TelephoneExchange(requireLevel(holder))).build());

    // ---- 3 Gameplay Player-level Attachments (NEVER_COPY on death) ----
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerPoisonState>> PLAYER_POISON =
            ATTACHMENT_TYPES.register("player_poison", () -> AttachmentType.serializable(holder -> new PlayerPoisonState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerNoteState>> PLAYER_NOTE =
            ATTACHMENT_TYPES.register("player_note", () -> AttachmentType.serializable(holder -> new PlayerNoteState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerVarsState>> PLAYER_VARS =
            ATTACHMENT_TYPES.register("player_vars", () -> AttachmentType.serializable(holder -> new PlayerVarsState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<com.mike5321.appletrain.state.player.PlayerDownedState>> PLAYER_DOWNED =
            ATTACHMENT_TYPES.register("player_downed", () -> AttachmentType.serializable(holder -> new com.mike5321.appletrain.state.player.PlayerDownedState(requirePlayer(holder))).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<com.mike5321.appletrain.state.player.PlayerShoveState>> PLAYER_SHOVE =
            ATTACHMENT_TYPES.register("player_shove", () -> AttachmentType.serializable(holder -> new com.mike5321.appletrain.state.player.PlayerShoveState(requirePlayer(holder))).build());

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
