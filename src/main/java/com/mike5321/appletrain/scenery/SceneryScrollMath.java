package com.mike5321.appletrain.scenery;

import net.minecraft.core.SectionPos;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Pure deterministic chunk-offset mapping from staged {@code ClientChunkCache} sections to their
 * live scrolling world positions outside the train windows.
 *
 * <p>Because the shortest cycle between two occurrences of the same {@link ScenerySegmentKind}
 * is {@code A + B + C + D = 640} blocks, within a visible window of {@code [-300, +300]} blocks
 * around the camera every {@link ScenerySegmentKind} occurs at most once. Thus each staged
 * 16x16x16 {@code RenderSection} maps to at most one exact {@code (dx, dy, dz)} translation per
 * frame — compatible with both Vanilla {@code CHUNK_OFFSET} and Sodium/Iris {@code ubo_SectionOffsets}.
 */
public final class SceneryScrollMath {
    /** Half-span of the active scrolling window around the camera's route position (< 320m so each segment is unique). */
    public static final double VISIBLE_HALF_SPAN_METRES = 304.0;
    /** Vertical displacement used to hide inactive/halo staged sections in GPU shaders. */
    public static final float HIDDEN_OFFSET_Y = -8192.0f;

    public record SectionShift(boolean visible, double deltaX, double deltaY, double deltaZ) {
        public static final SectionShift NONE = new SectionShift(true, 0.0, 0.0, 0.0);
        public static final SectionShift HIDDEN = new SectionShift(false, 0.0, HIDDEN_OFFSET_Y, 0.0);
    }

    public record FrameContext(
            long seed,
            float tunnelProbability,
            TrainEnvelope envelope,
            int anchorChunkX,
            int anchorChunkZ,
            double headDistanceMetres,
            double cameraWorldX,
            boolean hideLegacyHarpyBands,
            Map<ScenerySegmentKind, SceneryLoopGraph.Occurrence> activeSegments
    ) {
        public static FrameContext build(
                long seed,
                float tunnelProbability,
                TrainEnvelope envelope,
                int anchorChunkX,
                int anchorChunkZ,
                double headDistanceMetres,
                double cameraWorldX,
                boolean hideLegacyHarpyBands
        ) {
            // Camera's virtual route coordinate: m_cam = D - (cameraWorldX - originX)
            double cameraRouteMetres = headDistanceMetres - (cameraWorldX - envelope.origin().getX());
            List<SceneryLoopGraph.Occurrence> window = SceneryLoopGraph.queryWindow(
                    seed,
                    tunnelProbability,
                    cameraRouteMetres - VISIBLE_HALF_SPAN_METRES,
                    cameraRouteMetres + VISIBLE_HALF_SPAN_METRES
            );
            Map<ScenerySegmentKind, SceneryLoopGraph.Occurrence> active = new EnumMap<>(ScenerySegmentKind.class);
            for (SceneryLoopGraph.Occurrence occ : window) {
                SceneryLoopGraph.Occurrence prev = active.get(occ.kind());
                if (prev == null || distanceToInterval(cameraRouteMetres, occ) < distanceToInterval(cameraRouteMetres, prev)) {
                    active.put(occ.kind(), occ);
                }
            }
            return new FrameContext(
                    seed,
                    tunnelProbability,
                    envelope,
                    anchorChunkX,
                    anchorChunkZ,
                    headDistanceMetres,
                    cameraWorldX,
                    hideLegacyHarpyBands,
                    active
            );
        }

        private static double distanceToInterval(double m, SceneryLoopGraph.Occurrence occ) {
            if (m < occ.startMetres()) return occ.startMetres() - m;
            if (m > occ.endMetres()) return m - occ.endMetres();
            return 0.0;
        }
    }

    private SceneryScrollMath() {
    }

    /**
     * Classifies whether {@code (chunkX, chunkZ)} belongs to the North or South staging band
     * (including halo chunks).
     */
    public static boolean isStagingBandChunk(int chunkX, int chunkZ, int anchorChunkX, int anchorChunkZ) {
        int relX = chunkX - anchorChunkX;
        int relZ = chunkZ - anchorChunkZ;
        // North band: dz in [-18, -8], dx in [-24, +23]
        int northCenterZ = ScenerySegmentKind.A.stageBandCenterRelChunkZ();
        if (Math.abs(relZ - northCenterZ) <= ScenerySegmentKind.HALF_CHUNKS_Z && relX >= -24 && relX < 24) {
            return true;
        }
        // South band: dz in [+8, +18], dx in [-14, +14]
        int southCenterZ = ScenerySegmentKind.TUNNEL_ENTER.stageBandCenterRelChunkZ();
        return Math.abs(relZ - southCenterZ) <= ScenerySegmentKind.HALF_CHUNKS_Z && relX >= -14 && relX < 14;
    }

    /**
     * Resolves which active interior {@link ScenerySegmentKind} owns {@code (chunkX, chunkZ)},
     * or {@code null} if it is a halo chunk or outside all active segment interiors.
     */
    public static ScenerySegmentKind activeSegmentForChunk(int chunkX, int chunkZ, int anchorChunkX, int anchorChunkZ) {
        int relX = chunkX - anchorChunkX;
        int relZ = chunkZ - anchorChunkZ;
        for (ScenerySegmentKind kind : ScenerySegmentKind.values()) {
            if (Math.abs(relZ - kind.stageBandCenterRelChunkZ()) > ScenerySegmentKind.HALF_CHUNKS_Z) {
                continue;
            }
            int activeStart = kind.stageActiveStartRelChunkX();
            int activeEnd = activeStart + kind.activeChunksX();
            if (relX >= activeStart && relX < activeEnd) {
                return kind;
            }
        }
        return null;
    }

    /**
     * Computes the exact world-space translation {@code (deltaX, deltaY, deltaZ)} to apply to a
     * chunk section at block origin {@code (blockX, blockY, blockZ)}.
     */
    public static SectionShift computeSectionShift(
            FrameContext ctx,
            int blockX,
            int blockY,
            int blockZ,
            int cameraSectionZ
    ) {
        int chunkX = SectionPos.blockToSectionCoord(blockX);
        int chunkZ = SectionPos.blockToSectionCoord(blockZ);

        if (isStagingBandChunk(chunkX, chunkZ, ctx.anchorChunkX(), ctx.anchorChunkZ())) {
            ScenerySegmentKind kind = activeSegmentForChunk(chunkX, chunkZ, ctx.anchorChunkX(), ctx.anchorChunkZ());
            if (kind == null) {
                // Halo padding chunk: used for neighbor meshing & lighting only, never drawn directly.
                return SectionShift.HIDDEN;
            }
            SceneryLoopGraph.Occurrence occ = ctx.activeSegments().get(kind);
            if (occ == null) {
                return SectionShift.HIDDEN;
            }

            TrainEnvelope env = ctx.envelope();
            int stageMinBlockX = (ctx.anchorChunkX() + kind.stageActiveStartRelChunkX()) * 16;
            // worldX = originX + headDistance - occ.endMetres + localX, where localX = blockX - stageMinBlockX
            double deltaX = env.origin().getX() + ctx.headDistanceMetres() - occ.endMetres() - stageMinBlockX;
            double deltaY = env.railY() - TrainEnvelope.SCENERY_RAIL_Y;
            int stagedCenterBlockZ = (ctx.anchorChunkZ() + kind.stageBandCenterRelChunkZ()) * 16 + TrainEnvelope.SCENERY_CENTER_Z;
            double deltaZ = env.centerZ() - stagedCenterBlockZ;
            return new SectionShift(true, deltaX, deltaY, deltaZ);
        }

        // Hide old Harpy Express map underground/lateral backdrop storage strips if playing on a legacy map.
        if (ctx.hideLegacyHarpyBands() && (blockY < 64 || Math.abs(chunkZ - cameraSectionZ) >= 8)) {
            return SectionShift.HIDDEN;
        }

        return SectionShift.NONE;
    }
}
