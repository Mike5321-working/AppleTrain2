package com.mike5321.appletrain.scenery;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla-MC + Tectonic inspired cylindrical periodic multi-noise terrain field.
 *
 * <p>Longitudinal coordinate {@code s in [0, 640)} is mapped onto a circle {@code (u(s), v(s))}
 * of circumference 640 blocks in 3D/4D gradient-noise space:
 * <pre>
 *   u(s) = R * cos(2*pi * s / 640),  v(s) = R * sin(2*pi * s / 640),  R = 640 / (2*pi)
 * </pre>
 * This guarantees {@code C^infinity} continuity across {@code A -> B -> C -> D -> A} without any
 * linear cross-fade flattening, while {@code T_IN -> T_MID -> T_OUT} anchors seamlessly to the
 * exact {@code B | C} boundary profile at {@code s = 320} via quintic Hermite blending.
 */
public final class SeamlessTerrainField {
    /** Water level in gorge pools relative to {@link TrainEnvelope#SCENERY_RAIL_Y}. */
    public static final int WATER_REL_Y = -20;
    /** Longitudinal boundary coordinate where B meets C (and where the optional tunnel branches). */
    public static final double BC_SEAM_S = 320.0;

    private static final double LOOP_LEN = ScenerySegmentKind.LOOP_CYCLE_BLOCKS; // 640.0
    private static final double RADIUS = LOOP_LEN / (2.0 * Math.PI); // ~101.859

    public enum BiomeZone {
        ALPINE_SNOW,
        WATERFALL_GORGE,
        CREATE_HIGHLANDS,
        PINE_CRAGS
    }

    /** Seed-generated natural mountain waterfall basin pouring from a high cliff shelf into a river gorge. */
    public record WaterfallSource(
            double loopS,
            int side,          // -1 = North cliff (-Z), +1 = South cliff (+Z)
            int lipRelZ,       // cliff lip Z relative to train centerline
            int lipRelY,       // upper basin water lip Y relative to railY
            int halfWidth,     // half-width of the cascading water curtain along X
            int poolRadius     // plunge pool radius at base
    ) {}

    public record ColumnSample(
            int surfaceRelY,
            int naturalRelY,
            BiomeZone biome,
            double snowiness,
            double ruggedness,
            boolean viaductZone,
            boolean tunnelRoofed,
            int tunnelRockTopRelY,
            double portalCutWeight,
            boolean waterfallChannel,
            int waterfallWaterTopRelY
    ) {}

    private final long seed;
    private final TrainEnvelope envelope;
    private final List<WaterfallSource> waterfalls;

    public SeamlessTerrainField(long seed, TrainEnvelope envelope) {
        this.seed = seed;
        this.envelope = envelope;
        this.waterfalls = planWaterfalls();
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
        // Recall: route coordinate increases toward -X (ahead of the train), so localX = 0 is segment exit
        // and localX = segLen is segment entry: offsetFromEntry = segLen - localBlockX in [-16, segLen + 16].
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

        // Biome & climate fields around the cylinder
        double tempNoise = fbm3(u * 0.011, v * 0.011, relZ * 0.008, 3, 101);
        double coldWave = Math.cos(angle - 0.55) * 0.65 + tempNoise * 0.45;
        double gorgeWave = Math.max(0.0, Math.cos(angle - 2.35)); // peaks in Segment B (~s=230..250)
        double industrialWave = Math.max(0.0, Math.cos(angle - 3.95)); // peaks in Segment C (~s=390..420)

        // River & waterfall canyon carving across the railway in Segment B and secondary creek in D
        double secondaryGorge = Math.max(0.0, Math.cos(angle - 5.45)) * 0.55;
        double canyonMask = Math.pow(gorgeWave, 2.2) + Math.pow(secondaryGorge, 3.0);
        double canyonJitter = fbm3(u * 0.035, v * 0.035, relZ * 0.025, 2, 202) * 0.18;
        double canyonDepthFactor = Mth.clamp(canyonMask + canyonJitter - 0.18, 0.0, 1.0);

        // Distance outside the protected railway corridor + station shoulder
        int corridorEdge = relZ < 0 ? envelope.minCorridorRelZ() : envelope.maxCorridorRelZ();
        double distFromCorridor = Math.max(0.0, Math.abs(relZ) - Math.abs(corridorEdge));
        double shoulderMask = quintic((distFromCorridor - 5.0) / 18.0);
        double midSlopeMask = quintic((distFromCorridor - 16.0) / 28.0);
        double highPeakMask = quintic((distFromCorridor - 34.0) / 38.0);

        // Vanilla-like continentalness + erosion + ridged multifractal alpine peaks
        double continental = fbm3(u * 0.014, v * 0.014, relZ * 0.014, 4, 303);
        double erosion = 0.5 + 0.5 * fbm3(u * 0.022, v * 0.022, relZ * 0.022, 3, 404);
        double ridged = ridged3(u * 0.020, v * 0.020, relZ * 0.018, 4, 505);
        double cragDetail = fbm3(u * 0.065, v * 0.065, relZ * 0.065, 3, 606);

        double foothills = (6.0 + 16.0 * (0.5 + 0.5 * continental)) * shoulderMask;
        double cliffs = (18.0 + 34.0 * ridged * (0.55 + 0.45 * (1.0 - erosion))) * midSlopeMask;
        double alpinePeaks = (32.0 + 66.0 * Math.pow(ridged, 1.35)) * highPeakMask;
        double microRelief = cragDetail * (3.0 + 9.0 * midSlopeMask);

        // Carve river canyon floor below railY so viaduct spans dramatically across open gorge & river
        double canyonCut = canyonDepthFactor * (29.0 + 11.0 * (0.5 + 0.5 * cragDetail))
                * (1.0 - 0.55 * highPeakMask);

        double rawNatural = -2.0 + foothills + cliffs + alpinePeaks + microRelief - canyonCut;

        // Waterfall upper basin, cliff notch, and plunge pool shaping
        boolean inWaterfall = false;
        int waterfallTopY = Integer.MIN_VALUE;
        for (WaterfallSource wf : waterfalls) {
            double ds = circularDelta(wrappedS, wf.loopS, LOOP_LEN);
            double absDs = Math.abs(ds);
            if (absDs > wf.poolRadius + 16 || Integer.signum(relZ) != wf.side) {
                continue;
            }
            int absZ = Math.abs(relZ);
            int lipAbsZ = Math.abs(wf.lipRelZ);

            // Plunge pool & river outflow channel leading from waterfall base toward the canyon river
            double poolDist = Math.hypot(ds, Math.max(0, absZ - (lipAbsZ - 4)));
            if (absZ <= lipAbsZ + 1 && absZ >= Math.abs(corridorEdge) + 6 && absDs <= wf.poolRadius + 5) {
                double outflow = quintic(1.0 - absDs / (wf.poolRadius + 5.0))
                        * quintic(1.0 - Math.max(0.0, absZ - lipAbsZ) / 5.0);
                double targetPoolY = WATER_REL_Y - 4.0 - 3.0 * outflow;
                rawNatural = Mth.lerp(outflow * 0.92, rawNatural, Math.min(rawNatural, targetPoolY));
            }

            // Stepped cascade cliff face and upper mountain headwater basin behind the lip
            if (absZ >= lipAbsZ - 3) {
                double notch = quintic(1.0 - Math.min(1.0, absDs / (wf.halfWidth + 5.0)));
                if (absZ >= lipAbsZ + 2) {
                    // Ensure majestic tall cliff & alpine basin feeding the waterfall!
                    double basinFloor = wf.lipRelY - 2.0 + 18.0 * quintic((absZ - lipAbsZ - 8.0) / 22.0);
                    double rimWalls = wf.lipRelY + 12.0 + 20.0 * ridged;
                    double targetUpper = Mth.lerp(notch, Math.max(rawNatural, rimWalls), Math.max(rawNatural * 0.6, basinFloor));
                    rawNatural = Math.max(rawNatural, targetUpper);
                }
                if (absDs <= wf.halfWidth && absZ >= lipAbsZ - 3 && absZ <= lipAbsZ + 7) {
                    inWaterfall = true;
                    if (absZ >= lipAbsZ + 1) {
                        waterfallTopY = Math.max(waterfallTopY, wf.lipRelY);
                        rawNatural = Math.min(rawNatural, wf.lipRelY - 2.0);
                    } else {
                        // Stepped vertical waterfall face from lipRelY down into WATER_REL_Y
                        double stepFrac = Mth.clamp((absZ - (lipAbsZ - 3.0)) / 4.0, 0.0, 1.0);
                        double ledgeY = WATER_REL_Y + stepFrac * (wf.lipRelY - WATER_REL_Y);
                        rawNatural = Math.min(rawNatural, ledgeY - 1.0);
                        waterfallTopY = Math.max(waterfallTopY,
                                (int) Math.round(WATER_REL_Y + 2 + stepFrac * (wf.lipRelY - WATER_REL_Y - 1)));
                    }
                }
            }
            if (poolDist <= wf.poolRadius && absZ < lipAbsZ - 1 && absZ >= Math.abs(corridorEdge) + 6) {
                rawNatural = Math.min(rawNatural, WATER_REL_Y - 4.0);
            }
        }

        int naturalY = (int) Math.round(rawNatural);

        // Enforce railway corridor cut & station shoulder clearance
        int surfaceY = naturalY;
        int shoulderLimit = 6;
        if (relZ >= envelope.minCorridorRelZ() - shoulderLimit && relZ <= envelope.maxCorridorRelZ() + shoulderLimit) {
            if (relZ >= envelope.minCorridorRelZ() && relZ <= envelope.maxCorridorRelZ()) {
                // Inside trackbed: preserve deep gorges (< -4) for arch viaducts, otherwise grade flat to -1
                surfaceY = naturalY < -4 ? naturalY : -1;
            } else {
                // Station/shoulder buffer: prevent terrain from rising above rail level (-1) right next to doors
                double t = (Math.abs(relZ) - Math.abs(corridorEdge)) / (double) shoulderLimit;
                int maxAllowed = (int) Math.round(Mth.lerp(quintic(t), -1.0, Math.max(-1.0, naturalY)));
                surfaceY = Math.min(naturalY, maxAllowed);
            }
        }

        boolean viaduct = (relZ >= envelope.minCorridorRelZ() && relZ <= envelope.maxCorridorRelZ() && naturalY < -4)
                || canyonDepthFactor > 0.24;

        BiomeZone zone;
        if (canyonDepthFactor > 0.30) {
            zone = BiomeZone.WATERFALL_GORGE;
        } else if (coldWave > 0.22) {
            zone = BiomeZone.ALPINE_SNOW;
        } else if (industrialWave > 0.25) {
            zone = BiomeZone.CREATE_HIGHLANDS;
        } else {
            zone = BiomeZone.PINE_CRAGS;
        }

        double altitudeSnow = Mth.clamp((surfaceY - (36.0 - 28.0 * Math.max(0.0, coldWave))) / 18.0, 0.0, 1.0);
        double snowiness = Mth.clamp(Math.max(coldWave > 0.32 ? 0.85 : 0.0, altitudeSnow), 0.0, 1.0);

        return new ColumnSample(
                surfaceY,
                naturalY,
                zone,
                snowiness,
                ridged,
                viaduct,
                false,
                surfaceY,
                0.0,
                inWaterfall,
                waterfallTopY
        );
    }

    /**
     * Seamless transition {@code B -> T_IN (0..96m)}:
     * <ul>
     *   <li>{@code progress <= 0} (East halo touching B): exact open loop at {@code BC_SEAM_S + progress}.</li>
     *   <li>{@code 0 < progress < 72}: mountain spurs converge smoothly inward toward the track cutting.</li>
     *   <li>{@code 72 <= progress <= 96}: enclosed mountain ridge above the Create tunnel portal & bore.</li>
     * </ul>
     */
    private ColumnSample sampleTunnelEnter(double progress, int relZ) {
        if (progress <= 0.0) {
            return sampleOpenLoop(BC_SEAM_S + progress, relZ);
        }
        ColumnSample base = sampleOpenLoop(BC_SEAM_S, relZ);
        double approachAlpha = quintic(progress / 72.0);
        boolean roofed = progress >= 72.0;

        return blendIntoTunnelMountain(base, progress, approachAlpha, roofed, relZ, 717);
    }

    /** Enclosed tunnel mountain segment {@code T_MID (0..160m)}, periodic along its mountain roof so T_MID tiles cleanly. */
    private ColumnSample sampleTunnelBody(double progress, int relZ) {
        ColumnSample base = sampleOpenLoop(BC_SEAM_S, relZ);
        return blendIntoTunnelMountain(base, 96.0 + progress, 1.0, true, relZ, 717);
    }

    /**
     * Seamless transition {@code T_OUT (0..96m) -> C}:
     * <ul>
     *   <li>{@code 0 <= progress <= 24}: enclosed tunnel bore exiting through the East/West portal headwall.</li>
     *   <li>{@code 24 < progress < 96}: mountain cutting opens smoothly back out to {@code BC_SEAM_S}.</li>
     *   <li>{@code progress >= 96} (West halo touching C): exact open loop at {@code BC_SEAM_S + (progress - 96)}.</li>
     * </ul>
     */
    private ColumnSample sampleTunnelExit(double progress, int relZ) {
        int len = ScenerySegmentKind.TUNNEL_EXIT.lengthBlocks(); // 96
        if (progress >= len) {
            return sampleOpenLoop(BC_SEAM_S + (progress - len), relZ);
        }
        ColumnSample base = sampleOpenLoop(BC_SEAM_S, relZ);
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
        int minCorr = envelope.minCorridorRelZ();
        int maxCorr = envelope.maxCorridorRelZ();
        boolean inCorridor = relZ >= minCorr - 2 && relZ <= maxCorr + 2;

        double ridgeNoise = ridged3(tunnelCoord * 0.025, relZ * 0.022, 1.7, 3, salt);
        double detailNoise = fbm3(tunnelCoord * 0.06, relZ * 0.06, 3.1, 2, salt + 19);
        int targetMountainTop = envelope.clearanceHeight() + 26
                + (int) Math.round(28.0 * ridgeNoise + 6.0 * detailNoise + 0.35 * Math.abs(relZ));

        if (roofed) {
            int rockTop = Math.max(base.surfaceRelY(), targetMountainTop);
            return new ColumnSample(
                    inCorridor ? -1 : rockTop,
                    rockTop,
                    base.biome(),
                    Mth.clamp((rockTop - 34.0) / 18.0, base.snowiness(), 1.0),
                    Math.max(base.ruggedness(), ridgeNoise),
                    false,
                    true,
                    rockTop,
                    1.0,
                    false,
                    Integer.MIN_VALUE
            );
        }

        // Open portal approach cutting: outside the corridor, pull mountain ridges up & inward;
        // inside the corridor, transition smoothly from base surface/viaduct onto solid level roadbed (-1).
        int blendedSurface;
        if (inCorridor) {
            blendedSurface = (int) Math.round(Mth.lerp(alpha, base.surfaceRelY(), -1.0));
        } else {
            double distOut = relZ < minCorr ? (minCorr - 2 - relZ) : (relZ - (maxCorr + 2));
            double wallRise = quintic(Math.min(1.0, (distOut + 8.0 * alpha) / 18.0));
            double spurTarget = -1.0 + wallRise * (targetMountainTop + 1.0);
            blendedSurface = (int) Math.round(Mth.lerp(alpha, base.surfaceRelY(), Math.max(base.surfaceRelY(), spurTarget)));
        }

        return new ColumnSample(
                blendedSurface,
                blendedSurface,
                base.biome(),
                Mth.clamp(Math.max(base.snowiness(), (blendedSurface - 38.0) / 18.0), 0.0, 1.0),
                Mth.lerp(alpha, base.ruggedness(), Math.max(base.ruggedness(), ridgeNoise)),
                base.viaductZone() && alpha < 0.45,
                false,
                blendedSurface,
                alpha,
                alpha < 0.15 && base.waterfallChannel(),
                base.waterfallWaterTopRelY()
        );
    }

    /** 3D overhang density evaluation so tall cliffs gain natural vanilla-like rock overhangs and ledges. */
    public boolean hasCliffOverhang(ScenerySegmentKind segment, int localX, int relY, int relZ, ColumnSample col) {
        if (col.tunnelRoofed() || col.waterfallChannel() || relY <= 8 || relY > col.surfaceRelY() + 7) {
            return false;
        }
        int corridorBuffer = (relZ < 0 ? Math.abs(envelope.minCorridorRelZ()) : envelope.maxCorridorRelZ()) + 14;
        if (Math.abs(relZ) < corridorBuffer || col.ruggedness() < 0.52) {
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
        double heightFade = 1.0 - (relY - col.surfaceRelY()) / 8.0;
        return density3d * col.ruggedness() * heightFade > 0.36;
    }

    private List<WaterfallSource> planWaterfalls() {
        List<WaterfallSource> list = new ArrayList<>(4);
        int corrSouth = envelope.maxCorridorRelZ();
        int corrNorth = Math.abs(envelope.minCorridorRelZ());

        // Primary grand waterfall in Segment B's gorge (South cliff face, plus opposing North cascade!)
        double mainSouthS = 224.0 + 32.0 * (hashUnit(11) - 0.5);
        int southLipZ = Math.min(64, Math.max(corrSouth + 24, 38 + (int) (hashUnit(12) * 10)));
        int southLipY = 44 + (int) (hashUnit(13) * 22); // 44..66 blocks above rail level!
        list.add(new WaterfallSource(mainSouthS, 1, southLipZ, southLipY, 4 + (int) (hashUnit(14) * 3), 13));

        double mainNorthS = 252.0 + 28.0 * (hashUnit(21) - 0.5);
        int northLipZ = -Math.min(64, Math.max(corrNorth + 24, 36 + (int) (hashUnit(22) * 12)));
        int northLipY = 38 + (int) (hashUnit(23) * 20);
        list.add(new WaterfallSource(mainNorthS, -1, northLipZ, northLipY, 3 + (int) (hashUnit(24) * 3), 11));

        // Secondary alpine meltwater cascade in Segment D / A transition
        double alpineS = 548.0 + 36.0 * (hashUnit(31) - 0.5);
        int alpineSide = hashUnit(32) < 0.5 ? 1 : -1;
        int baseEdge = alpineSide > 0 ? corrSouth : corrNorth;
        int alpineLipZ = alpineSide * Math.min(66, Math.max(baseEdge + 26, 42 + (int) (hashUnit(33) * 12)));
        int alpineLipY = 40 + (int) (hashUnit(34) * 18);
        list.add(new WaterfallSource(alpineS, alpineSide, alpineLipZ, alpineLipY, 3, 10));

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
