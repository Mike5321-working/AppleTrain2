package com.mike5321.appletrain.train;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Own tickets only. Never mutate a map author's /forceload list or synchronously generate a whole route. */
final class ChunkLease implements AutoCloseable {
    private static final TicketType<UUID> TYPE = TicketType.create("appletrain:assembly", UUID::compareTo);
    static final int TIMEOUT = 600;
    private final UUID token = UUID.randomUUID();
    private final ServerLevel level;
    private final Set<ChunkPos> chunks = new LinkedHashSet<>();
    private int waited;

    ChunkLease(ServerLevel level) { this.level = level; }

    void include(TrainBox box, String label) {
        box.checkWorld(level, label);
        for (int x = box.min().getX() >> 4; x <= box.max().getX() >> 4; x++) {
            for (int z = box.min().getZ() >> 4; z <= box.max().getZ() >> 4; z++) {
                ChunkPos pos = new ChunkPos(x, z);
                if (chunks.contains(pos)) continue;
                if (chunks.size() >= 256) throw new IllegalArgumentException(label + " 加载范围超过 256 区块");
                chunks.add(pos);
                level.getChunkSource().addRegionTicket(TYPE, pos, 2, token);
            }
        }
    }

    boolean ready() {
        for (ChunkPos pos : chunks) {
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null) {
                if (++waited > TIMEOUT) throw new IllegalStateException("区块加载超时 " + level.dimension().location() + " " + pos);
                return false;
            }
        }
        return true;
    }

    // A FULL chunk can still be invisible to ServerLevel#getEntity(UUID) while its entity
    // section joins the world. Never move a persistent actor into it or spawn its replacement.
    boolean entitiesReady() {
        if (!ready()) return false;
        for (ChunkPos pos : chunks) {
            if (!level.areEntitiesLoaded(pos.toLong()) || !level.isPositionEntityTicking(pos.getMiddleBlockPosition(0))) {
                if (++waited > TIMEOUT) throw new IllegalStateException("实体区域加载超时 " + pos);
                return false;
            }
        }
        return true;
    }

    @Override public void close() {
        for (ChunkPos pos : chunks) level.getChunkSource().removeRegionTicket(TYPE, pos, 2, token);
        chunks.clear();
    }
}
