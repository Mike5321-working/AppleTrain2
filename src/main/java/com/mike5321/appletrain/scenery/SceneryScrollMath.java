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
 * is {@code A + B + C + D = 640} blocks, within a visible window of {@code [-304, +304]} blocks
 * around the camera each column occurs at most once, although two ends of a segment may both appear. Thus each staged
 * 16x16x16 {@code RenderSection} maps to at most one exact {@code (dx, dy, dz)} translation per
 * frame — compatible with both Vanilla {@code CHUNK_OFFSET} and Sodium/Iris {@code ubo_SectionOffsets}.
 */
public final class SceneryScrollMath {
    private static final ScenerySegmentKind[] KINDS = ScenerySegmentKind.values();
    /** Half-span of the active scrolling window around the camera's route position (< 320m so each column is unique). */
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
            Map<ScenerySegmentKind, SectionShift[]> columns,
            double firstIncompleteAhead,
            double firstIncompleteBehind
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
            // A 608 m window may straddle two copies of a 160 m segment on a 640 m lap.
            // Resolve each 16 m column once, shared by Vanilla and Sodium/Iris.
            Map<ScenerySegmentKind, SectionShift[]> columns = new EnumMap<>(ScenerySegmentKind.class);
            for (var occ : window) {
                ScenerySegmentKind kind = occ.kind();
                SectionShift[] shifts = columns.computeIfAbsent(kind, k -> new SectionShift[k.activeChunksX()]);
                double dx = envelope.origin().getX() + headDistanceMetres - occ.endMetres()
                        - (anchorChunkX + kind.stageActiveStartRelChunkX()) * 16;
                double dz = envelope.centerZ() - ((anchorChunkZ + kind.stageBandCenterRelChunkZ()) * 16
                        + TrainEnvelope.SCENERY_CENTER_Z);
                SectionShift shift = new SectionShift(true, dx, envelope.railY() - TrainEnvelope.SCENERY_RAIL_Y, dz);
                for (int i = 0; i < shifts.length; i++) {
                    double center = occ.endMetres() - i * 16 - 8;
                    if (Math.abs(center - cameraRouteMetres) <= VISIBLE_HALF_SPAN_METRES + 8) {
                        shifts[i] = shift;
                    }
                }
            }
            return new FrameContext(seed, tunnelProbability, envelope, anchorChunkX, anchorChunkZ,
                    headDistanceMetres, cameraWorldX, hideLegacyHarpyBands, columns,
                    Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
        }

        /** Keep the full window available for loading while suppressing incomplete distant strips on draw. */
        public FrameContext withDrawLimits(double ahead, double behind) {
            if (!Double.isFinite(ahead) && !Double.isFinite(behind)) return this;
            return new FrameContext(seed, tunnelProbability, envelope, anchorChunkX, anchorChunkZ,
                    headDistanceMetres, cameraWorldX, hideLegacyHarpyBands, columns, ahead, behind);
        }

        public SectionShift column(ScenerySegmentKind kind, int index) {
            SectionShift[] shifts = columns.get(kind);
            return shifts == null || shifts[index] == null ? SectionShift.HIDDEN : shifts[index];
        }
    }

    private SceneryScrollMath() {
    }

    public static boolean withinDrawLimits(double dx, double ahead, double behind) {
        return Math.abs(dx) <= 96 || (dx > -ahead && dx < behind);
    }

    /**
     * Classifies whether {@code (chunkX, chunkZ)} belongs to the North or South staging band
     * (including halo chunks).
     */
    public static boolean isStagingBandChunk(int chunkX, int chunkZ, int anchorChunkX, int anchorChunkZ) {
        int relX = chunkX - anchorChunkX;
        int relZ = chunkZ - anchorChunkZ;
        // North band: dz in [-18, -6], dx in [-18, +17]
        int northCenterZ = ScenerySegmentKind.A.stageBandCenterRelChunkZ();
        if (Math.abs(relZ - northCenterZ) <= ScenerySegmentKind.HALF_CHUNKS_Z && relX >= -18 && relX < 18) {
            return true;
        }
        // South band: dz in [+6, +18], dx in [-20, +19]
        int southCenterZ = ScenerySegmentKind.D.stageBandCenterRelChunkZ();
        return Math.abs(relZ - southCenterZ) <= ScenerySegmentKind.HALF_CHUNKS_Z && relX >= -20 && relX < 20;
    }

    /**
     * Resolves which active interior {@link ScenerySegmentKind} owns {@code (chunkX, chunkZ)},
     * or {@code null} if it is a halo chunk or outside all active segment interiors.
     */
    public static ScenerySegmentKind activeSegmentForChunk(int chunkX, int chunkZ, int anchorChunkX, int anchorChunkZ) {
        int relX = chunkX - anchorChunkX;
        int relZ = chunkZ - anchorChunkZ;
        for (ScenerySegmentKind kind : KINDS) {
            if (Math.abs(relZ - kind.stageBandCenterRelChunkZ()) > ScenerySegmentKind.VISIBLE_HALF_Z) {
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
            var shift = ctx.column(kind, chunkX - ctx.anchorChunkX() - kind.stageActiveStartRelChunkX());
            double dx = chunkX * 16 + 8 + shift.deltaX() - ctx.cameraWorldX();
            return withinDrawLimits(dx, ctx.firstIncompleteAhead(), ctx.firstIncompleteBehind())
                    ? shift : SectionShift.HIDDEN;
        }

        // Hide old Harpy Express map underground/lateral backdrop storage strips if playing on a legacy map.
        if (ctx.hideLegacyHarpyBands() && (blockY < 64 || Math.abs(chunkZ - cameraSectionZ) >= 8)) {
            return SectionShift.HIDDEN;
        }

        return SectionShift.NONE;
    }
}
