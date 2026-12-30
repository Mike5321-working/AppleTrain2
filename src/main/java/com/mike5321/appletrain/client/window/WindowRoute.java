package com.mike5321.appletrain.client.window;

import static java.lang.Math.*;

/** Metres in the virtual landscape. One seed and one mileage axis for both lines. */
public final class WindowRoute {
    private WindowRoute() {}
    public enum Region { ALPINE, JUNGLE, AMBER }
    public static final double DISTRICT = 320;
    public static final int PREVIEW_SECONDS = 46;
    public static final long SAMPLE = 82761;
    public static final int REVIEW_SECONDS = 33;

    /** Landmarks on the demonstration seed. Start just before each event, at 20 ticks/s. */
    public enum Stop {
        START(0), FALLS(180), TUNNEL(310), PARALLEL(460);
        private final int tick;
        Stop(int tick) { this.tick = tick; }
        public int tick() { return tick; }
        public String command() { return name().toLowerCase(java.util.Locale.ROOT); }
    }
    public record Frame(long seed, double metres, double seconds, float snow,
                        float dusk, float night, float fog, boolean doubleTrack) {}

    public static Region biome(long seed, long district) {
        long group=floorDiv(district,3);
        long offset=group==0 ? seed : (long)(random(seed,group,91)*3);
        return switch(floorMod(offset + district,3)) {
            case 0 -> Region.ALPINE;
            case 1 -> Region.JUNGLE;
            default -> Region.AMBER;
        };
    }
    public static long district(double x) { return (long)floor(x / DISTRICT + .5); }

    static double random(long seed, long i, int stream) {
        long v = seed + 341873128712L*i + 132897987541L*stream;
        v = (v ^ (v >>> 30)) * 0xbf58476d1ce4e5b9L;
        v = (v ^ (v >>> 27)) * 0x94d049bb133111ebL;
        return ((v ^ (v >>> 31)) >>> 11) * 0x1.0p-53;
    }

    static double smooth(double u) {
        u = clamp(u,0,1);
        return u*u*(3-2*u);
    }
    static double mouth(long seed, long district) {
        return district * DISTRICT + 119 + 15*random(seed,district,15);
    }
    static double exit(long seed, long district) {
        return district * DISTRICT + 190 + 20*random(seed,district,16);
    }
    public static float climate(long seed, double x, Region target) {
        long a = (long)floor(x / DISTRICT);
        double t = smooth((x-mouth(seed,a))/(exit(seed,a)-mouth(seed,a)));
        return (float)((biome(seed,a)==target ? 1-t : 0) + (biome(seed,a+1)==target ? t : 0));
    }

    /** Straight level track in the meeting zone, easing into the remote line at each end. */
    public static double parallelDepth(double xFromStation) {
        return 12 + 54*smooth((abs(xFromStation)-43)/96);
    }

    public static double advance(double metres, double kmh, double elapsedSeconds) {
        return metres + kmh * elapsedSeconds / 3.6;
    }

    // Integral of smoothstep from 0 to u. A stop freezes position without freezing water or snow.
    private static double ramp(double u) {
        if (u <= 0) return 0;
        if (u >= 1) return u - .5;
        return u*u*u*(1-.5*u);
    }
    public static float enclosure(long seed, double x) {
        long k=(long)floor(x/DISTRICT);
        return (float)(smooth((x-mouth(seed,k)+8)/15)*smooth((exit(seed,k)-x+8)/15));
    }

    /** A moving panorama for a seated passenger, independent of physical train speed. */
    public static Frame cabin(long seed, double time, boolean doubleTrack) {
        double x=28 + 24*time - 16*ramp((time-19)/2);
        return new Frame(seed,x,time,climate(seed,x,Region.ALPINE),
                climate(seed,x,Region.AMBER),0,.1f,doubleTrack);
    }

    public static Frame preview(long seed, double time, boolean doubleTrack) {
        // Coast to the hydro plant, wait two seconds, accelerate again.
        double x = 320 + 21*(time - 20 - 4*ramp((time-18)/4) + 4*ramp((time-24)/4) - 2*ramp((time-44)/2));
        return new Frame(seed,x,time,climate(seed,x,Region.ALPINE),
                climate(seed,x,Region.AMBER),0,.1f,doubleTrack);
    }
}
