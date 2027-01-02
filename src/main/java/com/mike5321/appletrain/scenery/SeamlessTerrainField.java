package com.mike5321.appletrain.scenery;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Seamless 640-block cylindrical terrain field dedicated exclusively to an Apocalyptic Glacial
 * world (末日冰川与冰封湖泊风格) inspired by Vanilla Minecraft's Snowy Plains, Ice Spikes, Frozen River,
 * and Frozen/Jagged Peaks.
 *
 * <p>Longitudinal coordinate {@code s in [0, 640)} maps onto a circle {@code (u(s), v(s))}
 * of circumference 640 blocks in 3D gradient-noise space:
 * <pre>
 *   u(s) = R * cos(2*pi * s / 640),  v(s) = R * sin(2*pi * s / 640),  R = 640 / (2*pi)
 * </pre>
 *
 * <p>To give passengers an authentic, expansive train-window horizon rather than trapping the tracks
 * between two flat-topped hills:
 * <ul>
 *   <li>The baseline snowfield undulates at or below rail elevation ({@code -9 .. +4}), with natural
 *       depressions freezing into gleaming tundra ice ponds and vast island-dotted frozen lakes.</li>
 *   <li>Flat-top terrace quantization is eliminated; mountains and glacier tongues use multi-octave
 *       3D ridged multifractal clusters ({@code ridged^1.75}) localized to a single bank at a time,
 *       leaving wide U-shaped glacial saddles and unobstructed sky on the opposite horizon.</li>
 * </ul>
 */
public final class SeamlessTerrainField {
    /** Canonical frozen lake & glacial river ice sheet level relative to {@link TrainEnvelope#SCENERY_RAIL_Y}. */
    public static final int WATER_REL_Y = -14;
    /** Perched shallow frozen pond ice level in open snowfield depressions relative to railY. */
    public static final int SNOW_POND_REL_Y = -6;
    /** Longitudinal boundary coordinate where B meets C (and where the optional tunnel branches). */
    public static final double BC_SEAM_S = 320.0;

    private static final double LOOP_LEN = ScenerySegmentKind.LOOP_CYCLE_BLOCKS; // 640.0
    private static final double RADIUS = LOOP_LEN / (2.0 * Math.PI); // ~101.859

    /** Unified apocalyptic glacial landform sub-zones (all snow-covered & frozen). */
    public enum BiomeZone {
        SNOWY_WASTELAND,
        FROZEN_LAKE,
        GLACIER_ICE_FIELD,
        FROZEN_CREVASSE,
        JAGGED_GLACIER_PEAKS
    }

    public enum BridgeStyle {
        EMBANKMENT,
        STONE_ARCH_VIADUCT,
        STEEL_TRUSS
    }

    /**
     * Seed-generated 3-tier frozen glacial icefall (冰瀑) fed by an upper cirque glacier basin,
     * splitting around a frozen crag rib into twin blue/packed-ice cascades and a frozen plunge tarn.
     */
    public record IcefallSource(
            double loopS,
            int side,          // -1 = North crag (-Z), +1 = South crag (+Z)
            int lipRelZ,       // upper glacier lip Z relative to train centerline
            int lipRelY,       // upper cirque ice lip Y relative to railY
            int halfWidth,     // base half-width of the upper frozen cascade along X
            int poolRadius,    // lower frozen plunge basin radius
            boolean splitCrag  // true if a protruding crag splits Tier 2 into twin frozen streams
    ) {}

    public record ColumnSample(
            int surfaceRelY,
            int naturalRelY,
            BiomeZone biome,
            BridgeStyle bridgeStyle,
            double snowiness,
            int snowLayers,
            double iceSheetMix,
            double ruggedness,
            int soilMix,
            int stratumShift,
            boolean viaductZone,
            boolean tunnelRoofed,
            int tunnelRockTopRelY,
            double portalCutWeight,
            boolean icefallChannel,
            int icefallTopRelY,
            double icefallFrost,
            boolean icefallRimeZone
    ) {}

    public enum MacroChapter {
        GLACIER_MASSIF("GlacierMassif"),
        GLACIAL_RIFT("GlacialRift"),
        WINDSWEPT_SNOWFIELD("Snowfield"),
        FROZEN_LAKE_SEA("FrozenLake");

        private final String label;

        MacroChapter(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final long seed;
    private final TrainEnvelope envelope;
    private final double glacierAngle;
    private final double riftAngle;
    private final double snowfieldAngle;
    private final double frozenLakeAngle;
    private final double glacierHalfWidth;
    private final double riftHalfWidth;
    private final double snowfieldHalfWidth;
    private final double frozenLakeHalfWidth;
    private final double lakeMainAngle;
    private final double lakeMainHalfWidth;
    private final double secondaryTarnAngle;
    private final double riftCenterAngle;
    private final double moraineSpurAngle;
    private final int lakeChirality;     // +1 or -1: which bank opens into the vast Frozen Lake Sea
    private final int glacierPeakSide;   // +1 or -1: which single bank towers with jagged frozen peaks
    private final int riftCragSide;      // +1 or -1: which single bank holds the high icefall crags
    private final int riftSkewDir;       // +1 or -1: diagonal skew of frozen crevasse gorge beneath viaduct
    private final int moraineSpurSide;   // +1 or -1: low glacial moraine cut along the track
    private final double peakScale;
    private final double riftDepthScale;
    private final double warpAmplitude;
    private final double noiseFreqScale;
    private final double noiseOffU;
    private final double noiseOffV;
    private final double noiseOffZ;
    private final List<IcefallSource> icefalls;
    private final double reliefScaleY;
    private final ColumnSample[] tunnelBase = new ColumnSample[ScenerySegmentKind.TOTAL_CHUNKS_Z * 16];
    private final List<Island> islands;

    private record Island(double s, double z, double major, double minor, double height, double cos, double sin) {}

    public SeamlessTerrainField(long seed, TrainEnvelope envelope) {
        this.seed = seed;
        this.envelope = envelope;
        this.lakeChirality = hashUnit(8) < 0.5 ? -1 : 1;
        this.glacierPeakSide = hashUnit(10001) < 0.5 ? -1 : 1;
        // Stagger high crag side opposite or independent so the passenger's focal horizon alternates naturally
        this.riftCragSide = hashUnit(10002) < 0.65 ? -glacierPeakSide : glacierPeakSide;
        this.riftSkewDir = hashUnit(10003) < 0.5 ? -1 : 1;
        this.moraineSpurSide = hashUnit(10004) < 0.5 ? -1 : 1;

        // Shuffle the 4 glacial landform chapters and rotate phase around 360 degrees
        // so every departure opens onto a fresh apocalyptic glacial vista.
        MacroChapter[] chapters = MacroChapter.values();
        for (int i = chapters.length - 1; i > 0; i--) {
            int j = Math.min(i, (int) (hashUnit(10010L + i) * (i + 1)));
            MacroChapter tmp = chapters[i];
            chapters[i] = chapters[j];
            chapters[j] = tmp;
        }

        double twoPi = 2.0 * Math.PI;
        double loopPhaseRad = hashUnit(10020) * twoPi;
        double glacierA = 0.72, riftA = 2.32, snowA = 3.88, lakeA = 5.35;
        for (int q = 0; q < chapters.length; q++) {
            double jitter = (hashUnit(10030L + q) - 0.5) * 0.28;
            double center = positiveMod(loopPhaseRad + q * (Math.PI * 0.5) + jitter, twoPi);
            switch (chapters[q]) {
                case GLACIER_MASSIF -> glacierA = center;
                case GLACIAL_RIFT -> riftA = center;
                case WINDSWEPT_SNOWFIELD -> snowA = center;
                case FROZEN_LAKE_SEA -> lakeA = center;
            }
        }
        this.glacierAngle = glacierA;
        this.riftAngle = riftA;
        this.snowfieldAngle = snowA;
        this.frozenLakeAngle = lakeA;

        this.glacierHalfWidth = 1.04 + hashUnit(10040) * 0.22;
        this.riftHalfWidth = 0.68 + hashUnit(10041) * 0.20;
        this.snowfieldHalfWidth = 0.92 + hashUnit(10042) * 0.28;
        this.frozenLakeHalfWidth = 0.94 + hashUnit(10043) * 0.26;

        this.lakeMainAngle = positiveMod(lakeA + (hashUnit(10044) - 0.5) * 0.22, twoPi);
        this.lakeMainHalfWidth = 0.86 + hashUnit(10045) * 0.18;
        this.secondaryTarnAngle = positiveMod(riftA + riftSkewDir * (0.58 + hashUnit(10046) * 0.14), twoPi);
        this.riftCenterAngle = positiveMod(riftA + (hashUnit(10047) - 0.5) * 0.14, twoPi);
        this.moraineSpurAngle = positiveMod(snowA - moraineSpurSide * (0.38 + hashUnit(10048) * 0.12), twoPi);

        this.peakScale = 0.90 + hashUnit(10050) * 0.34;
        this.riftDepthScale = 0.88 + hashUnit(10051) * 0.26;
        this.warpAmplitude = 11.0 + hashUnit(10054) * 7.5;
        this.noiseFreqScale = 0.84 + hashUnit(10055) * 0.32;
        this.noiseOffU = (hashUnit(10056) - 0.5) * 240.0;
        this.noiseOffV = (hashUnit(10057) - 0.5) * 240.0;
        this.noiseOffZ = (hashUnit(10058) - 0.5) * 120.0;

        // Taller observation decks gently scale distant relief without shifting the rail datum or ice sheet level.
        this.reliefScaleY = Mth.clamp(1.0 + (envelope.trainHeight() - 8) * 0.04, 0.85, 1.35);
        this.icefalls = planIcefalls();
        this.islands = planIslands();
        // All three tunnel pieces blend seamlessly against the same B/C cross-section.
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

    public List<IcefallSource> icefalls() {
        return icefalls;
    }

    public int lakeChirality() {
        return lakeChirality;
    }

    public double glacierCenterS() {
        return angleToS(glacierAngle);
    }

    public double riftCenterS() {
        return angleToS(riftCenterAngle);
    }

    public double snowfieldCenterS() {
        return angleToS(snowfieldAngle);
    }

    public double frozenLakeCenterS() {
        return angleToS(lakeMainAngle);
    }

    public ScenerySegmentKind segmentForS(double s) {
        int idx = Math.floorMod((int) Math.floor(positiveMod(s, LOOP_LEN) / ScenerySegmentKind.MAIN_SEGMENT_BLOCKS), 4);
        return switch (idx) {
            case 0 -> ScenerySegmentKind.A;
            case 1 -> ScenerySegmentKind.B;
            case 2 -> ScenerySegmentKind.C;
            default -> ScenerySegmentKind.D;
        };
    }

    public String describeLayout() {
        return String.format(java.util.Locale.ROOT,
                "A=%s B=%s C=%s D=%s (iceLake=%s, peakScale=%.2f)",
                dominantChapterAtS(80.0).label(),
                dominantChapterAtS(240.0).label(),
                dominantChapterAtS(400.0).label(),
                dominantChapterAtS(560.0).label(),
                lakeChirality > 0 ? "S" : "N",
                peakScale);
    }

    private MacroChapter dominantChapterAtS(double s) {
        double angle = (2.0 * Math.PI * positiveMod(s, LOOP_LEN)) / LOOP_LEN;
        double g = smoothSector(angle, glacierAngle, glacierHalfWidth);
        double r = smoothSector(angle, riftAngle, riftHalfWidth);
        double w = smoothSector(angle, snowfieldAngle, snowfieldHalfWidth);
        double l = smoothSector(angle, frozenLakeAngle, frozenLakeHalfWidth);
        if (r >= g && r >= w && r >= l) return MacroChapter.GLACIAL_RIFT;
        if (l >= g && l >= w) return MacroChapter.FROZEN_LAKE_SEA;
        if (w >= g) return MacroChapter.WINDSWEPT_SNOWFIELD;
        return MacroChapter.GLACIER_MASSIF;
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

    /** Evaluates the seamless 640-block open glacial landscape loop at arbitrary real {@code s} (periodic mod 640). */
    public ColumnSample sampleOpenLoop(double s, int relZ) {
        double wrappedS = positiveMod(s, LOOP_LEN);
        int cellS = Math.floorMod((int) Math.floor(wrappedS + 1e-9), (int) LOOP_LEN);
        double angle = (2.0 * Math.PI * wrappedS) / LOOP_LEN;
        double u = RADIUS * Math.cos(angle);
        double v = RADIUS * Math.sin(angle);
        double nu = (u + noiseOffU) * noiseFreqScale;
        double nv = (v + noiseOffV) * noiseFreqScale;
        double nz = (relZ + noiseOffZ) * noiseFreqScale;

        // 1. 3D periodic domain warping so ice sheets, drifts, and glacial ridges meander organically
        double warpU = fbm3(nu * 0.016, nv * 0.016, nz * 0.014, 2, 41) * warpAmplitude;
        double warpV = fbm3(nu * 0.016 + 19.3, nv * 0.016 - 11.7, nz * 0.014, 2, 59) * warpAmplitude;
        double warpZ = fbm3(nu * 0.018 - 7.1, nv * 0.018 + 23.5, nz * 0.015, 2, 73) * (warpAmplitude * 0.78);
        double wu = nu + warpU;
        double wv = nv + warpV;
        double wz = nz + warpZ;

        int bankSide = relZ < 0 ? -1 : 1;
        int corridorEdge = relZ < 0 ? envelope.mainMinZ() : envelope.mainMaxZ();
        double distFromCorridor = Math.max(0.0, Math.abs(relZ) - Math.abs(corridorEdge));

        // 2. Glacial Landform Chapter Weights around the 640m ring
        double climateJitter = fbm3(wu * 0.010, wv * 0.010, wz * 0.007, 3, 101) * 0.22;
        double glacierChapter = Mth.clamp(smoothSector(angle, glacierAngle, glacierHalfWidth) + climateJitter * 0.25, 0.0, 1.0);
        double riftChapter = smoothSector(angle, riftAngle, riftHalfWidth);
        double snowfieldChapter = smoothSector(angle, snowfieldAngle, snowfieldHalfWidth);
        double frozenLakeChapter = smoothSector(angle, frozenLakeAngle, frozenLakeHalfWidth);

        // Diagonal Frozen Crevasse Gorge / Sub-Glacial River cutting beneath the viaduct
        double diagonalRiftAngle = angle + (relZ * 0.0038 * -riftSkewDir);
        double riftCore = Math.pow(smoothSector(diagonalRiftAngle, riftCenterAngle, riftHalfWidth * 0.84), 1.40);
        double riftJitter = fbm3(wu * 0.032, wv * 0.032, wz * 0.024, 2, 202) * 0.14;
        double riftDepthFactor = Mth.clamp(riftCore + riftJitter - 0.09, 0.0, 1.0);

        // Level glacial valley bench along the corridor during Glacier Massif so trains & passing loops
        // run across a crisp, flat snowbench while distant jagged peaks tower on ONE side only!
        double glacierSector = smoothSector(angle, glacierAngle, glacierHalfWidth * 0.94);
        double glacierBenchCore = quintic((glacierSector - 0.10) / 0.26)
                * (1.0 - quintic((Math.abs(relZ) - 25.0) / 7.0))
                * (1.0 - Mth.clamp(riftDepthFactor * 3.0, 0.0, 1.0));

        // 3. Expansive Frozen Lake Sea & Secondary Glacial Tarns
        double bankBiasNoise = fbm3(wu * 0.012, wv * 0.012, bankSide * 9.5, 2, 137);
        boolean isOpenLakeSide = (bankSide == lakeChirality);

        double lakeAlongLoop = Math.max(
                smoothSector(angle, lakeMainAngle, lakeMainHalfWidth),
                smoothSector(angle, secondaryTarnAngle, 0.52) * 0.84
        );
        // Also open a frozen outwash tarn on the non-mountain bank opposite the Glacier Massif (outside bench width)!
        double oppositeGlacierTarn = (bankSide != glacierPeakSide)
                ? smoothSector(angle, glacierAngle, glacierHalfWidth * 0.76) * quintic((distFromCorridor - 26.0) / 20.0) * 0.82
                : 0.0;
        double lateralLakeReach = (isOpenLakeSide
                ? quintic((relZ * lakeChirality + 22.0 + 14.0 * bankBiasNoise) / 28.0)
                : quintic((16.0 + 12.0 * bankBiasNoise - Math.abs(relZ)) / 26.0) * 0.75)
                * (1.0 - 0.94 * glacierBenchCore);
        double frozenLakeWeight = Mth.clamp(Math.max(lakeAlongLoop * lateralLakeReach, oppositeGlacierTarn), 0.0, 1.0);

        // 4. Vanilla-inspired Multi-Noise Fields (NO flat-top terrace quantization!)
        double broadBasin = fbm3(wu * 0.009, wv * 0.009, wz * 0.009, 3, 303);       // [-1, 1] broad plains & shallow basins
        double driftUndulation = fbm3(wu * 0.020, wv * 0.020, wz * 0.020, 3, 404);  // [-1, 1] wind-sculpted snowdrifts
        double ridged = ridged3(wu * 0.019, wv * 0.019, wz * 0.017, 4, 505);        // [0, 1] sharp glacial crests
        double microDetail = fbm3(wu * 0.064, wv * 0.064, wz * 0.064, 3, 606);

        // 5. Wide-Open Snowfield Baseline (kept around -8 .. +3 so the train rides ABOVE or flush with the wasteland!)
        double forelandReach = quintic((distFromCorridor - 3.0) / 18.0);
        double baseSnowplain = -1.8
                + forelandReach * (-1.8 + 4.8 * broadBasin + 2.6 * driftUndulation + 2.2 * (ridged - 0.45))
                + microDetail * (0.9 + 1.3 * forelandReach);

        // Carve natural sunken frozen tundra ponds out on the open snowfields
        double pondReachMask = quintic((distFromCorridor - 16.0) / 10.0)
                * quintic((snowfieldChapter - 0.18) / 0.42)
                * (1.0 - glacierBenchCore);
        if (pondReachMask > 0.0) {
            double pondDepression = fbm3(wu * 0.024 + 31.0, wv * 0.024 - 17.0, wz * 0.024, 2, 641);
            double snowPondMask = pondReachMask * quintic((-0.20 - pondDepression) / 0.34);
            baseSnowplain = Mth.lerp(snowPondMask, baseSnowplain, SNOW_POND_REL_Y - 2.6 + 0.8 * microDetail);
        }

        double benchBelt = glacierBenchCore * (1.0 - Mth.clamp(frozenLakeWeight * 3.0, 0.0, 1.0));

        // 6. Localized 3D Glacial Moraines, Ice-Spike Hummocks & Asymmetric Jagged Frozen Peaks
        //    Crucially: peaks are clustered in 3D (varying along s AND z) and NEVER rise on both banks at once!
        double moraineCluster = Math.max(0.0, fbm3(wu * 0.022 - 13.0, wv * 0.022 + 9.0, wz * 0.020, 3, 677) + 0.08);
        double moraineMask = quintic((distFromCorridor - 20.0) / 20.0)
                * (1.0 - 0.88 * frozenLakeWeight)
                * (1.0 - 0.50 * snowfieldChapter)
                * (1.0 - benchBelt);
        double moraineRelief = moraineMask > 0.0
                ? 13.0 * Math.pow(moraineCluster, 1.65) * (0.55 + 0.45 * ridged) * moraineMask
                : 0.0;

        // Single-sided mountain massif envelope: only ONE bank can carry tall mountains at any s!
        double glacierSideWeight = (bankSide == glacierPeakSide)
                ? Math.max(glacierChapter, quintic((glacierSector - 0.10) / 0.32))
                : 0.0;
        double riftSideWeight = (bankSide == riftCragSide) ? riftChapter * 1.12 : (riftChapter * 0.14);
        // Occasional lone distant frozen peak far out on the horizon (>44m) on the non-lake side
        double loneDistantHorizonPeak = (!isOpenLakeSide && distFromCorridor > 44.0)
                ? snowfieldChapter * 0.42 * quintic((broadBasin - 0.15) / 0.55)
                : 0.0;
        double massifBankAuthority = Mth.clamp(
                Math.max(Math.max(glacierSideWeight, riftSideWeight), loneDistantHorizonPeak) * (1.0 - 0.92 * frozenLakeWeight),
                0.0,
                1.25
        );

        // 3D peak-and-saddle modulation along the loop breaks the mountain massif into distinct pointed peaks
        // with natural glacial saddles (+15..+22m) between soaring summits (+48..+76m), never a flat wall!
        double foothillSlopeMask = quintic((distFromCorridor - 20.0) / 14.0);
        double hillsideReach = distFromCorridor + quintic(distFromCorridor / 24.0) * (0.55 * warpZ + 5.5 * bankBiasNoise);
        double highSummitMask = quintic((hillsideReach - 32.0) / 32.0);

        double glacialFoothills = 0.0;
        double jaggedPeaks = 0.0;
        if (massifBankAuthority > 0.0 && (foothillSlopeMask > 0.0 || highSummitMask > 0.0)) {
            double weirdness = fbm3(wu * 0.023, wv * 0.023, wz * 0.021, 3, 457);
            double peaksValleys = Mth.clamp(0.5 + 0.5 * (1.0 - Math.abs(3.0 * Math.abs(weirdness) - 1.35)), 0.0, 1.0);
            double fineCrag = ridged3(wu * 0.041, wv * 0.041, wz * 0.037, 3, 557);
            double longitudinalPeakWave = Mth.clamp(
                    0.42 + 0.78 * fbm3(wu * 0.018 + 5.7, wv * 0.018 - 8.3, wz * 0.011, 2, 709),
                    0.18,
                    1.20
            );
            double sharpSummit = Math.pow(ridged, 1.68) * (0.62 + 0.38 * peaksValleys) + 0.22 * Math.pow(fineCrag, 1.85);
            double saddleFloor = 16.0 * foothillSlopeMask * glacierSideWeight;
            glacialFoothills = Math.max(saddleFloor,
                    (14.0 + 20.0 * sharpSummit) * foothillSlopeMask * massifBankAuthority * longitudinalPeakWave);
            jaggedPeaks = (24.0 + 60.0 * sharpSummit) * highSummitMask * massifBankAuthority * longitudinalPeakWave * peakScale;
        }

        // Low wind-carved glacial moraine cut across the track in one short sector for subtle railway cutting variety
        double moraineCut = smoothSector(angle + 0.004 * warpZ, moraineSpurAngle, 0.22)
                * (1.0 - frozenLakeWeight) * (1.0 - benchBelt);
        double lowSpurRise = moraineCut * (4.5 + 5.5 * Math.max(0.0, driftUndulation))
                * quintic((10.0 - moraineSpurSide * relZ) / 18.0);

        // Scale above-datum relief gently with train height so double-decker trains keep balanced distant parallax
        double positiveRelief = moraineRelief + glacialFoothills + lowSpurRise;
        double rawNatural = baseSnowplain + positiveRelief * reliefScaleY + jaggedPeaks * (0.75 + 0.25 * reliefScaleY);
        rawNatural = Mth.lerp(benchBelt * 0.94, rawNatural, -1.0 + 0.75 * driftUndulation);

        // 7. Carve Vast Frozen Lake Basin + Snow-Blanketed Rocky/Icy Islands out on the ice sheet!
        if (frozenLakeWeight > 0.02) {
            double lakeBed = WATER_REL_Y - 5.0 - 7.5 * frozenLakeWeight + 2.2 * microDetail;
            if (isOpenLakeSide && frozenLakeWeight > 0.35 && distFromCorridor > 12) {
                double blend = quintic((frozenLakeWeight - 0.35) / 0.35) * quintic((distFromCorridor - 12) / 10);
                lakeBed = Mth.lerp(blend, lakeBed, islandBed(wrappedS, relZ, lakeBed, microDetail));
            }
            rawNatural = Mth.lerp(quintic(frozenLakeWeight), rawNatural, lakeBed);
        }

        // 8. Carve Diagonal Frozen Crevasse Gorge / Glacial Rift beneath the Stone-Arch Viaduct
        if (riftDepthFactor > 0.01) {
            double riftChannel = Math.cos(Math.min(Math.PI, Math.abs(relZ - 6.0 * warpU * 0.1) / 38.0 * Math.PI));
            double riftFocus = 0.70 + 0.30 * Math.max(0.0, riftChannel);
            double riftCut = riftDepthFactor * riftFocus * riftDepthScale * (21.0 + 8.0 * (0.5 + 0.5 * microDetail))
                    * (1.0 - 0.68 * highSummitMask);
            rawNatural -= riftCut;
        }

        // 9. 3-Tier Frozen Glacial Icefalls (冰川冰瀑), Upper Cirque Glaciers & Frozen Plunge Basins!
        boolean inIcefall = false;
        boolean rimeZone = false;
        int icefallTopY = Integer.MIN_VALUE;
        double icefallFrost = 0.0;

        for (IcefallSource icf : icefalls) {
            double ds = circularDelta(wrappedS, icf.loopS, LOOP_LEN);
            double absDs = Math.abs(ds);
            if (absDs > icf.poolRadius + 22 || bankSide != icf.side) {
                continue;
            }
            int absZ = Math.abs(relZ);
            int lipAbsZ = Math.abs(icf.lipRelZ);
            int sidingEdge = bankSide < 0
                    ? Math.max(Math.abs(corridorEdge), Math.abs(envelope.minCorridorRelZ()))
                    : Math.max(Math.abs(corridorEdge), Math.abs(envelope.maxCorridorRelZ()));
            int minSafeAbsZ = (riftDepthFactor > 0.15 ? Math.abs(corridorEdge) : sidingEdge) + 7;

            double meanderShift = Math.sin((absZ - lipAbsZ) * 0.19 + icf.loopS * 0.07) * 2.2;
            double streamDs = ds - meanderShift;
            double absStreamDs = Math.abs(streamDs);

            // A) Jagged Glacial Cirque Backdrop & Upper Frozen Tarn feeding the icefall
            if (absZ >= lipAbsZ - 2) {
                double cirqueEnv = quintic(1.0 - Math.min(1.0, absDs / (icf.poolRadius + 20.0)));
                double tarnChannel = quintic(1.0 - Math.min(1.0, absStreamDs / (icf.halfWidth + 4.5)));
                if (cirqueEnv > 0.01) {
                    double cirquePeakRim = icf.lipRelY + 10.0 + 26.0 * Math.pow(ridged, 1.35)
                            + 12.0 * quintic((absZ - lipAbsZ) / 20.0);
                    double tarnBed = icf.lipRelY - 3.0 + 2.0 * quintic(Math.max(0.0, absZ - (lipAbsZ + 14.0)) / 14.0);
                    double sculptedUpper = Mth.lerp(tarnChannel, Math.max(rawNatural, cirquePeakRim), tarnBed);
                    rawNatural = Mth.lerp(cirqueEnv, rawNatural, Math.max(rawNatural * 0.55, sculptedUpper));
                }
            }

            int dropSpan = icf.lipRelY - WATER_REL_Y;
            int midUpperY = WATER_REL_Y + (int) Math.round(dropSpan * 0.60);
            int midLowerY = WATER_REL_Y + (int) Math.round(dropSpan * 0.27);

            if (absZ >= lipAbsZ - 13 && absZ <= lipAbsZ + 10 && absStreamDs <= icf.halfWidth + 6.5) {
                rimeZone = true;
            }

            // Upper frozen glacier basin behind the brink
            if (absZ >= lipAbsZ + 1 && absZ <= lipAbsZ + 13 && absStreamDs <= icf.halfWidth + 1.5) {
                inIcefall = true;
                rawNatural = Math.min(rawNatural, icf.lipRelY - 2.5);
                icefallTopY = Math.max(icefallTopY, icf.lipRelY);
            }

            // Tier 1: Upper hanging ice curtain
            if (absZ >= lipAbsZ - 2 && absZ <= lipAbsZ && absStreamDs <= icf.halfWidth + 0.4) {
                inIcefall = true;
                double t1 = Mth.clamp((absZ - (lipAbsZ - 2.0)) / 2.5, 0.0, 1.0);
                double undercutRock = midUpperY - 2.0 + t1 * (icf.lipRelY - midUpperY - 2.0);
                rawNatural = Math.min(rawNatural, undercutRock);
                int topW = (int) Math.round(Mth.lerp(Math.pow(t1, 0.65), midUpperY + 2, icf.lipRelY));
                icefallTopY = Math.max(icefallTopY, topW);
                if (absZ == lipAbsZ - 2) {
                    icefallFrost = Math.max(icefallFrost, 0.78);
                }
            }

            // Mid-Upper Ice Shelf + Protruding Frozen Nunatak Crag
            if (absZ >= lipAbsZ - 5 && absZ < lipAbsZ - 2 && absZ >= minSafeAbsZ) {
                double wideHalf = icf.halfWidth + 2.2;
                boolean hitSplitterCrag = icf.splitCrag && absStreamDs <= 1.35 && absZ <= lipAbsZ - 3;
                if (hitSplitterCrag) {
                    rawNatural = Math.max(rawNatural, midUpperY + 3.0 + 1.8 * ridged);
                    icefallFrost = Math.max(icefallFrost, 0.55);
                } else if (absStreamDs <= wideHalf) {
                    inIcefall = true;
                    rawNatural = Math.min(rawNatural, midUpperY - 2.0);
                    icefallTopY = Math.max(icefallTopY, midUpperY);
                    if (absStreamDs <= 2.3 && icf.splitCrag) {
                        icefallFrost = Math.max(icefallFrost, 0.65);
                    }
                }
            }

            // Tier 2: Twin frozen blue-ice cascades
            if (absZ >= lipAbsZ - 7 && absZ < lipAbsZ - 5 && absZ >= minSafeAbsZ) {
                double wideHalf = icf.halfWidth + 2.5;
                boolean dryCenterRib = icf.splitCrag && absStreamDs < 0.95;
                if (dryCenterRib) {
                    rawNatural = Math.max(Math.min(rawNatural, midUpperY + 1.0), midLowerY + 2.0);
                } else if (absStreamDs <= wideHalf) {
                    inIcefall = true;
                    double t2 = Mth.clamp((absZ - (lipAbsZ - 7.0)) / 2.0, 0.0, 1.0);
                    rawNatural = Math.min(rawNatural, midLowerY - 2.0 + t2 * (midUpperY - midLowerY - 1.0));
                    icefallTopY = Math.max(icefallTopY, (int) Math.round(Mth.lerp(t2, midLowerY + 1, midUpperY)));
                    if (absZ == lipAbsZ - 7) {
                        icefallFrost = Math.max(icefallFrost, 0.85);
                    }
                }
            }

            // Tier 3: Wide frozen ice apron meeting the frozen plunge basin
            if (absZ >= lipAbsZ - 10 && absZ < lipAbsZ - 7 && absZ >= minSafeAbsZ) {
                double fanHalf = icf.halfWidth + 3.2;
                if (absStreamDs <= fanHalf) {
                    inIcefall = true;
                    double t3 = Mth.clamp((absZ - (lipAbsZ - 10.0)) / 3.0, 0.0, 1.0);
                    rawNatural = Math.min(rawNatural, WATER_REL_Y - 3.0 + t3 * (midLowerY - WATER_REL_Y));
                    icefallTopY = Math.max(icefallTopY, (int) Math.round(Mth.lerp(t3, WATER_REL_Y + 2, midLowerY)));
                    if (absZ <= lipAbsZ - 9) {
                        icefallFrost = Math.max(icefallFrost, 1.0);
                    }
                }
            }

            // Lower Frozen Plunge Basin & Frozen Outflow Channel
            int poolCenterAbsZ = Math.max(minSafeAbsZ + 3, lipAbsZ - 12);
            double poolDist = Math.hypot(ds * 0.88, absZ - poolCenterAbsZ);
            if (poolDist <= icf.poolRadius && absZ >= minSafeAbsZ) {
                double poolShape = quintic(1.0 - poolDist / icf.poolRadius);
                double targetPoolBed = WATER_REL_Y - 2.0 - 5.5 * poolShape;
                rawNatural = Mth.lerp(poolShape * 0.94, rawNatural, Math.min(rawNatural, targetPoolBed));
                if (poolDist <= icf.halfWidth + 4.2 && Math.abs(absZ - (lipAbsZ - 10)) <= 2) {
                    icefallFrost = Math.max(icefallFrost, 0.92 * (1.0 - Math.abs(absZ - (lipAbsZ - 10)) / 2.6));
                }
            }
            if (absZ < poolCenterAbsZ && absZ >= minSafeAbsZ - 2 && absDs <= icf.halfWidth + 4.5) {
                double creek = quintic(1.0 - absDs / (icf.halfWidth + 4.5));
                rawNatural = Mth.lerp(creek * 0.85, rawNatural, Math.min(rawNatural, WATER_REL_Y - 3.5));
            }
        }

        int naturalY = (int) Math.floor(rawNatural);
        double fractionalHeight = rawNatural - naturalY; // [0, 1) -> smooth Vanilla multi-layer snowdrifts!
        int snowLayers = Mth.clamp(1 + (int) Math.floor(fractionalHeight * 4.2 + 0.25 * (driftUndulation + 1.0)), 1, 5);

        // 10. Grade railway shoulder cut cleanly into the main line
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
                || riftDepthFactor > 0.22
                || frozenLakeWeight > 0.35;

        BridgeStyle bridgeStyle;
        if (!overSpan) {
            bridgeStyle = BridgeStyle.EMBANKMENT;
        } else if (frozenLakeWeight > 0.26 || (snowfieldChapter > 0.38 && riftDepthFactor < 0.24)) {
            bridgeStyle = BridgeStyle.STEEL_TRUSS;
        } else {
            bridgeStyle = BridgeStyle.STONE_ARCH_VIADUCT;
        }

        // 11. Classify Glacial Sub-Landform (100% snow-covered & frozen apocalyptic palette)
        BiomeZone zone;
        if (riftDepthFactor > 0.26 || inIcefall || rimeZone) {
            zone = BiomeZone.FROZEN_CREVASSE;
        } else if (frozenLakeWeight > 0.30 || surfaceY < WATER_REL_Y) {
            zone = BiomeZone.FROZEN_LAKE;
        } else if (surfaceY >= 18 || (glacierChapter > 0.40 && bankSide == glacierPeakSide && distFromCorridor > 28 && surfaceY >= 12)) {
            zone = BiomeZone.JAGGED_GLACIER_PEAKS;
        } else if (moraineCluster > 0.28) {
            zone = BiomeZone.GLACIER_ICE_FIELD;
        } else if (glacierChapter > 0.32 || (frozenLakeChapter > 0.34 && !isOpenLakeSide)) {
            double glacierTongueNoise = fbm3(wu * 0.025 - 21.0, wv * 0.025 + 14.0, wz * 0.025, 2, 751);
            if ((glacierChapter > 0.32 && glacierTongueNoise > -0.06)
                    || (frozenLakeChapter > 0.34 && !isOpenLakeSide && glacierTongueNoise > 0.08)) {
                zone = BiomeZone.GLACIER_ICE_FIELD;
            } else {
                zone = BiomeZone.SNOWY_WASTELAND;
            }
        } else {
            zone = BiomeZone.SNOWY_WASTELAND;
        }

        // Full apocalyptic snow coverage across the entire world (0.78 .. 1.0)
        double snowiness = Mth.clamp(0.82 + 0.18 * Mth.clamp((surfaceY + 10.0) / 36.0, 0.0, 1.0)
                + 0.08 * driftUndulation, 0.75, 1.0);

        // Continuous cracked-ice & pressure-ridge field for frozen lakes, glacier ice fields, and frozen river sheets
        double iceSheetMix = 0.5;
        if (surfaceY < SNOW_POND_REL_Y || zone == BiomeZone.FROZEN_LAKE
                || zone == BiomeZone.FROZEN_CREVASSE || zone == BiomeZone.GLACIER_ICE_FIELD
                || inIcefall || icefallFrost > 0.44) {
            double iceCrackRidge = ridged3(wu * 0.052, wv * 0.052, wz * 0.052, 3, 823);
            double iceFloePatch = 0.5 + 0.5 * fbm3(wu * 0.030, wv * 0.030, wz * 0.030, 2, 859);
            iceSheetMix = Mth.clamp(0.55 * iceFloePatch + 0.45 * iceCrackRidge, 0.0, 1.0);
        }

        return new ColumnSample(
                surfaceY,
                naturalY,
                zone,
                bridgeStyle,
                snowiness,
                snowLayers,
                iceSheetMix,
                ridged,
                surfaceMix(cellS, relZ),
                rockOffset(cellS, relZ),
                overSpan,
                false,
                surfaceY,
                0.0,
                inIcefall,
                icefallTopY,
                icefallFrost,
                rimeZone
        );
    }

    /** Meter coordinate shared by soil, rock, ice and flora on either side of a seam. */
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
        int wrapped = Math.floorMod(s, ScenerySegmentKind.LOOP_CYCLE_BLOCKS);
        double angle = wrapped / RADIUS;
        double u = RADIUS * Math.cos(angle), v = RADIUS * Math.sin(angle);
        double patches = gradientNoise3(u / 19, v / 19, z / 19.0, 911);
        double clumps = gradientNoise3(u / 6, v / 6, z / 6.0, 919);
        double grit = hashUnit(wrapped * 7919L + z * 313L + 929) - 0.5;
        return Mth.clamp(Mth.floor(4 + 9 * patches + 5 * clumps + 2 * grit), 0, 7);
    }

    public int rockOffset(int s, int z) {
        int wrapped = Math.floorMod(s, ScenerySegmentKind.LOOP_CYCLE_BLOCKS);
        double angle = wrapped / RADIUS;
        return (int) Math.round(9 * gradientNoise3(RADIUS * Math.cos(angle) / 46,
                RADIUS * Math.sin(angle) / 46, z / 38.0, 937) + z * 0.16);
    }

    private List<Island> planIslands() {
        // Leave clear frozen ice expanse between the islands and the bridge, including on wide dual-track runs.
        int edge = lakeChirality > 0 ? envelope.maxCorridorRelZ() : -envelope.minCorridorRelZ();
        double lakeCenter = frozenLakeCenterS();
        List<Island> result = new ArrayList<>();
        double[] offsets = {0.0, -23.0, 24.0, 12.0, -34.0};
        double[] depths = {64.0, 52.0, 68.0, 38.0, 60.0};
        double[] radii = {10.2, 5.4, 6.4, 2.8, 4.6};
        int count = 4 + (hashUnit(1099L) < 0.55 ? 1 : 0);
        for (int i = 0; i < count; i++) {
            long k = 1001L + i * 8L;
            double minor = radii[i] * (0.86 + 0.22 * hashUnit(k));
            double major = minor * (1.16 + 0.30 * hashUnit(k + 1));
            double z = Math.max(edge + 21 + minor, depths[i] + 8 * hashUnit(k + 2) - 4.0);
            if (z + major > 85 || (i == 3 && z > 48)) continue;
            double s = positiveMod(lakeCenter + offsets[i] + 10.0 * hashUnit(k + 3) - 5.0, LOOP_LEN);
            double angle = (hashUnit(k + 4) - 0.5) * 1.8;
            double height = minor * (0.56 + 0.20 * hashUnit(k + 5));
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
                + (int) Math.round(28.0 * Math.pow(ridgeNoise, 1.35) + 6.0 * detailNoise + 0.28 * Math.abs(relZ));

        if (roofed) {
            int rockTop = Math.max(base.surfaceRelY(), targetMountainTop);
            return new ColumnSample(
                    inCorridor ? -1 : rockTop,
                    rockTop,
                    BiomeZone.JAGGED_GLACIER_PEAKS,
                    BridgeStyle.EMBANKMENT,
                    1.0,
                    base.snowLayers(),
                    base.iceSheetMix(),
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
                alpha > 0.55 ? BiomeZone.JAGGED_GLACIER_PEAKS : base.biome(),
                alpha < 0.45 ? base.bridgeStyle() : BridgeStyle.EMBANKMENT,
                Mth.clamp(Math.max(base.snowiness(), 0.85 + 0.15 * alpha), 0.75, 1.0),
                base.snowLayers(),
                base.iceSheetMix(),
                Mth.lerp(alpha, base.ruggedness(), Math.max(base.ruggedness(), ridgeNoise)),
                base.soilMix(),
                base.stratumShift() + (int) Math.round(5 * alpha * detailNoise),
                base.viaductZone() && alpha < 0.45,
                false,
                blendedSurface,
                alpha,
                alpha < 0.15 && base.icefallChannel(),
                base.icefallTopRelY(),
                alpha < 0.15 ? base.icefallFrost() : 0.0,
                alpha < 0.25 && base.icefallRimeZone()
        );
    }

    /** 3D overhang density evaluation so jagged glacial crags and blue-ice cliffs gain natural ice/rock ledges. */
    public boolean hasCliffOverhang(ScenerySegmentKind segment, int localX, int relY, int relZ, ColumnSample col) {
        if (col.tunnelRoofed() || col.icefallChannel() || relY <= 10 || relY > col.surfaceRelY() + 6) {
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
        double u = (RADIUS * Math.cos(angle) + noiseOffU) * noiseFreqScale;
        double v = (RADIUS * Math.sin(angle) + noiseOffV) * noiseFreqScale;
        double nz = (relZ + noiseOffZ) * noiseFreqScale;
        double density3d = fbm3(u * 0.055 + relY * 0.031, v * 0.055 - relY * 0.027, nz * 0.055, 2, 808);
        double heightFade = 1.0 - (relY - col.surfaceRelY()) / 7.0;
        return density3d * col.ruggedness() * heightFade > 0.38;
    }

    private List<IcefallSource> planIcefalls() {
        List<IcefallSource> list = new ArrayList<>(3);
        int corrSouth = envelope.mainMaxZ();
        int corrNorth = Math.abs(envelope.mainMinZ());
        double riftS = riftCenterS();
        double glacierS = glacierCenterS();
        double segLen = ScenerySegmentKind.MAIN_SEGMENT_BLOCKS;

        // 1. Signature Grand 3-Tier Frozen Icefall in the Glacial Rift chapter (strictly on riftCragSide,
        //    leaving the opposite bank low and wide-open so the viaduct is never boxed between two cliffs!)
        int riftSeg = (int) Math.floor(positiveMod(riftS, LOOP_LEN) / segLen);
        double riftLocal = positiveMod(riftS, LOOP_LEN) - riftSeg * segLen;
        double mainS = riftSeg * segLen + Mth.clamp(riftLocal + 18.0 * (hashUnit(11) - 0.5), 24.0, segLen - 24.0);
        int mainEdge = riftCragSide > 0 ? corrSouth : corrNorth;
        int mainLipZ = riftCragSide * Math.min(64, Math.max(mainEdge + 28, 44 + (int) (hashUnit(12) * 10)));
        int mainLipY = 44 + (int) (hashUnit(13) * 16); // 44..60m above rail, frozen in 3 blue/packed-ice tiers!
        list.add(new IcefallSource(mainS, riftCragSide, mainLipZ, mainLipY, 4 + (int) (hashUnit(14) * 2), 15, true));

        // 2. Hanging Glacier Icefall on the single-sided Jagged Glacier Massif
        double glacWfS = positiveMod(glacierS + 26.0 * (hashUnit(41) - 0.5), LOOP_LEN);
        int glacEdge = glacierPeakSide > 0
                ? Math.max(corrSouth, Math.abs(envelope.maxCorridorRelZ()))
                : Math.max(corrNorth, Math.abs(envelope.minCorridorRelZ()));
        int glacLipZ = glacierPeakSide * Math.min(68, Math.max(glacEdge + 32, 48 + (int) (hashUnit(42) * 10)));
        int glacLipY = 38 + (int) (hashUnit(43) * 16);
        list.add(new IcefallSource(glacWfS, glacierPeakSide, glacLipZ, glacLipY, 3 + (int) (hashUnit(44) * 2), 13, hashUnit(45) < 0.65));

        return List.copyOf(list);
    }

    private static double angleToS(double rad) {
        return positiveMod(rad, 2.0 * Math.PI) * LOOP_LEN / (2.0 * Math.PI);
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
