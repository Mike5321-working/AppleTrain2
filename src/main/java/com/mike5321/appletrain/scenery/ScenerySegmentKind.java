package com.mike5321.appletrain.scenery;

/**
 * The 7 interconnected real-chunk terrain segments generated for each train run:
 * <ul>
 *   <li>{@link #A}, {@link #B}, {@link #C}, {@link #D}: Main seamless loop {@code A -> B -> C -> D -> A}.</li>
 *   <li>{@link #TUNNEL_ENTER}: Seamless transition from {@code B}'s exit profile into the mountain tunnel portal.</li>
 *   <li>{@link #TUNNEL_BODY}: Enclosed lit Create railway tunnel bore (single or dual-track passing clearance).</li>
 *   <li>{@link #TUNNEL_EXIT}: Seamless transition emerging from the tunnel exit portal into {@code C}'s entry profile.</li>
 * </ul>
 *
 * <p>Each segment is generated in {@code appletrain:scenery} with a 1-chunk halo padding on both
 * West ({@code -X}) and East ({@code +X}) ends so cross-seam ambient occlusion, lighting, and fluid
 * meshing are seamless. Only the active interior chunks ({@link #activeChunksX()}) are displayed.
 */
public enum ScenerySegmentKind {
    A("A", 10, true, 0),
    B("B", 10, true, 12),
    C("C", 10, true, 24),
    D("D", 10, false, 0),
    TUNNEL_ENTER("T_IN", 6, false, 12),
    TUNNEL_BODY("T_MID", 10, false, 20),
    TUNNEL_EXIT("T_OUT", 6, false, 32);

    /** Number of Z chunks per segment strip (-5 .. +5 around chunk Z=0 -> 11 chunks = 176 blocks wide). */
    public static final int HALF_CHUNKS_Z = 5;
    public static final int TOTAL_CHUNKS_Z = HALF_CHUNKS_Z * 2 + 1; // 11 chunks = 176 blocks
    public static final int HALO_CHUNKS_X = 1;

    /** Baseloop length in blocks for A + B + C + D (4 * 160 = 640 blocks). */
    public static final int MAIN_SEGMENT_BLOCKS = 10 * 16; // 160
    public static final int LOOP_CYCLE_BLOCKS = 4 * MAIN_SEGMENT_BLOCKS; // 640

    private final String shortName;
    private final int activeChunksX;
    private final boolean northStagingBand;
    private final int stageSlotOffsetX;

    ScenerySegmentKind(String shortName, int activeChunksX, boolean northStagingBand, int stageSlotOffsetX) {
        this.shortName = shortName;
        this.activeChunksX = activeChunksX;
        this.northStagingBand = northStagingBand;
        this.stageSlotOffsetX = stageSlotOffsetX;
    }

    public String shortName() {
        return shortName;
    }

    /** Number of visible interior X chunks (excluding the 2 halo chunks). */
    public int activeChunksX() {
        return activeChunksX;
    }

    /** Total generated X chunks including 1 West halo chunk + active chunks + 1 East halo chunk. */
    public int totalGeneratedChunksX() {
        return activeChunksX + 2 * HALO_CHUNKS_X;
    }

    /** Visible segment length in blocks along X. */
    public int lengthBlocks() {
        return activeChunksX * 16;
    }

    public boolean isTunnelRelated() {
        return this == TUNNEL_ENTER || this == TUNNEL_BODY || this == TUNNEL_EXIT;
    }

    /** True if mounted in the North staging band (-Z); false if mounted in the South staging band (+Z). */
    public boolean northStagingBand() {
        return northStagingBand;
    }

    /**
     * Relative X chunk start of the West halo chunk relative to {@code anchorChunkX}.
     * North band holds A(12), B(12), C(12) = 36 chunks spanning {@code [-18, +17]}.
     * South band holds D(12), T_IN(8), T_MID(12), T_OUT(8) = 40 chunks spanning {@code [-20, +19]}.
     */
    public int stageHaloStartRelChunkX() {
        int bandStart = northStagingBand ? -18 : -20;
        return bandStart + stageSlotOffsetX;
    }

    public int stageActiveStartRelChunkX() {
        return stageHaloStartRelChunkX() + HALO_CHUNKS_X;
    }

    /** Center Z chunk offset of this segment's staging band relative to {@code anchorChunkZ}. */
    public int stageBandCenterRelChunkZ() {
        return northStagingBand ? -11 : 11;
    }
}
