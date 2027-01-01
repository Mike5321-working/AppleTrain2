package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.journey.DoctorRound;
import com.mike5321.appletrain.journey.PersonalCard;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.compat.VoiceChatCompat;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.game.Boarding;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persisted level game state synced via {@link StateSyncManager}.
 */
public class GameState implements INBTSerializable<CompoundTag> {
    public enum GameStatus {
        INACTIVE,
        STARTING,
        ACTIVE,
        STOPPING
    }

    private final Level level;

    private boolean enableWeights = false;
    private GameMode gameMode = ModGameModes.JOURNEY;
    private boolean restoredLegacyRound;
    private MapEffect mapEffect = ModMapEffects.HARPY_EXPRESS_NIGHT;
    private boolean bound = true;
    private GameStatus gameStatus = GameStatus.INACTIVE;
    private int fade = 0;
    private final Boarding boarding = new Boarding();

    public Boarding boarding() {
        return boarding;
    }

    private final Map<UUID, Role> roles = new HashMap<>();
    private final DoctorRound journey = new DoctorRound();
    private @Nullable PersonalCard privateCard;

    public DoctorRound journey() { return journey; }
    public @Nullable PersonalCard privateCard() { return privateCard; }

    // Server-only seed keeps anonymous poison markers stable across syncs, reconnects and saves.
    private long cohortSeed = UUID.randomUUID().getLeastSignificantBits();

    private @Nullable UUID localPoisonMarker;

    private int ticksUntilNextResetAttempt = -1;
    private int consecutiveResetRetries = 0;

    private float backfireChancePerInnocentKill = ServerConfig.getDefaultBackfireChance();
    private int killerDividend = ServerConfig.getDefaultKillerDividend();
    private int vigilanteDividend = ServerConfig.getDefaultVigilanteDividend();

    public GameState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.GAME);
    }

    public boolean areWeightsEnabled() {
        return this.enableWeights;
    }

    public void setWeightsEnabled(boolean enabled) {
        this.enableWeights = enabled;
        this.sync();
    }

    public boolean isBound() {
        return this.bound;
    }

    public void setBound(boolean bound) {
        this.bound = bound;
        this.sync();
    }

    public int getFade() {
        return this.fade;
    }

    public void setFade(int fade) {
        this.fade = Mth.clamp(fade, 0, GameConstants.FADE_TIME + GameConstants.FADE_PAUSE);
    }

    public GameStatus getGameStatus() {
        return this.gameStatus;
    }

    public void setGameStatus(GameStatus gameStatus) {
        if (gameStatus != GameStatus.STARTING) {
            cancelPendingMapReset();
        }
        if (this.gameStatus == GameStatus.STARTING && gameStatus == GameStatus.INACTIVE) {
            boarding.clear();
        }
        this.gameStatus = gameStatus;
        if (gameStatus == GameStatus.INACTIVE && restoredLegacyRound) {
            this.gameMode = ModGameModes.JOURNEY;
            restoredLegacyRound = false;
        }
        this.sync();
    }

    public boolean isRunning() {
        return this.gameStatus == GameStatus.ACTIVE || this.gameStatus == GameStatus.STOPPING;
    }

    public void addRole(Player player, Role role) {
        this.addRole(player.getUUID(), role);
    }

    public void addRole(UUID player, Role role) {
        this.roles.put(player, role);
    }

    public void resetRole(Role role) {
        this.roles.entrySet().removeIf(entry -> entry.getValue() == role);
    }

    public void setRoles(List<UUID> players, Role role) {
        this.resetRole(role);
        for (UUID player : players) {
            this.addRole(player, role);
        }
    }

    public Map<UUID, Role> getRoles() {
        return this.roles;
    }

    public @Nullable Role getRole(Player player) {
        return this.getRole(player.getUUID());
    }

    public @Nullable Role getRole(UUID uuid) {
        return this.roles.get(uuid);
    }

    public List<UUID> getAllKillerTeamPlayers() {
        List<UUID> result = new ArrayList<>();
        this.roles.forEach((uuid, role) -> {
            if (role.canUseKiller()) {
                result.add(uuid);
            }
        });
        return result;
    }

    public List<UUID> getAllWithRole(Role role) {
        List<UUID> result = new ArrayList<>();
        this.roles.forEach((uuid, playerRole) -> {
            if (playerRole == role) {
                result.add(uuid);
            }
        });
        return result;
    }

    public boolean isRole(@NotNull Player player, Role role) {
        return this.isRole(player.getUUID(), role);
    }

    public boolean isRole(@NotNull UUID uuid, Role role) {
        return this.roles.get(uuid) == role;
    }

    public boolean canUseKillerFeatures(@NotNull Player player) {
        Role role = this.getRole(player);
        return role != null && role.canUseKiller();
    }

    public boolean isInnocent(@NotNull Player player) {
        Role role = this.getRole(player);
        return role != null && role.isInnocent();
    }

    public void clearRoleMap() {
        journey.clear();
        privateCard = null;
        this.cohortSeed = UUID.randomUUID().getLeastSignificantBits();
        this.roles.clear();
    }

    public void queueMapReset() {
        if (gameStatus == GameStatus.STARTING) {
            ticksUntilNextResetAttempt = 10;
            consecutiveResetRetries++;
        }
    }

    public void cancelPendingMapReset() {
        this.ticksUntilNextResetAttempt = -1;
        this.consecutiveResetRetries = 0;
    }

    public boolean isMapResetPending() {
        return this.ticksUntilNextResetAttempt > 0;
    }

    public int getTicksUntilNextResetAttempt() {
        return this.ticksUntilNextResetAttempt;
    }

    public int getConsecutiveResetRetries() {
        return this.consecutiveResetRetries;
    }

    public GameMode getGameMode() {
        if (this.gameMode == null) {
            this.gameMode = ModGameModes.JOURNEY;
        }
        return this.gameMode;
    }

    public void setGameMode(GameMode gameMode) {
        this.gameMode = gameMode != null ? gameMode : ModGameModes.JOURNEY;
        this.sync();
    }

    public MapEffect getMapEffect() {
        if (this.mapEffect == null) {
            this.mapEffect = ModMapEffects.HARPY_EXPRESS_NIGHT;
        }
        return this.mapEffect;
    }

    public void setMapEffect(MapEffect mapEffect) {
        this.mapEffect = mapEffect != null ? mapEffect : ModMapEffects.HARPY_EXPRESS_NIGHT;
        this.sync();
    }

    public float getBackfireChancePerInnocentKill() {
        return this.backfireChancePerInnocentKill;
    }

    public void setBackfireChancePerInnocentKill(float backfireChancePerInnocentKill) {
        this.backfireChancePerInnocentKill = backfireChancePerInnocentKill;
        this.sync();
    }

    public int getKillerDividend() {
        return this.killerDividend;
    }

    public void setKillerDividend(int killerDividend) {
        this.killerDividend = Math.max(1, killerDividend);
        this.sync();
    }

    public int getVigilanteDividend() {
        return this.vigilanteDividend;
    }

    public void setVigilanteDividend(int vigilanteDividend) {
        this.vigilanteDividend = Math.max(1, vigilanteDividend);
        this.sync();
    }

    public void clientTick() {
        this.tickCommon();
        if (this.isRunning()) {
            this.getGameMode().tickClientGameLoop();
        }
    }

    public void serverTick() {
        this.tickCommon();

        if (!(this.level instanceof ServerLevel serverLevel)) {
            return;
        }

        MapVariablesState areas = serverLevel.getData(ModAttachments.MAP_VARIABLES);

        if (serverLevel.getGameTime() % 20 == 0 && !TrainService.occupied(serverLevel) && !TrainGame.selected(serverLevel)) {
            for (ServerPlayer player : serverLevel.players()) {
                boolean nonOpSpectator = player.isSpectator()
                        && serverLevel.getServer().getProfilePermissions(player.getGameProfile()) < 2;
                // A cancelled start must not wipe a waiting player when a custom lobby overlaps the train.
                boolean aliveInPlayArea = player.isAlive() && player.gameMode.getGameModeForPlayer() == GameType.ADVENTURE
                        && areas.getPlayArea().contains(player.position()) && !areas.getReadyArea().contains(player.position());
                if (gameStatus == GameStatus.INACTIVE && (nonOpSpectator || aliveInPlayArea)) {
                    GameplayHooks.resetPlayer(player);
                }
            }
        }
        if (serverLevel.getServer().overworld().equals(serverLevel)) {
            TrainRun run = TrainService.active(serverLevel);
            TrainState trainState = serverLevel.getData(ModAttachments.TRAIN_STATE);

            if (this.isRunning() && trainState.getSpeed() > 0) {
                for (ServerPlayer player : serverLevel.players()) {
                    if (run != null && !run.participant(player.getUUID())) continue;
                    if (!GameplayHooks.isPlayerAliveAndSurvival(player) && this.isBound()) {
                        GameplayHooks.limitPlayerToBox(player, areas.getPlayArea());
                    }
                }
            }

            if (this.isRunning()) {
                for (ServerPlayer player : serverLevel.players()) {
                    if (run != null && !run.participant(player.getUUID())) {
                        TrainGame.spectateIfNeeded(player, run);
                        continue;
                    }
                    if (GameplayHooks.isPlayerAliveAndSurvival(player)) {
                        if (player.getY() < areas.getPlayArea().minY) {
                            Player lastAttacker = player.getLastHurtByMob() instanceof Player killerPlayer ? killerPlayer : null;
                            GameplayHooks.killPlayer(player, false, lastAttacker, GameConstants.DeathReasons.FELL_OUT_OF_TRAIN);
                        }

                        if (this.getRole(player) == null) {
                            player.setGameMode(GameType.SPECTATOR);
                            VoiceChatCompat.addPlayer(player.getUUID());
                            com.mike5321.appletrain.item.HostBookItem.clearForLobby(player);
                            player.getData(ModAttachments.PLAYER_POISON).reset();
                            player.getData(ModAttachments.PLAYER_VARS).reset();
                            player.getData(ModAttachments.PLAYER_NOTE).reset();
                            player.getData(ModAttachments.PLAYER_DOWNED).reset();
                        }
                    }
                }

                this.getGameMode().tickServerGameLoop(serverLevel, this);
            }
        }

        if (serverLevel.getGameTime() % 20 == 0) {
            this.sync();
        }
    }

    private void tickCommon() {
        if (this.gameMode == null) {
            this.gameMode = ModGameModes.JOURNEY;
        }
        if (this.mapEffect == null) {
            this.mapEffect = ModMapEffects.HARPY_EXPRESS_NIGHT;
        }

        if (this.gameStatus == GameStatus.STARTING && gameMode != ModGameModes.BAIYU && boarding.ticks() > 0) {
            boarding.tick();
            if (this.level instanceof ServerLevel server && boarding.ticks() % 20 == 0) {
                boarding.invite(GameFunctions.getReadyPlayerList(server));
            }
            return;
        }

        if (this.gameStatus == GameStatus.STARTING || this.gameStatus == GameStatus.STOPPING) {
            this.setFade(this.fade + 1);
            if (this.fade >= GameConstants.FADE_TIME + GameConstants.FADE_PAUSE) {
                if (this.level instanceof ServerLevel serverLevel) {
                    if (this.gameStatus == GameStatus.STARTING) {
                        if (!isMapResetPending() || --ticksUntilNextResetAttempt == 0) {
                            GameplayHooks.initializeGame(serverLevel);
                        }
                    } else if (this.gameStatus == GameStatus.STOPPING) {
                        GameplayHooks.finalizeGame(serverLevel);
                    }
                }
            }
        } else if (this.gameStatus == GameStatus.ACTIVE || this.gameStatus == GameStatus.INACTIVE) {
            this.setFade(this.fade - 1);
        }

        if (this.isRunning()) {
            getGameMode().tickCommonGameLoop();
        }
    }

    /** Stable within one round and across saves. Never send the poisoner's UUID in a block-entity update. */
    public UUID poisonMarkerFor(String owner) {
        return UUID.nameUUIDFromBytes((cohortSeed + "/team").getBytes(StandardCharsets.UTF_8));
    }

    public UUID poisonMarker(String owner) {
        return poisonMarkerFor(owner);
    }

    public boolean matchesPoisonMarker(@Nullable UUID marker) {
        return marker != null && marker.equals(this.localPoisonMarker);
    }

    public boolean visiblePoison(@Nullable String marker) {
        return this.localPoisonMarker != null && this.localPoisonMarker.toString().equals(marker);
    }

    private CompoundTag writeSharedFields(GameMode mode) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("EnableWeights", this.enableWeights);
        tag.putBoolean("Bound", this.bound);

        tag.putString("GameMode", mode.identifier.toString());
        tag.putString("MapEffect", this.mapEffect != null ? this.mapEffect.identifier.toString() : ModMapEffects.HARPY_EXPRESS_NIGHT_ID.toString());
        tag.putString("GameStatus", this.gameStatus.name());

        tag.putInt("BoardingTicks", boarding.ticks());
        tag.putInt("Fade", this.fade);

        tag.putFloat("BackfireChancePerInnocentKill", this.backfireChancePerInnocentKill);

        tag.putInt("KillerDividend", this.killerDividend);
        tag.putInt("VigilanteDividend", this.vigilanteDividend);

        return tag;
    }

    /**
     * A null viewer gets only public fields. Never send the persistence tag over the network.
     */
    public CompoundTag writeSyncTag(@Nullable ServerPlayer viewer) {
        CompoundTag tag = writeSharedFields(getGameMode());
        if (viewer == null || !isRunning()) {
            return tag;
        }
        UUID id = viewer.getUUID();
        Role role = getRole(id);
        if (viewer.isSpectator() || viewer.isCreative()) {
            if (role == null && ServerConfig.SPEC.isLoaded() && ServerConfig.REFEREE_KILLER_NAMES.get()
                    && viewer.hasPermissions(2)) {
                tag.put(ModRoles.KILLER.identifier().toString(), nbtFromUuidList(getAllKillerTeamPlayers()));
            }
            return tag;
        }
        writeRoleView(tag, id, role);
        return tag;
    }

    /** Only the viewer's role and permitted allies go on the wire. */
    public CompoundTag writeSyncTagForUuid(@Nullable UUID viewer) {
        CompoundTag tag = writeSharedFields(getGameMode());
        if (viewer == null) {
            return tag;
        }
        writeRoleView(tag, viewer, getRole(viewer));
        return tag;
    }

    private void writeRoleView(CompoundTag tag, UUID id, @Nullable Role role) {
        if (role == ModRoles.TRAVELER) {
            PersonalCard card = journey.card(id);
            if (card != null) tag.put("PersonalCard", card.save());
            boarding.writePrivate(tag, id);
        }
        if (role == null) {
            return;
        }
        if (role.canUseKiller()) {
            tag.putUUID("PoisonMarker", poisonMarkerFor(id.toString()));
        }
        if (role == ModRoles.KILLER) {
            tag.put(role.identifier().toString(), nbtFromUuidList(getAllWithRole(role)));
        } else {
            tag.put(role.identifier().toString(), nbtFromUuidList(List.of(id)));
        }
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = writeSharedFields(getGameMode());
        tag.putLong("CohortSeed", this.cohortSeed);
        if (isRunning()) boarding.saveDeliveries(tag);
        if (!journey.people().isEmpty()) tag.put("DoctorRound", journey.save());
        for (Role role : ModRoles.ROLES) {
            tag.put(role.identifier().toString(), nbtFromUuidList(this.getAllWithRole(role)));
        }

        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        journey.load(tag.getCompound("DoctorRound"));
        if (level.isClientSide) boarding.readPrivate(tag);
        else boarding.loadDeliveries(tag);
        privateCard = tag.contains("PersonalCard", Tag.TAG_COMPOUND)
                ? PersonalCard.load(tag.getCompound("PersonalCard")) : null;
        if (tag.contains("RoundSeed", Tag.TAG_LONG)) {
            this.cohortSeed = tag.getLong("RoundSeed");
        }
        if (tag.contains("EnableWeights")) {
            this.enableWeights = tag.getBoolean("EnableWeights");
        }
        if (tag.contains("Bound")) {
            this.bound = tag.getBoolean("Bound");
        }

        if (tag.contains("GameMode", Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("GameMode"));
            GameMode parsed = ModGameModes.fromId(id);
            if (ModGameModes.MURDER_ID.equals(id) && ("ACTIVE".equals(tag.getString("GameStatus"))
                    || "STOPPING".equals(tag.getString("GameStatus")))) parsed = ModGameModes.MURDER;
            this.gameMode = parsed != null ? parsed : ModGameModes.JOURNEY;
            restoredLegacyRound = parsed == ModGameModes.MURDER;
        }
        if (tag.contains("MapEffect", Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("MapEffect"));
            MapEffect parsed = ModMapEffects.fromId(id);
            this.mapEffect = parsed != null ? parsed : ModMapEffects.HARPY_EXPRESS_NIGHT;
        }
        if (tag.contains("GameStatus", Tag.TAG_STRING)) {
            try {
                this.gameStatus = GameStatus.valueOf(tag.getString("GameStatus"));
            } catch (IllegalArgumentException ignored) {
                this.gameStatus = GameStatus.INACTIVE;
            }
        }

        // A server restart cannot restore private selections. Return an interrupted lobby to ready.
        if (this.level.isClientSide) {
            boarding.syncClock(tag.getInt("BoardingTicks"));
        } else if (this.gameStatus == GameStatus.STARTING && tag.getInt("BoardingTicks") > 0) {
            this.gameStatus = GameStatus.INACTIVE;
            boarding.clear();
        }
        this.fade = tag.getInt("Fade");

        if (tag.contains("BackfireChancePerInnocentKill")) {
            this.backfireChancePerInnocentKill = tag.getFloat("BackfireChancePerInnocentKill");
        }
        if (tag.contains("KillerDividend")) {
            this.killerDividend = Math.max(1, tag.getInt("KillerDividend"));
        }
        if (tag.contains("VigilanteDividend")) {
            this.vigilanteDividend = Math.max(1, tag.getInt("VigilanteDividend"));
        }

        this.localPoisonMarker = tag.hasUUID("PoisonMarker") ? tag.getUUID("PoisonMarker") : null;
        if (tag.contains("CohortSeed", Tag.TAG_LONG)) {
            this.cohortSeed = tag.getLong("CohortSeed");
        }
        this.roles.clear();
        for (Role role : ModRoles.ROLES) {
            String key = role.identifier().toString();
            if (tag.contains(key, Tag.TAG_LIST)) {
                this.setRoles(uuidListFromNbt(tag, key), role);
            }
        }
    }

    private static List<UUID> uuidListFromNbt(CompoundTag tag, String listName) {
        List<UUID> result = new ArrayList<>();
        for (Tag element : tag.getList(listName, Tag.TAG_INT_ARRAY)) {
            result.add(NbtUtils.loadUUID(element));
        }
        return result;
    }

    private static ListTag nbtFromUuidList(List<UUID> list) {
        ListTag result = new ListTag();
        for (UUID uuid : list) {
            result.add(NbtUtils.createUUID(uuid));
        }
        return result;
    }
}
