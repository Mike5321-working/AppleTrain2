package com.mike5321.appletrain.state.sync;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;

import java.util.function.IntFunction;

/**
 * Enumerates the 7 world-level Data Attachments synchronized from server to clients in the same dimension.
 */
public enum WorldStateKind {
    GAME(0),
    TRAIN(1),
    MAP_VARIABLES(2),
    BLACKOUT(3),
    GAME_TIME(4),
    AUTO_START(5),
    ROUND_END(6);

    public static final IntFunction<WorldStateKind> BY_ID =
            ByIdMap.continuous(WorldStateKind::id, values(), ByIdMap.OutOfBoundsStrategy.ZERO);
    public static final StreamCodec<ByteBuf, WorldStateKind> STREAM_CODEC =
            ByteBufCodecs.idMapper(BY_ID, WorldStateKind::id);

    private final int id;

    WorldStateKind(int id) {
        this.id = id;
    }

    public int id() {
        return this.id;
    }
}
