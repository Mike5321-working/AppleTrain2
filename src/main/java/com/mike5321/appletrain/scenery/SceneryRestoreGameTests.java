package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.AppleTrainMod;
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
