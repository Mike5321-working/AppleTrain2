import com.mike5321.appletrain.scenery.SceneryPlan;
import java.util.List;

public class SceneryPlanTest {
    private static void check(boolean ok, String failure) {
        if (!ok) throw new AssertionError(failure);
    }

    public static void main(String[] args) {
        int cases = 0;
        for (long seed : new long[]{0, 1, 42, -123, 2026, Long.MAX_VALUE}) {
            for (double relief : new double[]{0, .5, .85, 1}) {
                var ride = new SceneryPlan(seed, relief, true);
                for (int x = -448; x <= 448; x++) {
                    for (int z = 20; z <= 28; z++) {
                        check(ride.ground(x, z) <= 2 && ride.ground(x, -z) <= 2, "window blocked by cliff");
                    }
                    for (int z = -19; z <= 19; z++) {
                        check(ride.ground(x, z) <= -1 && !ride.canPlant(x,z,3), "ride clearance");
                    }
                }
                check(ride.biome(-405, 12) == SceneryPlan.Biome.SNOW, "snow station");
                check(ride.biome(405, 12) == SceneryPlan.Biome.JUNGLE, "jungle station");
                check(ride.biome(0, -12) == SceneryPlan.Biome.FOREST, "bridge climate");
                check(ride.ground(0, 12) < -48 && ride.ground(0, 46) < -48, "gorge");
                var plan = new SceneryPlan(seed, relief);
                var repeat = new SceneryPlan(seed, relief);
                check(plan.sites().equals(repeat.sites()), "unstable sites");
                check(plan.canPlant(0, 80, 3), "clear ground rejected");
                check(!plan.canPlant(0, 21, 3), "crown crosses rail clearance");
                check(!plan.canPlant(0, 63, 3), "crown crosses building");
                check(plan.sites().size() == 5, "incomplete itinerary");
                for (var site : plan.sites()) {
                    check(site.floors() >= 2 && site.floors() <= 5, "floor count");
                    for (int x = site.x() - site.halfWidth(); x <= site.x() + site.halfWidth(); x++) {
                        for (int z = site.z() - site.halfDepth(); z <= site.z() + site.halfDepth(); z++) {
                            for (var t : SceneryPlan.Train.values()) {
                                check(Math.abs(SceneryPlan.center(t, x) - z) > SceneryPlan.CLEARANCE, "overlap");
                            }
                            check(plan.ground(x, z) < site.baseY() && !plan.canPlant(x, z, 2), "foundation");
                        }
                    }
                }
                for (var train : SceneryPlan.Train.values()) {
                    var cars = plan.consist(train, 6);
                    check(cars.size() == 9 && cars.equals(repeat.consist(train, 6)), "consist");
                    for (int x = -1024; x <= 1024; x++) {
                        var view = plan.at(train, x);
                        var track = view.track();
                        check(track.railY() == 0 && view.separation() >= 24, "rail level / spacing");
                        check(Math.abs(track.z() - SceneryPlan.center(train, x + 1)) < .37, "sharp turn");
                        if (Math.abs(x) <= 288) {
                            check(view.biome() == SceneryPlan.Biome.FOREST && view.separation() == 24, "meeting");
                        }
                        if (Math.abs(x) >= 800) check(view.biome() == (train == SceneryPlan.Train.ONE ? SceneryPlan.Biome.SNOW : SceneryPlan.Biome.JUNGLE), "home biome");
                        if (Math.abs(x) <= 72) check(track.bridge(), "broken viaduct");
                        int z0 = (int) Math.round(track.z());
                        for (int z = z0 - 7; z <= z0 + 7; z++) {
                            if (Math.abs(z - track.z()) <= SceneryPlan.CLEARANCE) {
                                check(plan.ground(x, z) <= -1 && !plan.canPlant(x, z, 3), "blocked track");
                            }
                        }
                        check(plan.ground(x, z0 + 32) == repeat.ground(x, z0 + 32), "unstable terrain");
                        cases++;
                    }
                }
            }
        }
        System.out.println("PASS: " + cases + " track sections across 24 plans");
        var example = new SceneryPlan(42, .85);
        System.out.println(example.sites());
        for (int x : List.of(-840, -544, -288, 0, 840)) {
            System.out.println("x = " + x);
            for (var train : SceneryPlan.Train.values()) System.out.println(example.at(train, x));
        }
    }
}
