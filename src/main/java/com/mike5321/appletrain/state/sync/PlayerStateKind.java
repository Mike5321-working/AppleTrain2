package com.mike5321.appletrain.state.sync;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;

import java.util.function.IntFunction;

/**
 * Enumerates the gameplay player-level Data Attachments and their synchronization visibility.
 */
public enum PlayerStateKind {
    POISON(0, false),      // Only poison timers are public
    NOTE(1, true),         // Note draft lines are private to owning player
    PLAYER_VARS(2, false), // Cold exposure & stamina sync state are public to tracking viewers
    DOWNED(3, false),      // Downed/drag/rescue visual state is public (killer UUID stays server-only)
    STORY(4, true);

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
