package com.mike5321.appletrain.scenery;

import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic state-machine route graph over continuous mileage {@code m >= 0}:
 * <ul>
 *   <li>Normal lap (length 640m): {@code A (160m) -> B (160m) -> C (160m) -> D (160m)}</li>
 *   <li>Tunnel lap (length 992m, triggered with probability {@code tunnelProbability} per lap):
 *       {@code A (160m) -> B (160m) -> T_IN (96m) -> T_MID (160m) -> T_OUT (96m) -> C (160m) -> D (160m)}</li>
 * </ul>
 *
 * <p>Because {@code D -> A}, {@code B -> C}, and {@code B -> T_IN -> T_MID -> T_OUT -> C} share
 * exact boundary cross-sections, every lap transition is 100% seamless regardless of whether the
 * current or next lap branches into a tunnel.
 */
public final class SceneryLoopGraph {
    public static final int NORMAL_LAP_METRES = ScenerySegmentKind.LOOP_CYCLE_BLOCKS; // 640
    public static final int TUNNEL_BRANCH_EXTRA_METRES =
            ScenerySegmentKind.TUNNEL_ENTER.lengthBlocks()
                    + ScenerySegmentKind.TUNNEL_BODY.lengthBlocks()
                    + ScenerySegmentKind.TUNNEL_EXIT.lengthBlocks(); // 96 + 160 + 96 = 352
    public static final int TUNNEL_LAP_METRES = NORMAL_LAP_METRES + TUNNEL_BRANCH_EXTRA_METRES; // 992

    /** Portal mouth offset from T_IN start (train enters enclosed bore in the final 24m of T_IN). */
    public static final double PORTAL_ENTER_DEPTH = ScenerySegmentKind.TUNNEL_ENTER.lengthBlocks() - 24.0; // 72m
    /** Portal exit offset from T_OUT start (train leaves enclosed bore after the first 24m of T_OUT). */
    public static final double PORTAL_EXIT_DEPTH = 24.0;
    /** Smooth light transition ramp length (in blocks) across each tunnel portal. */
    public static final double ENCLOSURE_RAMP_METRES = 28.0;

    public record Occurrence(
            ScenerySegmentKind kind,
            long lap,
            long startMetres,
            long endMetres
    ) {
        public int length() {
            return (int) (endMetres - startMetres);
        }
    }

    private SceneryLoopGraph() {
    }

    /** Deterministic per-lap tunnel decision shared identically by server and all clients. */
    public static boolean lapHasTunnel(long seed, long lap, float tunnelProbability) {
        float p = Mth.clamp(tunnelProbability, 0.0f, 1.0f);
        if (p <= 0.0f) return false;
        if (p >= 1.0f) return true;
        return hashToUnitDouble(seed, lap) < p;
    }

    public static int lapLength(long seed, long lap, float tunnelProbability) {
        return lapHasTunnel(seed, lap, tunnelProbability) ? TUNNEL_LAP_METRES : NORMAL_LAP_METRES;
    }

    /**
     * Collects all segment occurrences intersecting the mileage window {@code [minMetres, maxMetres]}.
     * Supports negative {@code minMetres} (e.g. behind the locomotive at {@code D = 0} by wrapping
     * seamlessly backward into negative laps {@code -1, -2, ...} where {@code D -> A} connects!).
     */
    public static List<Occurrence> queryWindow(long seed, float tunnelProbability, double minMetres, double maxMetres) {
        List<Occurrence> result = new ArrayList<>(8);
        if (maxMetres < minMetres) return result;

        // Walk forward from lap 0 if maxMetres >= 0
        if (maxMetres >= 0.0) {
            long cursor = 0L;
            long lap = 0L;
            while (cursor <= Math.ceil(maxMetres)) {
                boolean tunnel = lapHasTunnel(seed, lap, tunnelProbability);
                int len = tunnel ? TUNNEL_LAP_METRES : NORMAL_LAP_METRES;
                if (cursor + len >= Math.floor(minMetres)) {
                    appendLapOccurrences(result, lap, cursor, tunnel, minMetres, maxMetres);
                }
                cursor += len;
                lap++;
            }
        }

        // Walk backward from lap -1 if minMetres < 0 (behind train at departure: seamless D -> A!)
        if (minMetres < 0.0) {
            List<Occurrence> pre = new ArrayList<>(4);
            long cursorEnd = 0L;
            long lap = -1L;
            while (cursorEnd >= Math.floor(minMetres)) {
                boolean tunnel = lapHasTunnel(seed, lap, tunnelProbability);
                int len = tunnel ? TUNNEL_LAP_METRES : NORMAL_LAP_METRES;
                long cursorStart = cursorEnd - len;
                if (cursorEnd >= Math.floor(minMetres) && cursorStart <= Math.ceil(maxMetres)) {
                    appendLapOccurrences(pre, lap, cursorStart, tunnel, minMetres, maxMetres);
                }
                cursorEnd = cursorStart;
                lap--;
            }
            pre.addAll(result);
            return pre;
        }

        return result;
    }

    private static void appendLapOccurrences(
            List<Occurrence> out,
            long lap,
            long lapStart,
            boolean tunnel,
            double minMetres,
            double maxMetres
    ) {
        ScenerySegmentKind[] order = tunnel
                ? new ScenerySegmentKind[]{
                        ScenerySegmentKind.A,
                        ScenerySegmentKind.B,
                        ScenerySegmentKind.TUNNEL_ENTER,
                        ScenerySegmentKind.TUNNEL_BODY,
                        ScenerySegmentKind.TUNNEL_EXIT,
                        ScenerySegmentKind.C,
                        ScenerySegmentKind.D
                }
                : new ScenerySegmentKind[]{
                        ScenerySegmentKind.A,
                        ScenerySegmentKind.B,
                        ScenerySegmentKind.C,
                        ScenerySegmentKind.D
                };

        long pos = lapStart;
        for (ScenerySegmentKind kind : order) {
            long end = pos + kind.lengthBlocks();
            if (end >= Math.floor(minMetres) && pos <= Math.ceil(maxMetres)) {
                out.add(new Occurrence(kind, lap, pos, end));
            }
            pos = end;
        }
    }

    /**
     * Computes smooth tunnel enclosure {@code [0.0, 1.0]} at virtual route position {@code routeMetres}.
     * {@code 0.0} = open sky, {@code 1.0} = deep inside the enclosed tunnel bore.
     */
    public static float tunnelEnclosureAt(long seed, float tunnelProbability, double routeMetres) {
        List<Occurrence> nearby = queryWindow(seed, tunnelProbability, routeMetres - 48.0, routeMetres + 48.0);
        float maxEnclosure = 0.0f;
        for (int i = 0; i < nearby.size(); i++) {
            Occurrence occ = nearby.get(i);
            if (occ.kind() == ScenerySegmentKind.TUNNEL_ENTER) {
                // Find the end of the contiguous tunnel span (T_IN -> T_MID -> T_OUT)
                double boreStart = occ.startMetres() + PORTAL_ENTER_DEPTH;
                double boreEnd = occ.endMetres();
                for (int j = i + 1; j < nearby.size(); j++) {
                    Occurrence next = nearby.get(j);
                    if (next.kind() == ScenerySegmentKind.TUNNEL_BODY) {
                        boreEnd = next.endMetres();
                    } else if (next.kind() == ScenerySegmentKind.TUNNEL_EXIT) {
                        boreEnd = next.startMetres() + PORTAL_EXIT_DEPTH;
                        break;
                    } else {
                        break;
                    }
                }
                float enter = smoothstep((routeMetres - (boreStart - ENCLOSURE_RAMP_METRES * 0.5)) / ENCLOSURE_RAMP_METRES);
                float exit = smoothstep(((boreEnd + ENCLOSURE_RAMP_METRES * 0.5) - routeMetres) / ENCLOSURE_RAMP_METRES);
                maxEnclosure = Math.max(maxEnclosure, enter * exit);
            } else if (occ.kind() == ScenerySegmentKind.TUNNEL_BODY && routeMetres >= occ.startMetres() && routeMetres <= occ.endMetres()) {
                maxEnclosure = 1.0f;
            }
        }
        return Mth.clamp(maxEnclosure, 0.0f, 1.0f);
    }

    private static float smoothstep(double u) {
        double t = Mth.clamp(u, 0.0, 1.0);
        return (float) (t * t * (3.0 - 2.0 * t));
    }

    static double hashToUnitDouble(long seed, long index) {
        long v = seed ^ (index * 0x9E3779B97F4A7C15L + 0xBF58476D1CE4E5B9L);
        v = (v ^ (v >>> 30)) * 0xBF58476D1CE4E5B9L;
        v = (v ^ (v >>> 27)) * 0x94D049BB133111EBL;
        v = v ^ (v >>> 31);
        return (v >>> 11) * 0x1.0p-53;
    }
}
