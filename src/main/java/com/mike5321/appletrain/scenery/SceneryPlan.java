package com.mike5321.appletrain.scenery;

import java.util.List;

/**
 * Deterministic route planner. X is signed distance from the meeting point, Y=0 is rail level.
 * All values are in blocks. No world writes, registry access, or per-player randomness.
 */
public final class SceneryPlan {
    private final long seed;
    private final double relief;
    private final List<Site> sites;
    private final boolean straight;
    public static final int CLEARANCE = 7;
    public static final int PARALLEL_END = 288;
    public static final int APPROACH_END = 800;
    private static final int DECK = -1;

    public SceneryPlan(long seed, double relief) {
        this(seed, relief, false);
    }

    // The ride uses vanilla straight rails, so keep the parallel section through both approaches.
    public SceneryPlan(long seed, double relief, boolean straight) {
        this.straight = straight;
        if (!(relief >= 0 && relief <= 1)) throw new IllegalArgumentException("relief must be 0..1");
        this.seed = seed;
        this.relief = relief;
        this.sites = planSites();
    }

    public enum Train {
        ONE(-1, Biome.SNOW), TWO(1, Biome.JUNGLE);
        final int side;
        final Biome home;

        Train(int side, Biome home) {
            this.side = side;
            this.home = home;
        }
    }

    public enum Car { SNOWPLOW, BOILER, COACH, SLEEPER, DINER, OBSERVATION, TENDER, FREIGHT, CABOOSE }
    public List<Car> consist(Train train, int coaches) {
        if (coaches < 1 || coaches > 12) throw new IllegalArgumentException("coaches must be 1..12");
        var cars = new java.util.ArrayList<Car>();
        cars.add(train == Train.ONE ? Car.SNOWPLOW : Car.BOILER);
        cars.add(train == Train.ONE ? Car.SLEEPER : Car.TENDER);
        for (int i = 0; i < coaches; i++) {
            boolean special = (train == Train.TWO || i == coaches / 2) && sample(i, train.side, 5) < .35;
            cars.add(special ? (train == Train.ONE ? Car.DINER : Car.FREIGHT) : Car.COACH);
        }
        cars.add(train == Train.ONE ? Car.OBSERVATION : Car.CABOOSE);
        return List.copyOf(cars);
    }

    public enum Biome { SNOW, FOREST, JUNGLE }
    public enum Landmark { SPILLWAY, ENGINE_HOUSE, LOOKOUT }
    public record Track(double z, int railY, int groundY, boolean bridge) {}
    public record View(Train train, Track track, double separation, Biome biome, double homeWeight) {}
    public record Site(Landmark kind, int x, int z, int halfWidth, int halfDepth, int baseY, int floors) {}

    // A quintic transition keeps slope and curvature continuous at both joins.
    static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * t * (10 + t * (6 * t - 15));
    }

    static double homeWeight(double x) {
        return ease((Math.abs(x) - PARALLEL_END) / (APPROACH_END - PARALLEL_END));
    }

    public static double center(Train train, double x) {
        return train.side * (12 + 100 * homeWeight(x));
    }

    private double distance(int x, int z) {
        return Math.abs(Math.abs(z) - (straight ? 12 : center(Train.TWO, x)));
    }

    double sample(int x, int z, int channel) {
        long v = seed + 341873128712L * x + 132897987541L * z + 42317861L * channel;
        v = (v ^ (v >>> 30)) * 0xbf58476d1ce4e5b9L;
        v = (v ^ (v >>> 27)) * 0x94d049bb133111ebL;
        return ((v ^ (v >>> 31)) >>> 11) * 0x1.0p-53;
    }

    double noise(int x, int z, int scale, int channel) {
        int i = Math.floorDiv(x, scale);
        int j = Math.floorDiv(z, scale);
        double u = ease(Math.floorMod(x, scale) / (double) scale);
        double v = ease(Math.floorMod(z, scale) / (double) scale);
        double a = sample(i, j, channel) * (1 - u) + sample(i + 1, j, channel) * u;
        double b = sample(i, j + 1, channel) * (1 - u) + sample(i + 1, j + 1, channel) * u;
        return (a * (1 - v) + b * v) * 2 - 1;
    }

    public Biome biome(int x, int z) {
        // Dither the tree line in patches. Both trains see the same material at (x,z).
        if (straight) {
            double boundary = x + 48 * noise(x, z, 36, 3);
            return boundary < -155 ? Biome.SNOW : boundary > 155 ? Biome.JUNGLE : Biome.FOREST;
        }
        if (homeWeight(x) <= .5 + .36 * noise(x, z, 32, 3)) return Biome.FOREST;
        return z < 0 ? Train.ONE.home : Train.TWO.home;
    }

    public int ground(int x, int z) {
        double d = distance(x, z);
        double wall = ease((d - CLEARANCE) / (38 - 23 * relief));
        double ridge = 28 * noise(x, z, 90, 1) + 8 * noise(x, z, 17, 2);
        double gorge = 1 - ease((Math.abs((double) x) - 72) / 64);
        double river = 1 - ease((Math.abs((double) z) - 25) / 30);
        double natural = (10 + 32 * relief) * wall + (.35 + relief) * ridge
                - (26 + 36 * relief) * gorge * river;
        if (straight) {
            // Keep the two decks and the future connecting gangway clear, including between tracks.
            if (Math.abs(z) <= 19) return (int) Math.round(-1 - gorge * (55 + 5 * noise(x, z, 36, 8)));
            // A low wooded shelf at window height, then a steep, irregular distant wall.
            // Blend the canyon all the way to the shelf so there is no abrupt track-side cliff.
            double offset = Math.abs(z) - 19;
            double shelf = -1 - 55 * gorge + ease(offset / 9) * (5 * noise(x, z, 24, 9) - 3);
            double setback = 13 + 4 * noise(x, z, 30, 10);
            natural = shelf + (natural - shelf) * ease((offset - setback) / (31 - 14 * relief));
            // Carve the forebay so the turbines, falls and pool stay visible from both tracks.
            if (z > 19 && z < 100 && Math.abs(x) < 60) {
                double edge = Math.abs(x) + 7 * noise(x, z, 10, 6);
                double bowl = 1 - ease((edge - 32) / 21.0);
                double terrace = -58 + 67 * ease((z - 52) / 12.0);
                terrace += 13 * noise(x, z, 12, 7) * ease((z - 55) / 9.0);
                natural += (terrace - natural) * bowl * (1 - ease((z-74)/26.0));
            }
            if (Math.abs(z) > 68) natural += 42 * ease((Math.abs(z)-68)/44.0);
        }
        // Cut high ground. Preserve deep voids beneath a continuous, level bridge.
        int y = (int) Math.round(natural);
        if (d <= CLEARANCE) return y < -5 ? y : DECK;
        return y;
    }

    public View at(Train train, int x) {
        double z = straight ? train.side * 12 : center(train, x);
        int column = (int) Math.round(z);
        int ground = ground(x, column);
        return new View(train, new Track(z, 0, ground, ground < DECK), 2 * Math.abs(z),
                biome(x, column), straight ? ease((Math.abs(x) - 107) / 96.0) : homeWeight(x));
    }

    public boolean canPlant(int x, int z, int crownRadius) {
        if (straight && (Math.abs(z) <= 20 + crownRadius || (Math.abs(x) <= 32 && z > 0 && z < 61)
                || (z > 0 && z < 48 && (Math.abs(x + 260) < 24 || Math.abs(x - 268) < 14)))) return false;
        if (crownRadius < 0 || crownRadius > 12) return false;
        for (int dx = -crownRadius; dx <= crownRadius; dx++) {
            if (distance(x + dx, z) <= CLEARANCE + crownRadius) return false;
        }
        for (Site site : sites()) {
            if (Math.abs((long) x - site.x) <= site.halfWidth + crownRadius
                    && Math.abs((long) z - site.z) <= site.halfDepth + crownRadius) return false;
        }
        return true;
    }

    // Generate sites once per itinerary. Put the spillway on the lip above the shared gorge.
    public List<Site> sites() {
        return sites;
    }

    private List<Site> planSites() {
        if (straight) return List.of(
                new Site(Landmark.SPILLWAY, 0, 50, 27, 5, -5, 4),
                new Site(Landmark.ENGINE_HOUSE, -260, 38, 18, 6, -3, 3),
                new Site(Landmark.LOOKOUT, 268, 39, 8, 6, 0, 5));
        return List.of(site(Landmark.SPILLWAY, 0, 54, 26, 7),
                site(Landmark.ENGINE_HOUSE, -840, -160, 17, 10),
                site(Landmark.LOOKOUT, -840, 160, 12, 8),
                site(Landmark.LOOKOUT, 840, -160, 12, 8),
                site(Landmark.ENGINE_HOUSE, 840, 160, 17, 10));
    }

    private Site site(Landmark kind, int x, int z, int w, int d) {
        int base = Integer.MIN_VALUE;
        for (int i = x - w; i <= x + w; i++) {
            if (distance(i, z) <= d + CLEARANCE) throw new IllegalArgumentException("Track overlap");
            for (int j = z - d; j <= z + d; j++) base = Math.max(base, ground(i, j) + 1);
        }
        int floors = 2 + (int) (sample(x, z, 4) * 4);
        return new Site(kind, x, z, w, d, base, floors);
    }
}
