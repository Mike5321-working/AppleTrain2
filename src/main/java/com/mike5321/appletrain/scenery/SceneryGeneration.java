package com.mike5321.appletrain.scenery;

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
    private List<SceneryTerrainBuilder.PlacedSiteMask> masks;
    private int completed, column, vegetation, lighting;
    private int requestedSegment, requestedColumn;
    private int ahead;
    private int ticks;

    SceneryGeneration(ServerLevel level, int base, List<ScenerySegmentKind> order, SeamlessTerrainField field) {
        this.level = level;
        this.base = base;
        this.order = List.copyOf(order);
        this.field = field;
        this.survey = survey(field, order.getFirst());
        this.terrain = new SceneryTerrainBuilder(field);
        this.buildings = new SceneryBuildingPlacer(level);
    }

    private static CompletableFuture<RailwayProfile> survey(SeamlessTerrainField field, ScenerySegmentKind segment) {
        return CompletableFuture.supplyAsync(() -> RailwayProfile.sample(field, segment), Util.backgroundExecutor());
    }

    static void request(ServerLevel level, int x, int z) {
        ChunkPos pos = new ChunkPos(x, z);
        level.getChunkSource().addRegionTicket(LOAD, pos, 0, pos);
    }

    private void prefetch() {
        // Bound new tickets per tick and the amount of speculative work if generation is cancelled.
        for (int i = 0; i < 2 && ahead < 10 && requestedSegment < order.size(); i++) {
            var segment = order.get(requestedSegment);
            int x = base + SceneryWorldService.sceneryRegionStartChunkX(segment) + requestedColumn;
            for (int z = -HALF_Z; z <= HALF_Z; z++) request(level, x, z);
            ahead++;
            if (++requestedColumn == segment.totalGeneratedChunksX()) {
                requestedColumn = 0;
                requestedSegment++;
            }
        }
    }

    private boolean ready(int x, int count) {
        boolean loaded = true;
        for (int dx = 0; dx < count; dx++) {
            for (int z = -HALF_Z; z <= HALF_Z; z++) {
                if (level.getChunkSource().getChunkNow(x + dx, z) == null) {
                    request(level, x + dx, z);
                    loaded = false;
                }
            }
        }
        return loaded;
    }

    int completed() { return completed; }
    int buildingCount() { return buildings.blueprints().size(); }

    void step() {
        if (completed == order.size()) return;
        long deadline = System.nanoTime() + WORK_NANOS;
        prefetch();
        var segment = order.get(completed);
        int start = base + SceneryWorldService.sceneryRegionStartChunkX(segment);
        int width = segment.totalGeneratedChunksX();
        // Slow loads can outlast a ticket. Renew both written and pending columns until decoration ends.
        if (++ticks % (TICKET_TICKS / 2) == 0) {
            for (int i = completed; i <= requestedSegment && i < order.size(); i++) {
                var pending = order.get(i);
                int first = base + SceneryWorldService.sceneryRegionStartChunkX(pending);
                int count = i == requestedSegment ? requestedColumn : pending.totalGeneratedChunksX();
                for (int dx = 0; dx < count; dx++) {
                    for (int z = -HALF_Z; z <= HALF_Z; z++) request(level, first + dx, z);
                }
            }
        }
        if (profile == null) {
            if (!survey.isDone()) return;
            profile = survey.join();
            if (completed + 1 < order.size()) survey = survey(field, order.get(completed + 1));
        }
        // Never wait on disk or worldgen here. Decoration may read across every column of the segment.
        while (column < width) {
            if (ahead == 0 || !ready(start + column, 1)) return;
            terrain.buildSegmentTerrainSlice(level, segment, start, column, column + 1, profile);
            column++;
            ahead--;
            if (System.nanoTime() >= deadline) return;
        }
        if (!ready(start, width)) return;
        if (masks == null) {
            masks = buildings.placeSegmentBuildings(level, field, segment, start, profile);
            if (System.nanoTime() >= deadline) return;
        }
        while (vegetation < segment.lengthBlocks()) {
            int end = Math.min(segment.lengthBlocks(), vegetation + 40);
            terrain.populateVegetationSlice(level, segment, start, profile, masks, vegetation, end);
            vegetation = end;
            if (System.nanoTime() >= deadline) return;
        }
        while (lighting < width) {
            SceneryWorldService.primeHeightmapsAndLighting(level, start + lighting, 1);
            lighting++;
            if (System.nanoTime() >= deadline && lighting < width) return;
        }
        // Streaming sees the completed prefix only after all neighboring trees and light data are ready.
        completed++;
        column = vegetation = lighting = 0;
        profile = null;
        masks = null;
    }
}
