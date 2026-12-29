package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Replaces Wathe's GameRoundEndComponent.
 * Snapshots end-of-round player roles, survival states, and winning team for scoreboard display.
 */
public class RoundEndState implements INBTSerializable<CompoundTag> {
    private final Level level;
    private final List<RoundEndData> players = new ArrayList<>();
    private WinStatus winStatus = WinStatus.NONE;

    public RoundEndState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.ROUND_END);
    }

    public void clear() {
        players.clear();
        winStatus = WinStatus.NONE;
        sync();
    }

    public void setRoundEndData(WinStatus winStatus) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        players.clear();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        // The role roster includes eliminated and disconnected participants, never lobby spectators.
        game.getRoles().forEach((id, assigned) -> {
            var player = serverLevel.getPlayerByUUID(id);
            var cache = serverLevel.getServer().getProfileCache();
            GameProfile profile = player != null ? player.getGameProfile()
                    : cache != null ? cache.get(id).orElse(null) : null;
            if (profile == null) {
                profile = new GameProfile(id, id.toString());
            }
            RoleAnnouncementTexts.RoleAnnouncementText role;
            if (assigned.canUseKiller()) {
                role = RoleAnnouncementTexts.KILLER;
            } else if (assigned == ModRoles.VIGILANTE) {
                role = RoleAnnouncementTexts.VIGILANTE;
            } else if (assigned == ModRoles.LOOSE_END) {
                role = RoleAnnouncementTexts.LOOSE_END;
            } else {
                role = RoleAnnouncementTexts.CIVILIAN;
            }
            players.add(new RoundEndData(profile, role, GameplayHooks.isPlayerEliminated(player)));
        });
        this.winStatus = winStatus != null ? winStatus : WinStatus.NONE;
        this.sync();
    }

    public boolean didWin(UUID uuid) {
        if (this.winStatus == WinStatus.NONE) {
            return false;
        }
        for (RoundEndData detail : this.players) {
            if (!detail.player.getId().equals(uuid)) {
                continue;
            }
            return switch (this.winStatus) {
                case KILLERS -> detail.role == RoleAnnouncementTexts.KILLER;
                case PASSENGERS, TIME -> detail.role != RoleAnnouncementTexts.KILLER;
                case LOOSE_END -> uuid.equals(this.level.getData(ModAttachments.GAME_STATE).getLooseEndWinner());
                default -> false;
            };
        }
        return false;
    }

    public List<RoundEndData> getPlayers() {
        return this.players;
    }

    public WinStatus getWinStatus() {
        return this.winStatus;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (RoundEndData detail : this.players) {
            list.add(detail.writeToNbt());
        }
        tag.put("players", list);
        tag.putInt("winstatus", this.winStatus.ordinal());
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.players.clear();
        for (Tag element : tag.getList("players", Tag.TAG_COMPOUND)) {
            if (element instanceof CompoundTag compound && compound.hasUUID("uuid")) {
                this.players.add(new RoundEndData(compound));
            }
        }
        int statusIndex = tag.getInt("winstatus");
        WinStatus[] values = WinStatus.values();
        this.winStatus = (statusIndex >= 0 && statusIndex < values.length) ? values[statusIndex] : WinStatus.NONE;
    }

    public record RoundEndData(GameProfile player, RoleAnnouncementTexts.RoleAnnouncementText role, boolean wasDead) {
        public RoundEndData(@NotNull CompoundTag tag) {
            this(
                    new GameProfile(tag.getUUID("uuid"), tag.getString("name")),
                    RoleAnnouncementTexts.byIndex(tag.getInt("role")),
                    tag.getBoolean("wasDead")
            );
        }

        public @NotNull CompoundTag writeToNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("uuid", this.player.getId());
            tag.putString("name", this.player.getName());
            tag.putInt("role", RoleAnnouncementTexts.indexOf(this.role));
            tag.putBoolean("wasDead", this.wasDead);
            return tag;
        }
    }
}
