package com.mike5321.appletrain.state.saved;

import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Overworld {@link SavedData} replacing Wathe's ScoreboardRoleSelectorComponent.
 * Persists cross-round role history weights and holds operator-forced killer/vigilante queues.
 */
public class RoleWeightSavedData extends SavedData {
    public static final String DATA_NAME = "appletrain_role_weights";

    private static final SavedData.Factory<RoleWeightSavedData> FACTORY = new SavedData.Factory<>(
            RoleWeightSavedData::new,
            RoleWeightSavedData::load
    );

    public final Map<UUID, Integer> killerRounds = new HashMap<>();
    public final Map<UUID, Integer> vigilanteRounds = new HashMap<>();
    public final List<UUID> forcedKillers = new ArrayList<>();
    public final List<UUID> forcedVigilantes = new ArrayList<>();

    public static RoleWeightSavedData get(@NotNull MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static RoleWeightSavedData get(@NotNull ServerLevel level) {
        return get(level.getServer());
    }

    public int reset() {
        this.killerRounds.clear();
        this.vigilanteRounds.clear();
        this.setDirty();
        return 1;
    }

    public void addForcedKiller(@NotNull UUID uuid) {
        if (!this.forcedKillers.contains(uuid)) {
            this.forcedKillers.add(uuid);
        }
    }

    public void addForcedVigilante(@NotNull UUID uuid) {
        if (!this.forcedVigilantes.contains(uuid)) {
            this.forcedVigilantes.add(uuid);
        }
    }

    public void checkWeights(@NotNull CommandSourceStack source) {
        List<ServerPlayer> players = source.getLevel().players();
        if (players.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Role Weights: (no players online)").withStyle(ChatFormatting.GRAY), false);
            return;
        }

        double killerTotal = 0d;
        double vigilanteTotal = 0d;
        for (ServerPlayer player : players) {
            killerTotal += Math.exp(-this.killerRounds.getOrDefault(player.getUUID(), 0) * 4);
            vigilanteTotal += Math.exp(-this.vigilanteRounds.getOrDefault(player.getUUID(), 0) * 4);
        }

        MutableComponent text = Component.literal("Role Weights:").withStyle(ChatFormatting.GRAY);
        for (ServerPlayer player : players) {
            text = text.append("\n").append(player.getDisplayName());
            int kRounds = this.killerRounds.getOrDefault(player.getUUID(), 0);
            double killerWeight = Math.exp(-kRounds * 4);
            double killerPercent = killerTotal > 0 ? (killerWeight / killerTotal * 100.0) : 0.0;

            int vRounds = this.vigilanteRounds.getOrDefault(player.getUUID(), 0);
            double vigilanteWeight = Math.exp(-vRounds * 4);
            double vigilantePercent = vigilanteTotal > 0 ? (vigilanteWeight / vigilanteTotal * 100.0) : 0.0;

            text.append(
                    Component.literal("\n  Killer (").withColor(RoleAnnouncementTexts.KILLER.colour)
                            .append(Component.literal(String.format("%d", kRounds)).withColor(0x808080))
                            .append(Component.literal("): ").withColor(RoleAnnouncementTexts.KILLER.colour))
                            .append(Component.literal(String.format("%.2f%%", killerPercent)).withColor(0x808080))
            );
            text.append(
                    Component.literal("\n  Vigilante (").withColor(RoleAnnouncementTexts.VIGILANTE.colour)
                            .append(Component.literal(String.format("%d", vRounds)).withColor(0x808080))
                            .append(Component.literal("): ").withColor(RoleAnnouncementTexts.VIGILANTE.colour))
                            .append(Component.literal(String.format("%.2f%%", vigilantePercent)).withColor(0x808080))
            );
        }
        MutableComponent finalText = text;
        source.sendSuccess(() -> finalText, false);
    }

    public void setKillerRounds(@NotNull CommandSourceStack source, @NotNull ServerPlayer player, int times) {
        int clamped = Math.max(0, times);
        if (clamped == 0) {
            this.killerRounds.remove(player.getUUID());
        } else {
            this.killerRounds.put(player.getUUID(), clamped);
        }
        this.setDirty();
        source.sendSuccess(() -> Component.literal("Set ").withStyle(ChatFormatting.GRAY)
                .append(player.getDisplayName().copy().withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("'s Killer rounds to ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format("%d", clamped)).withColor(0x808080))
                .append(Component.literal(".").withStyle(ChatFormatting.GRAY)), false);
    }

    public void setVigilanteRounds(@NotNull CommandSourceStack source, @NotNull ServerPlayer player, int times) {
        int clamped = Math.max(0, times);
        if (clamped == 0) {
            this.vigilanteRounds.remove(player.getUUID());
        } else {
            this.vigilanteRounds.put(player.getUUID(), clamped);
        }
        this.setDirty();
        source.sendSuccess(() -> Component.literal("Set ").withStyle(ChatFormatting.GRAY)
                .append(player.getDisplayName().copy().withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("'s Vigilante rounds to ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format("%d", clamped)).withColor(0x808080))
                .append(Component.literal(".").withStyle(ChatFormatting.GRAY)), false);
    }

    public int assignKillers(ServerLevel level, GameState gameState, @NotNull List<ServerPlayer> players, int killerCount) {
        this.reduceKillers();
        List<UUID> killers = new ArrayList<>();
        for (UUID uuid : this.forcedKillers) {
            boolean inReadyList = false;
            for (ServerPlayer p : players) {
                if (p.getUUID().equals(uuid)) {
                    inReadyList = true;
                    break;
                }
            }
            if (!inReadyList || killers.contains(uuid)) {
                continue;
            }
            killers.add(uuid);
            killerCount--;
            this.killerRounds.put(uuid, this.killerRounds.getOrDefault(uuid, 1) + 1);
        }
        this.forcedKillers.clear();

        Map<ServerPlayer, Float> map = new HashMap<>();
        float total = 0f;
        boolean weightsEnabled = gameState.areWeightsEnabled();
        for (ServerPlayer player : players) {
            if (killers.contains(player.getUUID())) {
                continue;
            }
            float weight = weightsEnabled ? (float) Math.exp(-this.killerRounds.getOrDefault(player.getUUID(), 0) * 4) : 1f;
            map.put(player, weight);
            total += weight;
        }

        for (int i = 0; i < killerCount && !map.isEmpty(); i++) {
            float random = level.getRandom().nextFloat() * total;
            for (Map.Entry<ServerPlayer, Float> entry : map.entrySet()) {
                random -= entry.getValue();
                if (random <= 0) {
                    UUID chosen = entry.getKey().getUUID();
                    killers.add(chosen);
                    total -= entry.getValue();
                    map.remove(entry.getKey());
                    this.killerRounds.put(chosen, this.killerRounds.getOrDefault(chosen, 1) + 1);
                    break;
                }
            }
        }

        for (UUID killerUuid : killers) {
            gameState.addRole(killerUuid, ModRoles.KILLER);
            Player killer = level.getPlayerByUUID(killerUuid);
            if (killer != null) {
                killer.getData(ModAttachments.PLAYER_SHOP).setBalance(GameConstants.MONEY_START);
            }
        }
        this.setDirty();
        return killers.size();
    }

    private void reduceKillers() {
        if (this.killerRounds.isEmpty()) {
            return;
        }
        int minimum = Integer.MAX_VALUE;
        for (Integer times : this.killerRounds.values()) {
            minimum = Math.min(minimum, times);
        }
        for (UUID uuid : this.killerRounds.keySet()) {
            this.killerRounds.put(uuid, this.killerRounds.get(uuid) - minimum);
        }
    }

    public void assignVigilantes(ServerLevel level, GameState gameState, @NotNull List<ServerPlayer> players, int vigilanteCount) {
        this.reduceVigilantes();
        List<ServerPlayer> vigilantes = new ArrayList<>();
        for (UUID uuid : this.forcedVigilantes) {
            Player player = level.getPlayerByUUID(uuid);
            if (player instanceof ServerPlayer serverPlayer && players.contains(serverPlayer) && !gameState.canUseKillerFeatures(player)) {
                player.addItem(new ItemStack(ModItems.REVOLVER.get()));
                gameState.addRole(player, ModRoles.VIGILANTE);
                vigilanteCount--;
                this.vigilanteRounds.put(player.getUUID(), this.vigilanteRounds.getOrDefault(player.getUUID(), 1) + 1);
            }
        }
        this.forcedVigilantes.clear();

        Map<ServerPlayer, Float> map = new HashMap<>();
        float total = 0f;
        boolean weightsEnabled = gameState.areWeightsEnabled();
        for (ServerPlayer player : players) {
            if (gameState.isRole(player, ModRoles.KILLER) || gameState.isRole(player, ModRoles.VIGILANTE)) {
                continue;
            }
            float weight = weightsEnabled ? (float) Math.exp(-this.vigilanteRounds.getOrDefault(player.getUUID(), 0) * 4) : 1f;
            map.put(player, weight);
            total += weight;
        }

        for (int i = 0; i < vigilanteCount && !map.isEmpty(); i++) {
            float random = level.getRandom().nextFloat() * total;
            for (Map.Entry<ServerPlayer, Float> entry : map.entrySet()) {
                random -= entry.getValue();
                if (random <= 0) {
                    vigilantes.add(entry.getKey());
                    total -= entry.getValue();
                    map.remove(entry.getKey());
                    UUID chosen = entry.getKey().getUUID();
                    this.vigilanteRounds.put(chosen, this.vigilanteRounds.getOrDefault(chosen, 1) + 1);
                    break;
                }
            }
        }

        for (ServerPlayer player : vigilantes) {
            player.addItem(new ItemStack(ModItems.REVOLVER.get()));
            gameState.addRole(player, ModRoles.VIGILANTE);
        }
        this.setDirty();
    }

    private void reduceVigilantes() {
        if (this.vigilanteRounds.isEmpty()) {
            return;
        }
        int minimum = Integer.MAX_VALUE;
        for (Integer times : this.vigilanteRounds.values()) {
            minimum = Math.min(minimum, times);
        }
        for (UUID uuid : this.vigilanteRounds.keySet()) {
            this.vigilanteRounds.put(uuid, this.vigilanteRounds.get(uuid) - minimum);
        }
    }

    public void importLegacyWeights(@NotNull CompoundTag tag) {
        readRoundMap(tag, "killerRounds", this.killerRounds);
        readRoundMap(tag, "vigilanteRounds", this.vigilanteRounds);
        this.setDirty();
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        writeRoundMap(tag, "killerRounds", this.killerRounds);
        writeRoundMap(tag, "vigilanteRounds", this.vigilanteRounds);
        return tag;
    }

    public static RoleWeightSavedData load(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        RoleWeightSavedData data = new RoleWeightSavedData();
        readRoundMap(tag, "killerRounds", data.killerRounds);
        readRoundMap(tag, "vigilanteRounds", data.vigilanteRounds);
        return data;
    }

    private static void writeRoundMap(CompoundTag parent, String key, Map<UUID, Integer> map) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Integer> entry : map.entrySet()) {
            CompoundTag compound = new CompoundTag();
            compound.putUUID("uuid", entry.getKey());
            compound.putInt("times", entry.getValue());
            list.add(compound);
        }
        parent.put(key, list);
    }

    private static void readRoundMap(CompoundTag parent, String key, Map<UUID, Integer> target) {
        target.clear();
        for (Tag element : parent.getList(key, Tag.TAG_COMPOUND)) {
            if (element instanceof CompoundTag compound && compound.hasUUID("uuid") && compound.contains("times")) {
                target.put(compound.getUUID("uuid"), compound.getInt("times"));
            }
        }
    }
}
