package com.mike5321.appletrain.state.sync;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;

import java.util.function.IntFunction;

/**
 * Enumerates the 6 gameplay player-level Data Attachments and their synchronization visibility.
 */
public enum PlayerStateKind {
    MOOD(0, false),        // Mood float is public (tracking+self); active tasks are private (self only)
    SHOP(1, true),         // Balance is private to owning player
    POISON(2, false),      // Poison ticks/poisoner synced to tracking+self
    PSYCHO(3, false),      // Psycho mode ticks/armour synced to tracking+self
    NOTE(4, true),         // Note draft lines are private to owning player
    PLAYER_VARS(5, true);  // Innocent kill count is private to owning player

    public static final IntFunction<PlayerStateKind> BY_ID =
            ByIdMap.continuous(PlayerStateKind::id, values(), ByIdMap.OutOfBoundsStrategy.ZERO);
    public static final StreamCodec<ByteBuf, PlayerStateKind> STREAM_CODEC =
            ByteBufCodecs.idMapper(BY_ID, PlayerStateKind::id);

    private final int id;
    private final boolean privateOnly;

    PlayerStateKind(int id, boolean privateOnly) {
        this.id = id;
        this.privateOnly = privateOnly;
    }

    public int id() {
        return this.id;
    }

    public boolean isPrivateOnly() {
        return this.privateOnly;
    }
}
