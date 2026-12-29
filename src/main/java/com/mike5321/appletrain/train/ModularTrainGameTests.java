package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ModularTrainGameTests {
    private static final BlockPos ORIGIN = new BlockPos(-28, 160, -128);
    private static final TrainBox COACH = new TrainBox(new BlockPos(43, 86, 8), new BlockPos(20, 80, 0));
    private static final TrainTemplate.Marker LAMP = new TrainTemplate.Marker(
            "lamp", TrainTemplate.Purpose.DEVICE, new BlockPos(2, 6, 4), Direction.DOWN, 1, 1, 0);
    private static final TrainTemplate.Marker PORT = new TrainTemplate.Marker(
            "right", TrainTemplate.Purpose.SIDE, new BlockPos(5, 3, 0), Direction.NORTH, 1, 2, 3);

    private ModularTrainGameTests() {}

    static void rejects(GameTestHelper test, Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            test.assertTrue(expected.getMessage() != null && !expected.getMessage().isEmpty(), "Missing diagnostic for " + message);
            return;
        }
        test.fail("Unexpected success: " + message);
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void boundedScenerySlices(GameTestHelper test) {
        int slice = SceneBlocks.SLICE;
        BlockState[] source = new BlockState[slice * 2 + 1];
        java.util.Arrays.fill(source, Blocks.AIR.defaultBlockState());
        for (int i = slice; i < 2 * slice; i += 2) source[i] = Blocks.GLASS.defaultBlockState();
        source[2 * slice] = Blocks.SNOW_BLOCK.defaultBlockState();
        int[] decoded = new int[source.length];
        for (int offset : new int[]{2 * slice, 0, slice}) {
            CompoundTag packet = new CompoundTag();
            int count = SceneBlocks.encode(packet, source, offset);
            test.assertTrue(count == (offset == 0 ? 2 : offset == slice ? slice : 1), "Unexpected wire size");
            test.assertTrue(SceneBlocks.decode(packet, decoded, offset) == count, "Slice rejected");
        }
        for (int i = 0; i < source.length; i++) {
            test.assertTrue(decoded[i] == Block.getId(source[i]), "Lost block state");
        }
        CompoundTag invalid = new CompoundTag();
        invalid.putIntArray("Runs", new int[]{Integer.MAX_VALUE, 3});
        test.assertTrue(SceneBlocks.decode(invalid, decoded, 0) == 0 && SceneBlocks.decode(invalid, decoded, 1) == 0,
                "Accepted unbounded or misaligned slice");
        invalid.putIntArray("Runs", new int[]{1, 2, -1, 3});
        test.assertTrue(SceneBlocks.decode(invalid, decoded, 0) == 0, "Accepted negative run");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void exactOdometerAndStops(GameTestHelper test) {
        Journey odometer = new Journey();
        rejects(test, () -> odometer.setSpeed(10), "dispatch while preparing");
        odometer.ready();
        odometer.setSpeed(72);
        for (int i = 0; i < 200; i++) odometer.advance(Long.MAX_VALUE);
        test.assertTrue(odometer.distance() == 200, "72 km/h for ten seconds");
        odometer.setSpeed(0);
        for (int i = 0; i < 100; i++) odometer.advance(Long.MAX_VALUE);
        test.assertTrue(odometer.distance() == 200 && odometer.phase() == Journey.Phase.STOPPED, "Paused five seconds");
        Journey resumed = Journey.load(odometer.save());
        resumed.setSpeed(36);
        for (int i = 0; i < 200; i++) resumed.advance(Long.MAX_VALUE);
        test.assertTrue(resumed.distance() == 300, "36 km/h after loading");
        resumed.setSpeed(357);
        int arrivals = 0;
        for (int i = 0; i < 100; i++) if (resumed.advance(317)) arrivals++;
        test.assertTrue(arrivals == 1 && resumed.distance() == 317 && resumed.speed() == 0, "Exact single arrival");
        resumed.retire(false);
        rejects(test, () -> resumed.setSpeed(5), "dispatch while recycling");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void reverseSelectionAxesAndDrafts(GameTestHelper test) {
        test.assertTrue(COACH.volume() == 1512 && COACH.length() == 24 && COACH.width() == 9, "Inclusive box across chunks");
        TrainBox wheels = COACH.at(ORIGIN, 0, 4);
        TrainBox floor = COACH.at(ORIGIN, 2, 4);
        test.assertTrue(wheels.world(new BlockPos(0, 2, 4)).equals(ORIGIN.above(2)), "Default wheel reference");
        test.assertTrue(floor.min().getY() == 158 && floor.world(new BlockPos(0, 2, 4)).equals(ORIGIN), "Manual floor reference");
        TrainTemplate.Spawn spawn = new TrainTemplate.Spawn(new BlockPos(3, 3, 4), 90);
        TrainTemplate coach = TrainTemplate.car("coach", COACH).edit(new BlockPos(1, 2, 4), List.of(spawn), List.of(PORT));
        TrainTemplate resized = coach.reselect(new TrainBox(COACH.min().offset(-2, -1, -1), COACH.max()));
        test.assertTrue(resized.box().world(resized.anchor()).equals(COACH.world(coach.anchor()))
                && resized.box().world(resized.markers().getFirst().pos()).equals(COACH.world(PORT.pos()))
                && resized.box().world(resized.spawns().getFirst().feet()).equals(COACH.world(spawn.feet())),
                "Reselecting must preserve absolute markers");
        test.assertTrue(TrainTemplate.load(resized.save()).equals(resized) && resized.revision() > coach.revision(), "Template revision");
        rejects(test, () -> new TrainBox(BlockPos.ZERO, new BlockPos(256, 1, 1)).checkSize(), "oversized template");
        TrainPlan plan = new TrainPlan("map1", 1, ORIGIN, List.of(), "").set(1, List.of("engine"))
                .set(2, List.of("coach", "sleeper")).set(3, List.of("dining")).set(4, List.of("coach"));
        rejects(test, () -> plan.set(2, List.of()), "empty pool");
        rejects(test, () -> plan.set(2, List.of("coach", "coach")), "duplicate weight");
        test.assertTrue(TrainPlan.load(plan.save()).draw(42).equals(plan.draw(42)) && plan.draw(42).size() == 4, "Reproducible draw");
        test.assertTrue(plan.move(1, 3).move(4, 0).slots().size() == 3 && plan.slots().size() == 4, "Frozen plan unaffected by edits");
        test.succeed();
    }

    private static TrainTemplate scene(String name, String entry, String exit, int length, TrainTemplate.Layer layer) {
        var format = new TrainTemplate.Scenery(layer, 0, 1, entry, exit, 0, null);
        return new TrainTemplate(name, 1, new TrainBox(BlockPos.ZERO, new BlockPos(length - 1, 2, 2)),
                null, List.of(), List.of(), format);
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void routesAreFrozenAndCameraIndependent(GameTestHelper test) {
        var scenes = Map.of("snow", scene("snow", "open", "open", 32, TrainTemplate.Layer.TRACK),
                "trees", scene("trees", "open", "open", 32, TrainTemplate.Layer.LEFT),
                "portal", scene("portal", "open", "dark", 16, TrainTemplate.Layer.SLICE),
                "tunnel", scene("tunnel", "dark", "dark", 64, TrainTemplate.Layer.SLICE),
                "exit", scene("exit", "dark", "open", 16, TrainTemplate.Layer.SLICE));
        var loop = new RoutePlan("loop", RoutePlan.Mode.INFINITE, List.of("snow+trees", "portal", "tunnel", "exit"));
        Itinerary line = loop.resolve(scenes, 1);
        Itinerary.Occurrence mark = line.window(1, 31).getFirst();
        test.assertTrue(mark.x(-60, 32) == -60 && mark.x(-60, 96) == 4, "64 m spacing in world coordinates");
        test.assertTrue(line.window(-10, 1).size() == 2 && line.lap(385) == 3, "Negative offsets and wrap");
        var random = new RoutePlan("choice", RoutePlan.Mode.RANDOM, List.of("portal|snow", "tunnel|snow", "exit|snow"));
        for (int i = 0; i < 32; i++) {
            Itinerary chosen = random.resolve(scenes, i);
            test.assertTrue(chosen.equals(Itinerary.load(chosen.save())) && chosen.equals(random.resolve(scenes, i)), "Route changed on reload");
            test.assertTrue(chosen.segments().get(1).layers().contains("tunnel") == chosen.segments().getFirst().layers().contains("portal"),
                    "Random path crossed incompatible seams");
        }
        rejects(test, () -> new RoutePlan("bad", RoutePlan.Mode.RANDOM, List.of("snow|portal", "snow")).resolve(scenes, 1), "hidden dead end");
        rejects(test, () -> new RoutePlan("bad", RoutePlan.Mode.INFINITE, List.of("snow", "portal")).resolve(scenes, 1), "loop seam");
        rejects(test, () -> new RoutePlan("bad", RoutePlan.Mode.FIXED, List.of("snow+snow")).resolve(scenes, 1), "same layer");
        test.succeed();
    }

    private static CarInstance coach(int number, int offset) {
        return new CarInstance(UUID.randomUUID(), number, "coach", 42,
                COACH.at(ORIGIN.offset(offset, 0, 0), 2, 4), List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), 90)),
                List.of(CarInstance.room(number, "A")), List.of(LAMP, PORT));
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void runRecoveryAndPublicView(GameTestHelper test) {
        TrainData data = new TrainData();
        TrainPlan plan = new TrainPlan("test", 1, ORIGIN, List.of(new TrainPlan.Slot(List.of("coach"))), "");
        data.plans.put(plan.name(), plan);
        data.selected = "test";
        TrainRun run = new TrainRun(Journey.Mode.STANDALONE, plan, 91127, List.of(coach(1, 0)), Itinerary.EMPTY, Map.of());
        data.active = run;
        run.journey.ready();
        run.journey.setSpeed(72);
        run.journey.advance(Long.MAX_VALUE);
        run.keys.put(UUID.randomUUID(), "private_room");
        var provider = test.getLevel().registryAccess();
        TrainData loaded = TrainData.load(data.save(new CompoundTag(), provider), provider);
        test.assertTrue(loaded.service.restoring && loaded.active.id.equals(run.id) && loaded.active.seed == run.seed
                && loaded.active.cars.equals(run.cars) && loaded.active.journey.units() == 72 && loaded.active.keys.equals(run.keys),
                "Recovery must keep the original car and assignment");
        TrainView view = TrainView.load(run.view(test.getLevel()).save());
        test.assertTrue(view.cars().getFirst().rooms().isEmpty() && view.cars().getFirst().spawns().isEmpty()
                && view.cars().getFirst().markers().isEmpty() && !view.save().toString().contains("private_room")
                && !view.save().contains("Seed"), "Private data in passenger summary");
        test.assertTrue(view.units() == run.journey.units() && view.speed() == 72, "Public odometer mismatch");
        test.succeed();
    }

    private static TrainView sampleView(UUID run, long tick, long units, int speed) {
        return new TrainView(run, run, Journey.Mode.STANDALONE,
                speed == 0 ? Journey.Phase.STOPPED : Journey.Phase.RUNNING,
                ORIGIN, List.of(), tick, units, speed, Long.MAX_VALUE, "line", 1, 0, "", 0, null, Set.of(), 0);
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void confirmedPlaybackNeverRewinds(GameTestHelper test) {
        UUID id = UUID.randomUUID(), other = UUID.randomUUID();
        TrainPlayback clock = new TrainPlayback();
        clock.sync(sampleView(id, 20, 720, 72), 93);
        test.assertTrue(clock.distance(94, 0.5f) == 10, "First frame predicted unconfirmed travel");
        clock.sample(id, 22, 864, 95);
        test.assertTrue(clock.distance(96, 0.5f) == 11.5, "Missing sub-tick interpolation");
        test.assertTrue(clock.distance(90, 0.1f) == 11.5, "World time correction reversed the train");
        clock.sample(other, 23, 9999, 96);
        clock.sample(id, 21, 500, 96);
        clock.sample(id, 22, 864, 96);
        test.assertTrue(clock.distance(200, 0.5f) == 12, "Late packet or network stall changed confirmed mileage");
        clock.sync(sampleView(id, 24, 936, 36), 202);
        test.assertTrue(clock.distance(203, 0) == 12.5, "Speed change rewrote prior distance");
        clock.sync(sampleView(id, 25, 972, 0), 203);
        clock.sample(id, 26, 1008, 204);
        test.assertTrue(clock.distance(203, 0) == 13.5 && clock.distance(300, 0.7f) == 13.5, "Drifted at a stop");
        clock.sync(sampleView(id, 125, 972, 36), 300);
        clock.sample(id, 126, 1008, 301);
        test.assertTrue(clock.distance(301, 0.5f) == 13.75, "Restart failed to interpolate");
        clock.sample(id, 200, 3672, 375);
        test.assertTrue(clock.distance(375, 0) == 51, "Re-entering range replayed the missed trip");
        clock.sync(sampleView(other, 202, 0, 0), 377);
        test.assertTrue(clock.distance(377, 0) == 0, "Trip distance leaked across runs");
        clock.sync(null, 378);
        clock.sample(other, 204, 90, 379);
        test.assertTrue(clock.distance(379, 0) == 0, "Retired train accepted progress");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void rolesArePrivateAndDecoysStable(GameTestHelper test) {
        var level = test.getLevel();
        var registries = level.registryAccess();
        GameState game = new GameState(level);
        game.setGameMode(ModGameModes.MURDER);
        UUID killer = UUID.randomUUID(), ally = UUID.randomUUID(), witness = UUID.randomUUID();
        game.addRole(killer, ModRoles.KILLER);
        game.addRole(ally, ModRoles.KILLER);
        game.addRole(witness, ModRoles.VIGILANTE);
        GameState client = new GameState(level);
        client.deserializeNBT(registries, game.writeSyncTagForUuid(witness));
        test.assertTrue(client.getRoles().size() == 1 && client.getRole(witness) == ModRoles.VIGILANTE, "Leaked killer roster");
        client.deserializeNBT(registries, game.writeSyncTagForUuid(killer));
        test.assertTrue(client.getRoles().size() == 2 && client.getRole(ally) == ModRoles.KILLER
                && client.getRole(witness) == null, "Expected only permitted allies");
        client.deserializeNBT(registries, game.writeSyncTagForUuid(null));
        test.assertTrue(client.getRoles().isEmpty(), "Public packet contained roles");
        game.clearRoleMap();
        game.setGameMode(ModGameModes.SECRET_MURDER);
        game.setKillerDividend(3);
        game.addRole(killer, ModRoles.SECRET_KILLER);
        for (int i = 0; i < 5; i++) game.addRole(UUID.randomUUID(), ModRoles.SECRET_KILLER);
        var filtered = game.writeSyncTagForUuid(killer);
        client.deserializeNBT(registries, filtered);
        test.assertTrue(!filtered.contains("RoundSeed") && !filtered.contains("CohortSeed") && client.getGameMode() == ModGameModes.MURDER
                && client.getRole(killer) == ModRoles.KILLER && client.getRoles().size() == 2, "Exposed Secret Murder roster");
        test.assertTrue(client.visiblePoison(game.poisonMarker(killer.toString()).toString())
                && !client.visiblePoison(game.poisonMarker(ally.toString()).toString()), "Poison ownership leaked");
        GameState reload = new GameState(level);
        reload.deserializeNBT(registries, game.serializeNBT(registries));
        test.assertTrue(reload.getRoles().size() == 6 && reload.writeSyncTagForUuid(killer).equals(filtered), "Changed decoys after save");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void independentVehiclesAndPortInterlock(GameTestHelper test) {
        UUID run = UUID.randomUUID();
        CarInstance left = coach(2, 16), rear = coach(4, 60), other = coach(2, 16);
        VehicleState a = new VehicleState(run, UUID.randomUUID(), List.of(left, rear));
        VehicleState b = new VehicleState(run, UUID.randomUUID(), List.of(other));
        var device = a.address(left.id(), LAMP.pos());
        var event = a.record(device, LAMP.name(), VehicleState.Change.DISCONNECT);
        test.assertTrue(!a.apply(event) && !b.apply(event), "Duplicate or foreign notification accepted");
        var damage = a.address(left.id(), new BlockPos(3, 4, 8));
        a.record(damage, "glass", VehicleState.Change.REMOVE);
        var target = new VehicleState.Access(VehicleState.Representation.WORLD, true, true, true);
        var offset = new VehicleState.Alignment(new Vec3(1, 0, 0), Vec3.ZERO, true, true);
        var outcome = a.dock(a.address(left.id(), PORT.pos()), PORT.name(), offset, target);
        test.assertTrue(outcome.change() == VehicleState.Change.DOCK_FAILED && target.mayBoard(), "Misaligned doors opened");
        test.assertTrue(!new VehicleState.Access(VehicleState.Representation.MODEL, true, true, true).ownsInventory()
                && !new VehicleState.Access(VehicleState.Representation.WORLD, true, false, true).mayBoard()
                && !new VehicleState.Access(VehicleState.Representation.WORLD, true, true, false).mayBoard(), "Premature boarding");
        VehicleState restored = VehicleState.load(a.save());
        test.assertTrue(restored.sequence() == 3 && restored.has(device, "lamp", VehicleState.Change.DISCONNECT)
                && restored.has(damage, "glass", VehicleState.Change.REMOVE) && !restored.apply(event), "Lost device history on reconnect");
        test.assertTrue(b.sequence() == 0 && !restored.has(restored.address(rear.id(), LAMP.pos()), "lamp", VehicleState.Change.DISCONNECT),
                "Cross-car or cross-vehicle leak");
        var aligned = new VehicleState.Alignment(Vec3.ZERO, Vec3.ZERO, true, true);
        var port = restored.address(left.id(), PORT.pos());
        var unlocked = new VehicleState.Access(VehicleState.Representation.WORLD, true, false, true);
        test.assertTrue(restored.dock(port, PORT.name(), aligned, unlocked).change() == VehicleState.Change.DOCK_FAILED
                && restored.dock(port, PORT.name(), aligned, target).change() == VehicleState.Change.DOCK_OPEN
                && !restored.apply(outcome), "Lock state ignored or delayed failure reopened a port");
        restored.record(device, LAMP.name(), VehicleState.Change.REMOVE);
        VehicleState damaged = VehicleState.load(restored.save());
        test.assertTrue(damaged.has(device, LAMP.name(), VehicleState.Change.REMOVE)
                && damaged.has(device, LAMP.name(), VehicleState.Change.DISCONNECT), "Device damage replaced its power state");
        rejects(test, () -> a.record(device, "wrong", VehicleState.Change.DISCONNECT), "unknown device");
        rejects(test, () -> a.address(left.id(), new BlockPos(24, 0, 0)), "foreign position");
        var main = new VehicleState.Pose(new Vec3(-10, 0, 0), new Vec3(-1, 0, 0));
        var second = new VehicleState.Pose(new Vec3(-6, 0, -12), new Vec3(-1.5, 0, 0));
        test.assertTrue(second.relativeTo(main).routePosition().equals(new Vec3(4, 0, -12))
                && second.relativeTo(main).velocity().x == -0.5, "Relative route pose");
        test.succeed();
    }
}
