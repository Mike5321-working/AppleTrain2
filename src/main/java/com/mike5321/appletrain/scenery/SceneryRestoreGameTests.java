package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.Boarding;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SceneryRestoreGameTests {
    private SceneryRestoreGameTests() {}

    @GameTest(template = "empty", batch = "boarding_scenery", timeoutTicks = 20000)
    public static void pacedSceneryPreservesEverySegment(GameTestHelper helper) {
        var env = new TrainEnvelope(new BlockPos(0, 100, 64), 99, 64, 28, -2, 2, 7, true, 8, -4, 12, 10);
        var order = SceneryWorldService.GENERATION_ORDER;
        var job = new SceneryGeneration(helper.getLevel(), 1024, order,
                new SeamlessTerrainField(-2653536396972296159L, env));
        int total = order.stream().mapToInt(ScenerySegmentKind::totalGeneratedChunksX).sum()
                * ScenerySegmentKind.TOTAL_CHUNKS_Z;
        class Progress {
            int ticks, maxBatch, earlyChunks;
            long slowest;
        }
        var progress = new Progress();
        helper.startSequence().thenWaitUntil(() -> {
            int before = job.builtChunks();
            long start = System.nanoTime();
            job.step(Math.max(1, Boarding.DURATION - progress.ticks++));
            progress.slowest = Math.max(progress.slowest, System.nanoTime() - start);
            progress.maxBatch = Math.max(progress.maxBatch, job.builtChunks() - before);
            if (progress.ticks <= Boarding.SELECTION / 3) progress.earlyChunks = job.builtChunks();
            helper.assertTrue(job.completed() == order.size(), "Waiting for full scenery");
        }).thenExecute(() -> {
            helper.assertTrue(progress.maxBatch <= SceneryGeneration.BOARDING_TERRAIN_BATCH, "Unbounded terrain catch-up");
            helper.assertTrue(progress.earlyChunks <= total / 2, "Front-loaded terrain generation");
            helper.assertTrue(job.builtChunks() == total, "Paced generation skipped chunks");
            AppleTrainMod.LOGGER.info("[Scenery] Boarding test generated {} chunks in {} ticks, peak {} chunks, maxStepMs={}",
                    total, progress.ticks, progress.maxBatch, progress.slowest / 1_000_000);
        }).thenSucceed();
    }

    @GameTest(template = "empty", batch = "scenery_cold_load", timeoutTicks = 20000)
    public static void coldSceneryLoadsWithoutBlockingOrSkipping(GameTestHelper helper) {
        var level = helper.getLevel();
        var segment = ScenerySegmentKind.A;
        int base = 512;
        var env = TrainEnvelope.defaultAt(new BlockPos(0, 100, 64), false);
        var job = new SceneryGeneration(level, base, List.of(segment), new SeamlessTerrainField(20261231L, env));
        var packets = new ArrayList<SceneryNetwork.ChunkPayload>();
        var stream = new SceneryStream(new ChunkPos(0, 0), List.of(
                new SceneryStream.Slot(base, 0, 1, 2), new SceneryStream.Slot(base + 1, 0, 2, 2)));
        helper.assertTrue(level.getChunkSource().getChunkNow(base, 0) == null, "Cold fixture was preloaded");
        stream.send(level, 1, 2, 2, packets::add);
        helper.assertTrue(packets.isEmpty(), "Streaming synchronously loaded a missing chunk");
        job.step();
        helper.assertTrue(job.completed() == 0, "Incomplete terrain became visible");
        helper.startSequence().thenWaitUntil(() -> {
            job.step();
            helper.assertTrue(job.completed() == 1, "Waiting for cold chunk generation");
        }).thenExecute(() -> {
            for (int x = 0; x < segment.totalGeneratedChunksX(); x++) {
                var chunk = level.getChunkSource().getChunkNow(base + x, 0);
                helper.assertTrue(chunk != null && chunk.getBlockState(new BlockPos((base + x) * 16,
                        TrainEnvelope.SCENERY_RAIL_Y, TrainEnvelope.SCENERY_CENTER_Z)).equals(CreateBlocks.eastWestTrack()),
                        "Missing track in completed column " + x);
            }
            stream.send(level, 1, 2, 2, packets::add);
            helper.assertTrue(packets.size() == 2 && packets.getFirst().stageChunkX() == 1
                    && packets.getLast().stageChunkX() == 2, "Retry lost or reordered a chunk");
        }).thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void restorePreloadedTerrainAfterPartialStream(GameTestHelper helper) {
        var level = helper.getLevel();
        ChunkPos pos = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        var original = level.getChunk(pos.x, pos.z);
        var next = level.getChunk(pos.x + 1, pos.z);
        var view = ChunkTrackingView.of(pos, 4);
        var sender = new PlayerChunkSender(true);
        var stream = new SceneryStream(new ChunkPos(pos.x, pos.z + 6), List.of(
                new SceneryStream.Slot(pos.x, pos.z, 0, -6),
                new SceneryStream.Slot(pos.x, pos.z, 1, -6)));
        helper.assertTrue(stream.restore(level, view, sender) == 0, "No terrain touched before streaming");
        var packets = new ArrayList<SceneryNetwork.ChunkPayload>();
        stream.send(level, 1, 2, 1, packets::add);
        helper.assertTrue(packets.size() == 1 && packets.getFirst().stageChunkX() == pos.x
                && packets.getFirst().stageChunkZ() == pos.z, "Staging coordinate differs from viewer anchor");
        helper.assertTrue(stream.restore(level, view, sender) == 1 && sender.isPending(pos.toLong()),
                "Pre-existing terrain needs a full vanilla resend even without intervening packets");
        helper.assertTrue(!sender.isPending(next.getPos().toLong()), "Unsent slot must stay untouched");
        helper.assertTrue(stream.restore(level, view, sender) == 0, "Duplicate vanilla send");
        helper.assertTrue(level.getChunkSource().getChunkNow(pos.x, pos.z) == original, "Server chunk changed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void restoreOnlyTrackedSlotsForEachViewer(GameTestHelper helper) {
        var level = helper.getLevel();
        ChunkPos pos = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        var other = level.getChunk(pos.x - 1, pos.z).getPos();
        var slots = List.of(new SceneryStream.Slot(pos.x, pos.z, 0, 6));
        var first = new SceneryStream(new ChunkPos(pos.x, pos.z - 6), slots);
        var second = new SceneryStream(new ChunkPos(other.x, other.z - 6), slots);
        var sender = new PlayerChunkSender(false);
        var secondSender = new PlayerChunkSender(false);
        var view = ChunkTrackingView.of(pos, 4);
        first.send(level, 2, 1, 1, packet -> {});
        second.send(level, 2, 1, 1, packet -> {});
        helper.assertTrue(first.restore(level, ChunkTrackingView.EMPTY, sender) == 0,
                "Out-of-view slots must not be resent");
        helper.assertTrue(second.restore(level, view, secondSender) == 1 && secondSender.isPending(other.toLong())
                && !secondSender.isPending(pos.toLong()), "Wrong preview anchor");
        helper.assertTrue(first.restore(level, view, sender) == 1 && sender.isPending(pos.toLong())
                && !sender.isPending(other.toLong()), "Cross-viewer restoration");
        helper.succeed();
    }
}
