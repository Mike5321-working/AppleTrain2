package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.TrainDoorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.List;

/** Restrict only the worksite, incomplete copies and the station safety boundary. */
final class TrainProtection {
    private TrainProtection() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TrainProtection::breakBlock);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TrainProtection::placeBlock);
        NeoForge.EVENT_BUS.addListener(TrainProtection::interact);
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.EntityInteract event) -> {
            if (event.getTarget().getPersistentData().hasUUID(SideService.CREW)) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.EntityInteractSpecific event) -> {
            if (event.getTarget().getPersistentData().hasUUID(SideService.CREW)) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((AttackEntityEvent event) -> {
            if (event.getTarget().getPersistentData().hasUUID(SideService.CREW)) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(TrainProtection::explosion);
    }

    private static boolean building(ServerLevel level, BlockPos pos) {
        if (Workshop.is(level)) {
            BlockJournal journal = TrainData.get(level).unfinishedDemo;
            return journal != null && TrainService.get(level).buildingDemo() && journal.owns(pos);
        }
        TrainRun run = TrainService.active(level);
        return run != null && run.contains(pos) && run.journey.phase() != Journey.Phase.RECOVERY
                && (!run.journey.accessible() || TrainService.restoring(level)
                || run.stationBox != null && run.stationBox.contains(pos) && run.station != TrainRun.Station.OPEN
                || run.side != null && run.side.contains(pos) && !run.side.open());
    }

    static boolean protectedBlock(ServerLevel level, BlockPos pos) {
        if (building(level, pos)) return true;
        TrainRun run = TrainService.active(level);
        if (run == null || !run.journey.accessible() || !run.contains(pos)) return false;
        if (run.air != null && run.air.contains(pos)) return true;
        if (run.drive != null && run.drive.owns(pos)) return true;
        if (run.side != null && run.side.contains(pos)) return true;
        if (run.stationBox != null && run.stationBox.contains(pos)) return run.platform.owns(pos);
        return level.getBlockState(pos).getBlock() instanceof TrainDoorBlock
                || level.getBlockState(pos.above()).getBlock() instanceof TrainDoorBlock;
    }

    private static boolean unauthorized(ServerPlayer player) {
        return Workshop.is(player.level()) && !Workshop.allowed(player);
    }

    private static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        TrainRun run = TrainService.active(p.serverLevel());
        if (run != null && run.air != null && run.air.contains(event.getPos())) {
            event.setCanceled(true);
            if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && run.journey.accessible()
                    && !TrainService.restoring(p.serverLevel())) AirBoarding.receive(p, run.air, event.getPos());
            return;
        }
        if (unauthorized(p) || building(p.serverLevel(), event.getPos())
                || run != null && run.drive != null && run.drive.owns(event.getPos())) {
            event.setCanceled(true);
        }
    }

    private static void breakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer p)) return;
        ServerLevel level = p.serverLevel();
        BlockPos pos = event.getPos();
        if (unauthorized(p) || protectedBlock(level, pos)) {
            event.setCanceled(true);
            return;
        }
        if (Workshop.is(level)) WorkshopFrame.release(TrainData.get(level), pos);
        // BreakEvent precedes the actual break. Check the world again after vanilla has finished.
        TrainRun run = TrainService.active(level);
        if (run != null && run.body.owns(pos)) run.pendingBreaks.add(pos.immutable());
    }

    private static void placeBlock(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        ServerLevel level = p.serverLevel();
        List<BlockSnapshot> snapshots = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        TrainRun run = TrainService.active(level);
        for (var snapshot : snapshots) {
            BlockPos pos = snapshot.getPos();
            if (unauthorized(p) || building(level, pos) || run != null && (run.stationBox != null && run.stationBox.contains(pos)
                    || run.drive != null && run.drive.owns(pos) || run.air != null && run.air.contains(pos)
                    || run.side != null && run.side.contains(pos))) {
                event.setCanceled(true);
                return;
            }
        }
        if (Workshop.is(level)) {
            for (var snapshot : snapshots) WorkshopFrame.release(TrainData.get(level), snapshot.getPos());
        }
        if (run != null) {
            for (var snapshot : snapshots) {
                if (snapshot.getState().isAir()) run.releaseBlock(snapshot.getPos());
            }
        }
    }

    private static void explosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level && TrainService.active(level) != null) {
            event.getAffectedBlocks().removeIf(pos -> protectedBlock(level, pos));
        }
    }
}
