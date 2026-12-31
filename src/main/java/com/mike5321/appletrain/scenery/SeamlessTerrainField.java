package com.mike5321.appletrain.scenery;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla 1.18+ multi-noise spline + FastNoiseLite domain-warped cylindrical terrain field.
 *
 * <p>Longitudinal coordinate {@code s in [0, 640)} maps onto a circle {@code (u(s), v(s))}
 * of circumference 640 blocks in 3D gradient-noise space:
 * <pre>
 *   u(s) = R * cos(2*pi * s / 640),  v(s) = R * sin(2*pi * s / 640),  R = 640 / (2*pi)
 * </pre>
 * Instead of enclosing the railway inside two symmetric walls, left ({@code -Z}) and right
 * ({@code +Z}) banks evaluate asymmetric Continentalness, Erosion, and Peaks-and-Valleys splines
 * so the train journeys through open flower-meadow plains, cherry-blossom terraced valleys,
 * vast island-dotted fjord lakes crossed on Create steel truss bridges, old-growth spruce taiga,
 * wide U-shaped glacial valleys with distant jagged snow peaks, and deep river gorges with
 * multi-tier split-stream waterfalls.
 */
public final class SeamlessTerrainField {
    /** Canonical lake, fjord, and canyon river water level relative to {@link TrainEnvelope#SCENERY_RAIL_Y}. */
    public static final int WATER_REL_Y = -16;
    /** Longitudinal boundary coordinate where B meets C (and where the optional tunnel branches). */
    public static final double BC_SEAM_S = 320.0;

    private static final double LOOP_LEN = ScenerySegmentKind.LOOP_CYCLE_BLOCKS; // 640.0
    private static final double RADIUS = LOOP_LEN / (2.0 * Math.PI); // ~101.859

    public enum BiomeZone {
        ALPINE_SNOW,
        WATERFALL_GORGE,
        FJORD_LAKE,
        MEADOW_PLAINS,
        CHERRY_GROVE,
        OLD_GROWTH_TAIGA
    }

    public enum BridgeStyle {
        EMBANKMENT,
        STONE_ARCH_VIADUCT,
        STEEL_TRUSS
    }

    /**
     * Seed-generated 3-tier natural mountain waterfall fed by an upper cirque tarn, splitting
     * around a mid-cliff boulder crag into twin foaming cascades and a wide turquoise plunge pool.
     */
    public record WaterfallSource(
            double loopS,
            int side,          // -1 = North cliff (-Z), +1 = South cliff (+Z)
            int lipRelZ,       // upper cliff lip Z relative to train centerline
            int lipRelY,       // upper tarn overflow lip Y relative to railY
            int halfWidth,     // base half-width of the upper cascade along X
            int poolRadius,    // lower plunge pool radius
            boolean splitCrag  // true if a protruding mid-cliff boulder splits Tier 2 into twin streams
    ) {}

    public record ColumnSample(
            int surfaceRelY,
            int naturalRelY,
            BiomeZone biome,
            BridgeStyle bridgeStyle,
            double snowiness,
            double ruggedness,
            int soilMix,
            int stratumShift,
            boolean viaductZone,
            boolean tunnelRoofed,
            int tunnelRockTopRelY,
            double portalCutWeight,
            boolean waterfallChannel,
            int waterfallWaterTopRelY,
            double waterfallFoam,
            boolean waterfallSprayZone
    ) {}

    private final long seed;
    private final TrainEnvelope envelope;
    private final int lakeChirality; // +1 or -1: which side opens into the vast Fjord Lake in D/A/B transitions
    private final List<WaterfallSource> waterfalls;
    private final double reliefScaleY;
    private final ColumnSample[] tunnelBase = new ColumnSample[ScenerySegmentKind.TOTAL_CHUNKS_Z * 16];
    private final List<Island> islands;

    private record Island(double s, double z, double major, double minor, double height, double cos, double sin) {}

    public SeamlessTerrainField(long seed, TrainEnvelope envelope) {
        this.seed = seed;
        this.envelope = envelope;
        this.lakeChirality = hashUnit(8) < 0.5 ? -1 : 1;
        // Taller observation decks look over the foreground. Raise the middle distance gently,
        // without scaling the waterline, the rail datum or the embankment.
        this.reliefScaleY = Mth.clamp(1.0 + (envelope.trainHeight() - 8) * 0.04, 0.85, 1.35);
        this.waterfalls = planWaterfalls();
        this.islands = planIslands();
        // All three tunnel pieces blend against the same B/C cross-section.
        for (int i = 0; i < tunnelBase.length; i++) {
            tunnelBase[i] = sampleOpenLoop(BC_SEAM_S, i - tunnelBase.length / 2);
        }
    }

    public long seed() {
        return seed;
    }

    public TrainEnvelope envelope() {
        return envelope;
    }

    public List<WaterfallSource> waterfalls() {
        return waterfalls;
    }

    /**
     * Maps {@code (segment, localBlockX)} — where {@code localBlockX} may be in {@code [-16, len + 16)}
     * for 1-chunk West/East halos — to a full column sample at {@code relZ} (relative to {@code centerZ}).
     */
    public ColumnSample sampleSegmentColumn(ScenerySegmentKind segment, int localBlockX, int relZ) {
        int segLen = segment.lengthBlocks();
        double progress = segLen - localBlockX;

        return switch (segment) {
            case A -> sampleOpenLoop(0.0 + progress, relZ);
            case B -> sampleOpenLoop(160.0 + progress, relZ);
            case C -> sampleOpenLoop(320.0 + progress, relZ);
            case D -> sampleOpenLoop(480.0 + progress, relZ);
            case TUNNEL_ENTER -> sampleTunnelEnter(progress, relZ);
            case TUNNEL_BODY -> sampleTunnelBody(progress, relZ);
            case TUNNEL_EXIT -> sampleTunnelExit(progress, relZ);
        };
    }

    /** Evaluates the seamless 640-block open landscape loop at arbitrary real {@code s} (periodic mod 640). */
    public ColumnSample sampleOpenLoop(double s, int relZ) {
        double wrappedS = positiveMod(s, LOOP_LEN);
        double angle = (2.0 * Math.PI * wrappedS) / LOOP_LEN;
        double u = RADIUS * Math.cos(angle);
        double v = RADIUS * Math.sin(angle);

        // 1. FastNoiseLite-style 3D periodic domain warping so landforms meander organically
        double warpU = fbm3(u * 0.016, v * 0.016, relZ * 0.014, 2, 41) * 14.0;
        double warpV = fbm3(u * 0.016 + 19.3, v * 0.016 - 11.7, relZ * 0.014, 2, 59) * 14.0;
        double warpZ = fbm3(u * 0.018 - 7.1, v * 0.018 + 23.5, relZ * 0.015, 2, 73) * 11.0;
        double wu = u + warpU;
        double wv = v + warpV;
        double wz = relZ + warpZ;

        int bankSide = relZ < 0 ? -1 : 1;
        int corridorEdge = relZ < 0 ? envelope.mainMinZ() : envelope.mainMaxZ();
        double distFromCorridor = Math.max(0.0, Math.abs(relZ) - Math.abs(corridorEdge));

        // 2. Macro Scenic Chapters around the 640m cylinder:
        //    - Seg A (s ~ 0..160, angle ~ 0..1.57): Old-Growth Taiga & Wide Glacial U-Valley (distant snow peaks on ONE side, open vista on other!)
        //    - Seg B (s ~ 160..320, angle ~ 1.57..3.14): Grand Waterfall Canyon Viaduct & Fjord Mouth
        //    - Seg C (s ~ 320..480, angle ~ 3.14..4.71): Wide-Open Vanilla Flower Meadow Plains (open sky on BOTH sides!)
        //    - Seg D (s ~ 480..640, angle ~ 4.71..6.28): Cherry Blossom Terraced Valley & Vast Island-Dotted Fjord Lake Causeway
        double climateJitter = fbm3(wu * 0.010, wv * 0.010, wz * 0.007, 3, 101) * 0.24;

        double alpineChapter = smoothSector(angle, 0.72, 0.95) + climateJitter * 0.35;
        double gorgeChapter = smoothSector(angle, 2.32, 0.82);
        double meadowChapter = smoothSector(angle, 3.88, 1.05);
        double cherryFjordChapter = smoothSector(angle, 5.35, 1.02);

        // 3. Asymmetric Bank Openness! Prevents "two walls surrounding the train":
        //    - In Meadow Plains (Seg C), BOTH sides stay open low rolling hills!
        //    - In Cherry/Fjord (Seg D) & Fjord-Mouth (early Seg B), one side opens into a vast horizon lake
        //      while the opposite bank rises into scenic cherry terraces or limestone bluffs.
        //    - Even in Alpine (Seg A), near/mid valley (< 38m) stays a wide open U-valley floor, and one bank
        //      is 60% lower foothill pastures while soaring Jagged Peaks tower in the far background!
        double bankBiasNoise = fbm3(wu * 0.012, wv * 0.012, bankSide * 9.5, 2, 137);
        boolean isOpenLakeSide = (bankSide == lakeChirality);

        // Vast Fjord Lake mask: opens one entire bank into open water + crosses under the tracks as a lake bay!
        double fjordAlongLoop = Math.max(
                smoothSector(angle, 5.55, 0.88),
                smoothSector(angle, 1.72, 0.52) * 0.85
        );
        double lateralLakeReach = isOpenLakeSide
                ? quintic((relZ * lakeChirality + 18.0 + 14.0 * bankBiasNoise) / 30.0)
                : quintic((10.0 + 10.0 * bankBiasNoise - Math.abs(relZ)) / 24.0) * 0.65;
        double fjordLakeWeight = Mth.clamp(fjordAlongLoop * lateralLakeReach, 0.0, 1.0);

        // Diagonal Canyon River cutting beneath the viaduct in Segment B
        double diagonalGorgeAngle = angle + (relZ * 0.0038 * -lakeChirality);
        double canyonCore = Math.pow(smoothSector(diagonalGorgeAngle, 2.36, 0.68), 1.45);
        double canyonJitter = fbm3(wu * 0.032, wv * 0.032, wz * 0.024, 2, 202) * 0.14;
        double canyonDepthFactor = Mth.clamp(canyonCore + canyonJitter - 0.10, 0.0, 1.0);

        // 4. Vanilla 1.18+ Multi-Noise Splines: Continentalness, Erosion, and Peaks & Valleys (PV)
        double continental = fbm3(wu * 0.013, wv * 0.013, wz * 0.013, 4, 303); // [-1, 1]
        double erosion = 0.5 + 0.5 * fbm3(wu * 0.020, wv * 0.020, wz * 0.020, 3, 404); // [0, 1], high = flat
        double weirdness = fbm3(wu * 0.024, wv * 0.024, wz * 0.022, 3, 457);
        // Vanilla PV formula: 1 - |3*|w| - 2| mapped to [0, 1] ridges & valleys
        double peaksValleys = Mth.clamp(0.5 + 0.5 * (1.0 - Math.abs(3.0 * Math.abs(weirdness) - 1.35)), 0.0, 1.0);
        double ridged = ridged3(wu * 0.019, wv * 0.019, wz * 0.017, 4, 505);
        double microDetail = fbm3(wu * 0.062, wv * 0.062, wz * 0.062, 3, 606);

        // Vary the distance to each ridge along the loop. Keep the flat track datum independent
        // of the mountains so adding a siding never moves a lake, waterfall or distant summit.
        double spur = Mth.clamp(2.8 * bankBiasNoise + 1.6 * continental, -1.0, 1.0);
        double hillside = distFromCorridor + quintic(distFromCorridor / 18.0) * (12.0 * spur + warpZ);
        double nearHillMask = quintic((distFromCorridor - 2.0) / 17.0);
        double midTerraceMask = quintic((hillside - 15.0) / 34.0);
        double farVistaPeakMask = quintic((hillside - 37.0) / 36.0);

        // Asymmetric mountain suppression: open meadows flatten mountains on both sides;
        // on the open-vista bank, suppress tall cliffs so the passenger gets sweeping horizon views!
        double openMeadowFlatten = Mth.clamp(meadowChapter * 1.15, 0.0, 0.94);
        double asymmetricBankScale = isOpenLakeSide
                ? (0.28 + 0.25 * (1.0 - cherryFjordChapter))
                : (0.85 + 0.30 * Math.max(0.0, bankBiasNoise));
        // In Segment B South (+Z) & North (-Z), ensure dramatic backdrop peaks far behind the waterfalls
        double gorgePeakBoost = gorgeChapter * (bankSide > 0 ? 1.18 : 0.72);
        double reliefScale = Mth.clamp(
                (1.0 - openMeadowFlatten) * Math.max(asymmetricBankScale, gorgePeakBoost) * (1.0 - 0.92 * fjordLakeWeight),
                0.06,
                1.30
        );

        // Rolling foreland, with low saddles between projecting spurs. Suppress the largest
        // spurs on the open bank, preserving sight lines even when the opposite slope is close.
        double rollingBase = -1.5 + microDetail * (1.4 + 2.5 * nearHillMask)
                + nearHillMask * (4.0 + 9.0 * continental - 3.5 * erosion
                + (3.0 + 6.0 * reliefScale) * spur);
        double meadowStream = Math.abs(weirdness + 0.12 * continental);
        double streamMask = quintic((distFromCorridor - 7.0) / 7.0)
                * quintic((meadowChapter - 0.22) / 0.40) * quintic(1.0 - meadowStream / 0.13);
        rollingBase = Mth.lerp(streamMask, rollingBase, Math.min(rollingBase, -6.0 + microDetail));

        // Vanilla Cherry / Highland stepped terraces (natural plateau benches via soft staircase spline!)
        double rawTerraceHeight = (10.0 + 22.0 * peaksValleys * (1.0 - 0.45 * erosion)) * midTerraceMask;
        double terracedMid = softTerrace(rawTerraceHeight, 6.0, 0.42) * reliefScale;

        // Jagged alpine massifs beyond the lower foothills
        double peakPower = Math.pow(ridged, 1.28) * (0.65 + 0.35 * peaksValleys);
        double distantPeaks = (28.0 + 68.0 * peakPower) * farVistaPeakMask * reliefScale;
        if (alpineChapter > 0.0 && !isOpenLakeSide) {
            distantPeaks += 16.0 * alpineChapter * Math.pow(ridged, 1.15) * farVistaPeakMask;
        }

        // A spur jutting into the cherry valley produces a real cutting, with the depth
        // measured before grading. The fjord and canyon can still carve through this ridge.
        double headland = smoothSector(angle + 0.004 * warpZ, 4.94, 0.28);
        double spurRise = headland * (7.0 + 9.0 * continental) * quintic((12.0 - lakeChirality * relZ) / 18.0);
        double rawNatural = rollingBase + (terracedMid + spurRise) * reliefScaleY + distantPeaks;

        // 5. Carve Vast Fjord Lake Basin + Scenic Rocky Pine Islands out in the open water!
        if (fjordLakeWeight > 0.02) {
            double lakeBed = WATER_REL_Y - 5.0 - 8.0 * fjordLakeWeight + 2.5 * microDetail;
            if (isOpenLakeSide && fjordLakeWeight > 0.35 && distFromCorridor > 12) {
                double blend = quintic((fjordLakeWeight - 0.35) / 0.35) * quintic((distFromCorridor - 12) / 10);
                lakeBed = Mth.lerp(blend, lakeBed, islandBed(wrappedS, relZ, lakeBed, microDetail));
            }
            rawNatural = Mth.lerp(quintic(fjordLakeWeight), rawNatural, lakeBed);
        }

        // 6. Carve Diagonal Canyon River Gorge beneath Viaduct (with river gravel bars & terraced banks)
        if (canyonDepthFactor > 0.01) {
            double riverChannel = Math.cos(Math.min(Math.PI, Math.abs(relZ - 6.0 * warpU * 0.1) / 36.0 * Math.PI));
            double riverFocus = 0.72 + 0.28 * Math.max(0.0, riverChannel);
            double canyonCut = canyonDepthFactor * riverFocus * (23.0 + 8.0 * (0.5 + 0.5 * microDetail))
                    * (1.0 - 0.62 * farVistaPeakMask);
            rawNatural -= canyonCut;
        }

        // 7. Architect-Grade 3-Tier Natural Split-Stream Waterfalls, Upper Cirque Tarns & Plunge Pools!
        boolean inWaterfall = false;
        boolean sprayZone = false;
        int waterfallTopY = Integer.MIN_VALUE;
        double waterfallFoam = 0.0;

        for (WaterfallSource wf : waterfalls) {
            double ds = circularDelta(wrappedS, wf.loopS, LOOP_LEN);
            double absDs = Math.abs(ds);
            if (absDs > wf.poolRadius + 22 || bankSide != wf.side) {
                continue;
            }
            int absZ = Math.abs(relZ);
            int lipAbsZ = Math.abs(wf.lipRelZ);
            int minSafeAbsZ = Math.abs(corridorEdge) + 6;

            // Meandering stream centerline shift along X as Z moves back into the upper mountain tarn
            double meanderShift = Math.sin((absZ - lipAbsZ) * 0.19 + wf.loopS * 0.07) * 2.2;
            double streamDs = ds - meanderShift;
            double absStreamDs = Math.abs(streamDs);

            // A) Horseshoe Cirque Mountain Backdrop & Upper Alpine Tarn feeding the waterfall
            if (absZ >= lipAbsZ - 2) {
                double cirqueEnv = quintic(1.0 - Math.min(1.0, absDs / (wf.poolRadius + 20.0)));
                double tarnChannel = quintic(1.0 - Math.min(1.0, absStreamDs / (wf.halfWidth + 4.5)));
                if (cirqueEnv > 0.01) {
                    double amphitheaterRim = wf.lipRelY + 12.0 + 24.0 * ridged
                            + 12.0 * quintic((absZ - lipAbsZ) / 20.0);
                    double tarnBed = wf.lipRelY - 3.2 + 2.0 * quintic(Math.max(0.0, absZ - (lipAbsZ + 14.0)) / 14.0);
                    double sculptedUpper = Mth.lerp(tarnChannel, Math.max(rawNatural, amphitheaterRim), tarnBed);
                    rawNatural = Mth.lerp(cirqueEnv, rawNatural, Math.max(rawNatural * 0.55, sculptedUpper));
                }
            }

            // B) 3-Tier Stepped Cascade Profile from (lipAbsZ + 1) outward to Plunge Pool at (lipAbsZ - 10):
            //    Tier 1 (Upper drop):   absZ in [lipAbsZ - 2 .. lipAbsZ + 1]  -> drops from lipRelY to midUpperY
            //    Mid-Upper Pool/Crag:   absZ in [lipAbsZ - 5 .. lipAbsZ - 2]  -> shelf at midUpperY with central splitter crag!
            //    Tier 2 (Twin streams): absZ in [lipAbsZ - 7 .. lipAbsZ - 5]  -> drops from midUpperY to midLowerY
            //    Tier 3 (Lower fan):    absZ in [lipAbsZ - 10 .. lipAbsZ - 7] -> drops from midLowerY into WATER_REL_Y plunge pool
            int dropSpan = wf.lipRelY - WATER_REL_Y;
            int midUpperY = WATER_REL_Y + (int) Math.round(dropSpan * 0.60);
            int midLowerY = WATER_REL_Y + (int) Math.round(dropSpan * 0.27);

            // Wet mossy cliff spray halo surrounding the cascade
            if (absZ >= lipAbsZ - 13 && absZ <= lipAbsZ + 10 && absStreamDs <= wf.halfWidth + 6.5) {
                sprayZone = true;
            }

            // Upper mountain tarn water pool behind the brink
            if (absZ >= lipAbsZ + 1 && absZ <= lipAbsZ + 13 && absStreamDs <= wf.halfWidth + 1.5) {
                inWaterfall = true;
                rawNatural = Math.min(rawNatural, wf.lipRelY - 2.5);
                waterfallTopY = Math.max(waterfallTopY, wf.lipRelY);
            }

            // Tier 1: Overhanging upper veil leaping into mid-upper basin
            if (absZ >= lipAbsZ - 2 && absZ <= lipAbsZ && absStreamDs <= wf.halfWidth + 0.4) {
                inWaterfall = true;
                double t1 = Mth.clamp((absZ - (lipAbsZ - 2.0)) / 2.5, 0.0, 1.0);
                // Recessed wet rock undercut behind the upper curtain so water is not glued flat to a wall!
                double undercutRock = midUpperY - 2.0 + t1 * (wf.lipRelY - midUpperY - 2.0);
                rawNatural = Math.min(rawNatural, undercutRock);
                int topW = (int) Math.round(Mth.lerp(Math.pow(t1, 0.65), midUpperY + 2, wf.lipRelY));
                waterfallTopY = Math.max(waterfallTopY, topW);
                if (absZ == lipAbsZ - 2) {
                    waterfallFoam = Math.max(waterfallFoam, 0.78);
                }
            }

            // Mid-Upper Ledge Pool + Protruding Mossy Splitter Boulder (分水奇石 -> 双股叠瀑!)
            if (absZ >= lipAbsZ - 5 && absZ < lipAbsZ - 2 && absZ >= minSafeAbsZ) {
                double wideHalf = wf.halfWidth + 2.2;
                boolean hitSplitterCrag = wf.splitCrag && absStreamDs <= 1.35 && absZ <= lipAbsZ - 3;
                if (hitSplitterCrag) {
                    // Central mossy boulder island protruding above the mid-cliff cascade!
                    rawNatural = Math.max(rawNatural, midUpperY + 3.0 + 1.5 * ridged);
                    waterfallFoam = Math.max(waterfallFoam, 0.55);
                } else if (absStreamDs <= wideHalf) {
                    inWaterfall = true;
                    rawNatural = Math.min(rawNatural, midUpperY - 2.0);
                    waterfallTopY = Math.max(waterfallTopY, midUpperY);
                    if (absStreamDs <= 2.3 && wf.splitCrag) {
                        waterfallFoam = Math.max(waterfallFoam, 0.65);
                    }
                }
            }

            // Tier 2: Twin braided cascades pouring around the splitter crag down to midLowerY
            if (absZ >= lipAbsZ - 7 && absZ < lipAbsZ - 5 && absZ >= minSafeAbsZ) {
                double wideHalf = wf.halfWidth + 2.5;
                boolean dryCenterRib = wf.splitCrag && absStreamDs < 0.95;
                if (dryCenterRib) {
                    rawNatural = Math.max(Math.min(rawNatural, midUpperY + 1.0), midLowerY + 2.0);
                } else if (absStreamDs <= wideHalf) {
                    inWaterfall = true;
                    double t2 = Mth.clamp((absZ - (lipAbsZ - 7.0)) / 2.0, 0.0, 1.0);
                    rawNatural = Math.min(rawNatural, midLowerY - 2.0 + t2 * (midUpperY - midLowerY - 1.0));
                    waterfallTopY = Math.max(waterfallTopY, (int) Math.round(Mth.lerp(t2, midLowerY + 1, midUpperY)));
                    if (absZ == lipAbsZ - 7) {
                        waterfallFoam = Math.max(waterfallFoam, 0.85);
                    }
                }
            }

            // Tier 3: Wide fanning lower cascade apron crashing into the Turquoise Plunge Pool
            if (absZ >= lipAbsZ - 10 && absZ < lipAbsZ - 7 && absZ >= minSafeAbsZ) {
                double fanHalf = wf.halfWidth + 3.2;
                if (absStreamDs <= fanHalf) {
                    inWaterfall = true;
                    double t3 = Mth.clamp((absZ - (lipAbsZ - 10.0)) / 3.0, 0.0, 1.0);
                    rawNatural = Math.min(rawNatural, WATER_REL_Y - 3.0 + t3 * (midLowerY - WATER_REL_Y));
                    waterfallTopY = Math.max(waterfallTopY, (int) Math.round(Mth.lerp(t3, WATER_REL_Y + 2, midLowerY)));
                    if (absZ <= lipAbsZ - 9) {
                        waterfallFoam = Math.max(waterfallFoam, 1.0);
                    }
                }
            }

            // Wide Lower Plunge Pool & Outflow Channel connecting seamlessly to the canyon river / fjord lake
            int poolCenterAbsZ = Math.max(minSafeAbsZ + 3, lipAbsZ - 12);
            double poolDist = Math.hypot(ds * 0.88, absZ - poolCenterAbsZ);
            if (poolDist <= wf.poolRadius && absZ >= minSafeAbsZ) {
                double poolShape = quintic(1.0 - poolDist / wf.poolRadius);
                double targetPoolBed = WATER_REL_Y - 2.0 - 5.5 * poolShape;
                rawNatural = Mth.lerp(poolShape * 0.94, rawNatural, Math.min(rawNatural, targetPoolBed));
                if (poolDist <= wf.halfWidth + 4.2 && Math.abs(absZ - (lipAbsZ - 10)) <= 2) {
                    waterfallFoam = Math.max(waterfallFoam, 0.92 * (1.0 - Math.abs(absZ - (lipAbsZ - 10)) / 2.6));
                }
            }
            // Outflow creek from plunge pool toward corridor river/lake
            if (absZ < poolCenterAbsZ && absZ >= minSafeAbsZ - 2 && absDs <= wf.halfWidth + 4.5) {
                double creek = quintic(1.0 - absDs / (wf.halfWidth + 4.5));
                rawNatural = Mth.lerp(creek * 0.85, rawNatural, Math.min(rawNatural, WATER_REL_Y - 3.5));
            }
        }

        int naturalY = (int) Math.round(rawNatural);

        // 8. Keep the original grade for surveying, then ease cut slopes into the main line.
        int surfaceY = naturalY;
        int shoulderLimit = Math.clamp(5 + Math.max(0, naturalY) / 2, 5, 12);
        if (relZ >= envelope.mainMinZ() - shoulderLimit && relZ <= envelope.mainMaxZ() + shoulderLimit) {
            if (relZ >= envelope.mainMinZ() && relZ <= envelope.mainMaxZ()) {
                surfaceY = Math.min(-1, naturalY);
            } else {
                double t = (Math.abs(relZ) - Math.abs(corridorEdge)) / (double) shoulderLimit;
                int maxAllowed = (int) Math.round(Mth.lerp(quintic(t), -1.0, Math.max(-1.0, naturalY)));
                surfaceY = Math.min(naturalY, maxAllowed);
            }
        }

        boolean overSpan = (relZ >= envelope.mainMinZ() - 2 && relZ <= envelope.mainMaxZ() + 2 && naturalY < -4)
                || canyonDepthFactor > 0.22
                || fjordLakeWeight > 0.35;

        BridgeStyle bridgeStyle;
        if (!overSpan) {
            bridgeStyle = BridgeStyle.EMBANKMENT;
        } else if (fjordLakeWeight > 0.28 || (meadowChapter > 0.40 && canyonDepthFactor < 0.25)) {
            bridgeStyle = BridgeStyle.STEEL_TRUSS;
        } else {
            bridgeStyle = BridgeStyle.STONE_ARCH_VIADUCT;
        }

        // 9. Classify Vanilla + Create BiomeZone for rich surface blocks & vegetation
        BiomeZone zone;
        if (canyonDepthFactor > 0.28 || inWaterfall || sprayZone) {
            zone = BiomeZone.WATERFALL_GORGE;
        } else if (fjordLakeWeight > 0.32) {
            zone = BiomeZone.FJORD_LAKE;
        } else if (meadowChapter > 0.44) {
            zone = BiomeZone.MEADOW_PLAINS;
        } else if (cherryFjordChapter > 0.42 && !isOpenLakeSide) {
            zone = BiomeZone.CHERRY_GROVE;
        } else if (alpineChapter > 0.42 && (surfaceY > 24 || (!isOpenLakeSide && distFromCorridor > 30))) {
            zone = BiomeZone.ALPINE_SNOW;
        } else {
            zone = BiomeZone.OLD_GROWTH_TAIGA;
        }

        double snowLine = 42.0 - 24.0 * Math.max(0.0, alpineChapter);
        double altitudeSnow = Mth.clamp((surfaceY - snowLine) / 16.0, 0.0, 1.0);
        double valleyFrost = (zone == BiomeZone.ALPINE_SNOW && alpineChapter > 0.58) ? 0.62 : 0.0;
        double snowiness = (zone == BiomeZone.MEADOW_PLAINS || zone == BiomeZone.CHERRY_GROVE)
                ? Mth.clamp((surfaceY - 54.0) / 16.0, 0.0, 1.0)
                : Mth.clamp(Math.max(valleyFrost, altitudeSnow), 0.0, 1.0);

        return new ColumnSample(
                surfaceY,
                naturalY,
                zone,
                bridgeStyle,
                snowiness,
                ridged,
                surfaceMix((int) wrappedS, relZ),
                rockOffset((int) wrappedS, relZ),
                overSpan,
                false,
                surfaceY,
                0.0,
                inWaterfall,
                waterfallTopY,
                waterfallFoam,
                sprayZone
        );
    }

    /** Meter coordinate shared by soil, rock and flora on either side of a seam. */
    public static int surfaceCoordinate(ScenerySegmentKind segment, int x) {
        int progress = segment.lengthBlocks() - x;
        int s = switch (segment) {
            case A -> progress;
            case B -> 160 + progress;
            case C -> 320 + progress;
            case D -> 480 + progress;
            case TUNNEL_ENTER -> 320 + progress;
            case TUNNEL_BODY -> 416 + progress;
            case TUNNEL_EXIT -> 320 - x;
        };
        return Math.floorMod(s, ScenerySegmentKind.LOOP_CYCLE_BLOCKS);
    }

    /** Sample once per XZ column. The two horizontal axes wrap over the 640 m ring. */
    public int surfaceMix(int s, int z) {
        double angle = s / RADIUS;
        double u = RADIUS * Math.cos(angle), v = RADIUS * Math.sin(angle);
        double patches = gradientNoise3(u / 19, v / 19, z / 19.0, 911);
        double clumps = gradientNoise3(u / 6, v / 6, z / 6.0, 919);
        double grit = hashUnit(s * 7919L + z * 313L + 929) - 0.5;
        return Mth.clamp(Mth.floor(4 + 9 * patches + 5 * clumps + 2 * grit), 0, 7);
    }

    public int rockOffset(int s, int z) {
        double angle = s / RADIUS;
        return (int) Math.round(9 * gradientNoise3(RADIUS * Math.cos(angle) / 46,
                RADIUS * Math.sin(angle) / 46, z / 38.0, 937) + z * 0.16);
    }

    private List<Island> planIslands() {
        // Leave clear water between the islands and the bridge, including on wide dual-track runs.
        int edge = lakeChirality > 0 ? envelope.maxCorridorRelZ() : -envelope.minCorridorRelZ();
        List<Island> result = new ArrayList<>();
        double[] centers = {562, 539, 586, 574};
        double[] depths = {65, 52, 69, 37};
        double[] radii = {10, 5, 6, 2.5};
        for (int i = 0; i < centers.length; i++) {
            long k = 1001L + i * 8L;
            double minor = radii[i] * (0.86 + 0.18 * hashUnit(k));
            double major = minor * (1.16 + 0.28 * hashUnit(k + 1));
            double z = Math.max(edge + 21 + minor, depths[i] + 7 * hashUnit(k + 2) - 3.5);
            if (z + major > 85 || (i == 3 && z > 48)) continue;
            double s = centers[i] + 6 * hashUnit(k + 3) - 3;
            double angle = (hashUnit(k + 4) - 0.5) * 1.6;
            double height = minor * (0.55 + 0.17 * hashUnit(k + 5));
            result.add(new Island(s, lakeChirality * z, major, minor, height, Math.cos(angle), Math.sin(angle)));
        }
        return List.copyOf(result);
    }

    private double islandBed(double s, int z, double bed, double detail) {
        for (Island island : islands) {
            double ds = circularDelta(s, island.s, LOOP_LEN), dz = z - island.z;
            if (Math.abs(ds) > island.major * 2 || Math.abs(dz) > island.major * 2) continue;
            double a = (ds * island.cos + dz * island.sin) / island.major;
            double b = (dz * island.cos - ds * island.sin) / island.minor;
            double r = Math.sqrt(a * a + b * b) * (1.0 + 0.22 * detail);
            // A rounded summit, a shore at r=1, and a shallow submerged shelf before the drop.
            double relief = island.height * (1.0 - r * r) / (1.0 + 0.5 * r * r);
            double floor = Mth.lerp(quintic((r - 1.12) / 0.65), WATER_REL_Y + relief, bed);
            bed = Math.max(bed, floor);
        }
        return bed;
    }

    /** Smooth raised-cosine sector bump centered at {@code centerAngle} with half-width {@code halfWidthRad}. */
    private static double smoothSector(double angle, double centerAngle, double halfWidthRad) {
        double d = angle - centerAngle;
        while (d > Math.PI) d -= 2.0 * Math.PI;
        while (d < -Math.PI) d += 2.0 * Math.PI;
        double norm = Math.abs(d) / halfWidthRad;
        if (norm >= 1.0) return 0.0;
        return 0.5 * (1.0 + Math.cos(Math.PI * norm));
    }

    /** Soft plateau/terrace transfer function creating natural Vanilla hillside benches instead of uniform cones. */
    private static double softTerrace(double height, double stepHeight, double flatness) {
        if (height <= 0.0) return 0.0;
        double cell = height / stepHeight;
        double idx = Math.floor(cell);
        double frac = cell - idx;
        double shaped = Mth.lerp(flatness, frac, quintic((frac - 0.18) / 0.64));
        return (idx + shaped) * stepHeight;
    }

    private ColumnSample tunnelBase(int relZ) {
        int index = relZ + tunnelBase.length / 2;
        return index >= 0 && index < tunnelBase.length ? tunnelBase[index] : sampleOpenLoop(BC_SEAM_S, relZ);
    }

    private ColumnSample sampleTunnelEnter(double progress, int relZ) {
        if (progress <= 0.0) {
            return sampleOpenLoop(BC_SEAM_S + progress, relZ);
        }
        ColumnSample base = tunnelBase(relZ);
        double approachAlpha = quintic(progress / 72.0);
        boolean roofed = progress >= 72.0;

        return blendIntoTunnelMountain(base, progress, approachAlpha, roofed, relZ, 717);
    }

    private ColumnSample sampleTunnelBody(double progress, int relZ) {
        ColumnSample base = tunnelBase(relZ);
        return blendIntoTunnelMountain(base, 96.0 + progress, 1.0, true, relZ, 717);
    }

    private ColumnSample sampleTunnelExit(double progress, int relZ) {
        int len = ScenerySegmentKind.TUNNEL_EXIT.lengthBlocks(); // 96
        if (progress >= len) {
            return sampleOpenLoop(BC_SEAM_S + (progress - len), relZ);
        }
        ColumnSample base = tunnelBase(relZ);
        double exitAlpha = 1.0 - quintic((progress - 24.0) / (len - 24.0));
        boolean roofed = progress <= 24.0;

        return blendIntoTunnelMountain(base, 256.0 + progress, exitAlpha, roofed, relZ, 717);
    }

    private ColumnSample blendIntoTunnelMountain(
            ColumnSample base,
            double tunnelCoord,
            double alpha,
            boolean roofed,
            int relZ,
            int salt
    ) {
        int minCorr = envelope.mainMinZ();
        int maxCorr = envelope.mainMaxZ();
        boolean inCorridor = relZ >= minCorr - 2 && relZ <= maxCorr + 2;

        double ridgeNoise = ridged3(tunnelCoord * 0.025, relZ * 0.022, 1.7, 3, salt);
        double detailNoise = fbm3(tunnelCoord * 0.06, relZ * 0.06, 3.1, 2, salt + 19);
        int targetMountainTop = envelope.clearanceHeight() + 24
                + (int) Math.round(26.0 * ridgeNoise + 6.0 * detailNoise + 0.30 * Math.abs(relZ));

        if (roofed) {
            int rockTop = Math.max(base.surfaceRelY(), targetMountainTop);
            return new ColumnSample(
                    inCorridor ? -1 : rockTop,
                    rockTop,
                    base.biome(),
                    BridgeStyle.EMBANKMENT,
                    Mth.clamp((rockTop - 38.0) / 18.0, base.snowiness(), 1.0),
                    Math.max(base.ruggedness(), ridgeNoise),
                    base.soilMix(),
                    base.stratumShift() + (int) Math.round(5 * detailNoise),
                    false,
                    true,
                    rockTop,
                    1.0,
                    false,
                    Integer.MIN_VALUE,
                    0.0,
                    false
            );
        }

        int blendedSurface;
        if (inCorridor) {
            blendedSurface = (int) Math.round(Mth.lerp(alpha, base.surfaceRelY(), -1.0));
        } else {
            double distOut = relZ < minCorr ? (minCorr - 2 - relZ) : (relZ - (maxCorr + 2));
            double cutWidth = Math.clamp(14.0 + envelope.clearanceHeight() * 0.55, 17.0, 32.0);
            double wallRise = quintic((distOut + 7.0 * alpha) / cutWidth);
            double spurTarget = -1.0 + wallRise * (targetMountainTop + 1.0);
            blendedSurface = (int) Math.round(Mth.lerp(alpha, base.surfaceRelY(), Math.max(base.surfaceRelY(), spurTarget)));
        }

        return new ColumnSample(
                blendedSurface,
                blendedSurface,
                base.biome(),
                alpha < 0.45 ? base.bridgeStyle() : BridgeStyle.EMBANKMENT,
                Mth.clamp(Math.max(base.snowiness(), (blendedSurface - 40.0) / 18.0), 0.0, 1.0),
                Mth.lerp(alpha, base.ruggedness(), Math.max(base.ruggedness(), ridgeNoise)),
                base.soilMix(),
                base.stratumShift() + (int) Math.round(5 * alpha * detailNoise),
                base.viaductZone() && alpha < 0.45,
                false,
                blendedSurface,
                alpha,
                alpha < 0.15 && base.waterfallChannel(),
                base.waterfallWaterTopRelY(),
                alpha < 0.15 ? base.waterfallFoam() : 0.0,
                alpha < 0.25 && base.waterfallSprayZone()
        );
    }

    /** 3D overhang density evaluation so rugged distant crags and coastal bluffs gain natural rock ledges. */
    public boolean hasCliffOverhang(ScenerySegmentKind segment, int localX, int relY, int relZ, ColumnSample col) {
        if (col.tunnelRoofed() || col.waterfallChannel() || relY <= 10 || relY > col.surfaceRelY() + 6) {
            return false;
        }
        int corridorBuffer = (relZ < 0 ? Math.abs(envelope.mainMinZ()) : envelope.mainMaxZ()) + 20;
        if (Math.abs(relZ) < corridorBuffer || col.ruggedness() < 0.56) {
            return false;
        }
        double s = switch (segment) {
            case A -> segment.lengthBlocks() - localX;
            case B -> 160.0 + (segment.lengthBlocks() - localX);
            case C -> 320.0 + (segment.lengthBlocks() - localX);
            case D -> 480.0 + (segment.lengthBlocks() - localX);
            default -> BC_SEAM_S;
        };
        double angle = (2.0 * Math.PI * positiveMod(s, LOOP_LEN)) / LOOP_LEN;
        double u = RADIUS * Math.cos(angle);
        double v = RADIUS * Math.sin(angle);
        double density3d = fbm3(u * 0.055 + relY * 0.031, v * 0.055 - relY * 0.027, relZ * 0.055, 2, 808);
        double heightFade = 1.0 - (relY - col.surfaceRelY()) / 7.0;
        return density3d * col.ruggedness() * heightFade > 0.38;
    }

    private List<WaterfallSource> planWaterfalls() {
        List<WaterfallSource> list = new ArrayList<>(4);
        int corrSouth = envelope.mainMaxZ();
        int corrNorth = Math.abs(envelope.mainMinZ());

        // 1. Signature Grand 3-Tier Split-Stream Waterfall in Segment B's canyon (South amphitheater)
        double mainSouthS = 226.0 + 24.0 * (hashUnit(11) - 0.5);
        int southLipZ = Math.min(62, Math.max(corrSouth + 26, 42 + (int) (hashUnit(12) * 10)));
        int southLipY = 42 + (int) (hashUnit(13) * 16); // 42..58m above rail, cascading in 3 tiers!
        list.add(new WaterfallSource(mainSouthS, 1, southLipZ, southLipY, 4 + (int) (hashUnit(14) * 2), 15, true));

        // 2. Staggered Secondary Gorge Cascade further down Segment B on the opposite North cliff
        double northGorgeS = 272.0 + 18.0 * (hashUnit(21) - 0.5);
        int northLipZ = -Math.min(62, Math.max(corrNorth + 26, 42 + (int) (hashUnit(22) * 10)));
        int northLipY = 34 + (int) (hashUnit(23) * 14);
        list.add(new WaterfallSource(northGorgeS, -1, northLipZ, northLipY, 3 + (int) (hashUnit(24) * 2), 12, true));

        // 3. Coastal Bluff Cascade pouring opposite the Fjord Lake in Segment D / A transition
        double coastalS = 562.0 + 28.0 * (hashUnit(31) - 0.5);
        int bluffSide = -lakeChirality;
        int baseEdge = bluffSide > 0 ? corrSouth : corrNorth;
        int bluffLipZ = bluffSide * Math.min(64, Math.max(baseEdge + 28, 44 + (int) (hashUnit(33) * 10)));
        int bluffLipY = 32 + (int) (hashUnit(34) * 14);
        list.add(new WaterfallSource(coastalS, bluffSide, bluffLipZ, bluffLipY, 3, 12, false));

        return List.copyOf(list);
    }

    // --- High-quality deterministic 3D gradient / FBM / Ridged-Multifractal noise ---

    private double fbm3(double x, double y, double z, int octaves, int channel) {
        double sum = 0.0;
        double amp = 0.55;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * gradientNoise3(x * freq, y * freq, z * freq, channel + i * 37);
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / norm;
    }

    private double ridged3(double x, double y, double z, int octaves, int channel) {
        double sum = 0.0;
        double amp = 0.55;
        double freq = 1.0;
        double weight = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            double n = 1.0 - Math.abs(gradientNoise3(x * freq, y * freq, z * freq, channel + i * 53));
            n = n * n * weight;
            weight = Mth.clamp(n * 1.6, 0.15, 1.0);
            sum += n * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2.07;
        }
        return Mth.clamp(sum / norm, 0.0, 1.0);
    }

    private double gradientNoise3(double x, double y, double z, int salt) {
        int ix = Mth.floor(x);
        int iy = Mth.floor(y);
        int iz = Mth.floor(z);
        double fx = x - ix;
        double fy = y - iy;
        double fz = z - iz;
        double ux = quintic(fx);
        double uy = quintic(fy);
        double uz = quintic(fz);

        double n000 = gradDot(ix, iy, iz, fx, fy, fz, salt);
        double n100 = gradDot(ix + 1, iy, iz, fx - 1, fy, fz, salt);
        double n010 = gradDot(ix, iy + 1, iz, fx, fy - 1, fz, salt);
        double n110 = gradDot(ix + 1, iy + 1, iz, fx - 1, fy - 1, fz, salt);
        double n001 = gradDot(ix, iy, iz + 1, fx, fy, fz - 1, salt);
        double n101 = gradDot(ix + 1, iy, iz + 1, fx - 1, fy, fz - 1, salt);
        double n011 = gradDot(ix, iy + 1, iz + 1, fx, fy - 1, fz - 1, salt);
        double n111 = gradDot(ix + 1, iy + 1, iz + 1, fx - 1, fy - 1, fz - 1, salt);

        double nx00 = Mth.lerp(ux, n000, n100);
        double nx10 = Mth.lerp(ux, n010, n110);
        double nx01 = Mth.lerp(ux, n001, n101);
        double nx11 = Mth.lerp(ux, n011, n111);
        double nxy0 = Mth.lerp(uy, nx00, nx10);
        double nxy1 = Mth.lerp(uy, nx01, nx11);
        return Mth.clamp(Mth.lerp(uz, nxy0, nxy1) * 1.15, -1.0, 1.0);
    }

    private double gradDot(int ix, int iy, int iz, double dx, double dy, double dz, int salt) {
        long h = seed ^ (ix * 0x9E3779B97F4A7C15L) ^ (iy * 0xBF58476D1CE4E5B9L)
                ^ (iz * 0x94D049BB133111EBL) ^ (salt * 0x2545F4914F6CDD1DL);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        int g = (int) ((h ^ (h >>> 31)) & 15L);
        double u = g < 8 ? dx : dy;
        double v = g < 4 ? dy : (g == 12 || g == 14 ? dx : dz);
        return (((g & 1) == 0 ? u : -u) + ((g & 2) == 0 ? v : -v)) * 0.70710678;
    }

    public double hashUnit(long key) {
        return SceneryLoopGraph.hashToUnitDouble(seed, key);
    }

    public static double quintic(double t) {
        double c = Mth.clamp(t, 0.0, 1.0);
        return c * c * c * (c * (c * 6.0 - 15.0) + 10.0);
    }

    public static double positiveMod(double value, double modulus) {
        double r = value % modulus;
        return r < 0.0 ? r + modulus : r;
    }

    private static double circularDelta(double a, double b, double period) {
        double d = (a - b) % period;
        if (d > period * 0.5) d -= period;
        if (d < -period * 0.5) d += period;
        return d;
    }
}
