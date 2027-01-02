package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.game.Boarding;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** One server-thread job. Only the immutable terrain survey runs on a worker. */
final class SceneryGeneration {
    private static final long WORK_NANOS = 22_000_000L;
    private static final long BOARDING_NANOS = 10_000_000L;
    static final int BOARDING_TERRAIN_BATCH = 10;
    // Start with the opening animation. Leave the remaining boarding window for streaming.
    private static final int TERRAIN_TICKS = Boarding.SELECTION;
    private static final int DEPTH = ScenerySegmentKind.TOTAL_CHUNKS_Z;
    private static final int HALF_Z = ScenerySegmentKind.HALF_CHUNKS_Z;
    private static final int TICKET_TICKS = 120;
    // FULL, without block/entity ticking. Expiration also covers aborted runs and disconnected viewers.
    private static final TicketType<ChunkPos> LOAD = TicketType.create("appletrain:scenery",
            Comparator.comparingLong(ChunkPos::toLong), TICKET_TICKS);

    private final ServerLevel level;
    private final int base;
    private final List<ScenerySegmentKind> order;
    private final SeamlessTerrainField field;
    private final SceneryTerrainBuilder terrain;
    private final SceneryBuildingPlacer buildings;
    private CompletableFuture<RailwayProfile> survey;
    private RailwayProfile profile;
    private SceneryBuildingPlacer.BuildingBatch batch;
    private final int totalChunks;
    private int builtChunks;
    private int completed, terrainIndex, vegetation, lighting;
    private int requestedSegment, requestedIndex;
    private int ahead;
    private int ticks;

    SceneryGeneration(ServerLevel level, int base, List<ScenerySegmentKind> order, SeamlessTerrainField field) {
        this.level = level;
        this.base = base;
        this.order = List.copyOf(order);
        this.totalChunks = order.stream().mapToInt(SceneryGeneration::chunks).sum();
        this.field = field;
        this.survey = survey(field, order.getFirst());
        this.terrain = new SceneryTerrainBuilder(field);
        this.buildings = new SceneryBuildingPlacer(level, true);
    }

    private static CompletableFuture<RailwayProfile> survey(SeamlessTerrainField field, ScenerySegmentKind segment) {
        return CompletableFuture.supplyAsync(() -> RailwayProfile.sample(field, segment), Util.backgroundExecutor());
    }

    static void request(ServerLevel level, int x, int z) {
        ChunkPos pos = new ChunkPos(x, z);
        level.getChunkSource().addRegionTicket(LOAD, pos, 0, pos);
    }

    private static int chunks(ScenerySegmentKind segment) {
        return segment.totalGeneratedChunksX() * DEPTH;
    }

    private void prefetch(boolean boarding) {
        int budget = boarding ? BOARDING_TERRAIN_BATCH : 2 * DEPTH;
        int lookahead = boarding ? 8 * DEPTH : 10 * DEPTH;
        while (budget-- > 0 && ahead < lookahead && requestedSegment < order.size()) {
            var segment = order.get(requestedSegment);
            int start = base + SceneryWorldService.sceneryRegionStartChunkX(segment);
            request(level, start + requestedIndex / DEPTH, requestedIndex % DEPTH - HALF_Z);
            ahead++;
            if (++requestedIndex == chunks(segment)) {
                requestedIndex = 0;
                requestedSegment++;
            }
        }
        // Stagger renewals so the entire segment never needs a new ticket on one tick.
        int period = TICKET_TICKS / 2;
        for (int i = completed; i <= requestedSegment && i < order.size(); i++) {
            var segment = order.get(i);
            int start = base + SceneryWorldService.sceneryRegionStartChunkX(segment);
            int count = i == requestedSegment ? requestedIndex : chunks(segment);
            for (int index = ticks % period; index < count; index += period) {
                request(level, start + index / DEPTH, index % DEPTH - HALF_Z);
            }
        }
    }

    private boolean ready(int x, int z) {
        if (level.getChunkSource().getChunkNow(x, z) != null) return true;
        request(level, x, z);
        return false;
    }

    int completed() { return completed; }
    int builtChunks() { return builtChunks; }
    int buildingCount() { return buildings.blueprints().size(); }

    void step() { step(0); }

    // Give each segment a share of the selection window proportional to its size. Reserve the last
    // quarter of that share for buildings, trees and lighting so they don't cause a burst
    // at the start of the next segment. A late job keeps the same catch-up limit.
    private int terrainTarget(int boardingTicks, int count) {
        if (boardingTicks <= 0) return count;
        int priorChunks = builtChunks - terrainIndex;
        int start = TERRAIN_TICKS * priorChunks / totalChunks;
        int end = TERRAIN_TICKS * (priorChunks + count) / totalChunks;
        int writeTicks = Math.max(1, (end - start) * 3 / 4);
        int elapsed = Math.clamp(Boarding.DURATION - boardingTicks + 1 - start, 0, writeTicks);
        return Math.min(terrainIndex + BOARDING_TERRAIN_BATCH, count * elapsed / writeTicks);
    }

    void step(int boardingTicks) {
        if (completed == order.size()) return;
        boolean boarding = boardingTicks > 0;
        long deadline = System.nanoTime() + (boarding ? BOARDING_NANOS : WORK_NANOS);
        ticks++;
        prefetch(boarding);
        // Spread first-use template loading and footprint analysis over the initial cold loads.
        if (!buildings.loadBlueprints(level, boarding ? 2 : Integer.MAX_VALUE)) return;
        var segment = order.get(completed);
        int start = base + SceneryWorldService.sceneryRegionStartChunkX(segment);
        int count = chunks(segment);
        if (profile == null) {
            if (!survey.isDone()) return;
            profile = survey.join();
            if (completed + 1 < order.size()) survey = survey(field, order.get(completed + 1));
        }

        int target = terrainTarget(boardingTicks, count);
        while (terrainIndex < count) {
            if (terrainIndex >= target || ahead == 0 || System.nanoTime() >= deadline) return;
            int cx = terrainIndex / DEPTH;
            int cz = terrainIndex % DEPTH - HALF_Z;
            var chunk = level.getChunkSource().getChunkNow(start + cx, cz);
            if (chunk == null) {
                request(level, start + cx, cz);
                return;
            }
            terrain.buildChunk(level, chunk, segment, cx, cz, profile);
            terrainIndex++;
            builtChunks++;
            ahead--;
        }

        // Trees and foundations can cross chunks. Never synchronously load a missing neighbor.
        if (System.nanoTime() >= deadline) return;
        int vegetationLength = segment == ScenerySegmentKind.TUNNEL_BODY ? 0 : segment.lengthBlocks();
        if (batch == null || !batch.sites.isEmpty() || vegetation < vegetationLength) {
            for (int i = 0; i < count; i++) {
                if (!ready(start + i / DEPTH, i % DEPTH - HALF_Z)) return;
            }
        }
        if (batch == null) batch = buildings.planBuildings(level, field, segment, start, profile);
        int buildingBudget = boarding ? 2 : Integer.MAX_VALUE;
        while (!batch.sites.isEmpty()) {
            if (buildingBudget-- <= 0 || System.nanoTime() >= deadline) return;
            batch.sites.removeFirst().run();
        }
        int vegetationBudget = boarding ? 6 : Integer.MAX_VALUE;
        while (vegetation < vegetationLength) {
            if (vegetationBudget-- <= 0 || System.nanoTime() >= deadline) return;
            int end = Math.min(vegetationLength, vegetation + (boarding ? 10 : 40));
            terrain.populateVegetationSlice(level, segment, start, profile, batch.masks, vegetation, end);
            vegetation = end;
        }
        var lightEngine = level.getChunkSource().getLightEngine();
        int end = boarding ? Math.min(count, lighting + 2 * DEPTH) : count;
        while (lighting < end && System.nanoTime() < deadline) {
            int x = start + lighting / DEPTH, z = lighting % DEPTH - HALF_Z;
            var chunk = level.getChunkSource().getChunkNow(x, z);
            if (chunk == null) {
                request(level, x, z);
                break;
            }
            SceneryWorldService.primeChunk(lightEngine, chunk);
            lighting++;
        }
        lightEngine.tryScheduleUpdate();
        if (lighting < count) return;
        // Only publish a complete prefix, after all neighboring trees and lighting requests.
        completed++;
        terrainIndex = vegetation = lighting = 0;
        profile = null;
        batch = null;
    }
}
