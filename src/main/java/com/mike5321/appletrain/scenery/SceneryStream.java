package com.mike5321.appletrain.scenery;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/** A viewer's fixed anchor and sent prefix of the session's shared, immutable slot order. */
final class SceneryStream {
    record Slot(int sourceX, int sourceZ, int relativeX, int relativeZ) {
        ChunkPos at(ChunkPos anchor) {
            return new ChunkPos(anchor.x + relativeX, anchor.z + relativeZ);
        }
    }

    final ChunkPos anchor;
    private final List<Slot> slots;
    private int cursor;

    SceneryStream(ChunkPos anchor, List<Slot> slots) {
        this.anchor = anchor;
        this.slots = slots;
    }

    void send(ServerLevel scenery, long generation, int ready, int budget,
              Consumer<SceneryNetwork.ChunkPayload> receiver) {
        send(scenery, generation, ready, budget, null, receiver);
    }

    void send(ServerLevel scenery, long generation, int ready, int budget,
              @Nullable Map<Integer, SceneryNetwork.ChunkPayload> shared,
              Consumer<SceneryNetwork.ChunkPayload> receiver) {
        while (cursor < ready && budget-- > 0) {
            var cached = shared == null ? null : shared.get(cursor);
            if (cached != null) {
                receiver.accept(cached);
                cursor++;
                continue;
            }
            Slot slot = slots.get(cursor);
            ChunkPos pos = slot.at(anchor);
            LevelChunk chunk = scenery.getChunkSource().getChunkNow(slot.sourceX, slot.sourceZ);
            if (chunk == null) {
                // Late viewers and cached runs may need disk reads. Retry the same prefix next tick.
                int end = Math.min(ready, cursor + 2 * (budget + 1));
                for (int i = cursor; i < end; i++) {
                    Slot pending = slots.get(i);
                    SceneryGeneration.request(scenery, pending.sourceX, pending.sourceZ);
                }
                break;
            }
            var payload = SceneryNetwork.ChunkPayload.fromSceneryChunk(generation, pos.x, pos.z, chunk);
            if (shared != null) shared.put(cursor, payload);
            receiver.accept(payload);
            cursor++;
        }
    }

    /** Rebuild from live server data, including chunks already loaded before the session started.
     * Vanilla handles batching, light, block entities and cancellation on view changes. */
    int restore(ServerLevel level, ChunkTrackingView view, PlayerChunkSender sender) {
        int queued = 0;
        for (int i = 0; i < cursor; i++) {
            ChunkPos pos = slots.get(i).at(anchor);
            if (!view.contains(pos) || sender.isPending(pos.toLong())) continue;
            // Never load terrain on behalf of the effect. Vanilla handles newly visible chunks.
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk != null) {
                sender.markChunkPendingToSend(chunk);
                queued++;
            }
        }
        return queued;
    }
}
