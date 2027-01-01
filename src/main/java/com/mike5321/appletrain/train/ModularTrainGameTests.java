package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.command.argument.TrainIdArgumentType;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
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
        var line = RoutePlan.AUTOMATIC.resolve(Map.of(), 42);
        test.assertTrue(line.loops() && line.nextStation(0) == null && line.terminus() == Long.MAX_VALUE,
                "Automatic route requires a station or has an end");
        var part = line.window(1, 31).getFirst();
        test.assertTrue(part.segment().layers().isEmpty() && part.x(0, 32) == 32 - line.length(), "Unexpected landscape template");
        test.assertTrue(line.window(-10, 1).size() == 2 && line.lap(2881) == 3, "Negative offsets and wrap");
        test.assertTrue(Itinerary.load(line.save()).equals(line), "Automatic route changed on reload");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void eventZonesKeepOneOdometerAndTail(GameTestHelper test) {
        var scenes = new java.util.LinkedHashMap<String, TrainTemplate>();
        for (String id : List.of("a", "b", "c", "d", "e", "bridge", "pass")) {
            scenes.put(id, scene(id, "open", "open", 16, TrainTemplate.Layer.TRACK));
        }
        scenes.put("station", scene("station", "open", "open", 112, TrainTemplate.Layer.SLICE)
                .scene(new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, 0, 0, "open", "open", 12, Direction.NORTH)));
        var plan = new RoutePlan("tour", RoutePlan.Mode.EVENT,
                List.of("a", "b", "bridge", "c", "d", "pass", "e", "station"), List.of(
                new RoutePlan.Zone("ab", 0, 0), new RoutePlan.Zone("cd", 2, 3),
                new RoutePlan.Zone("once", 5, -1), new RoutePlan.Zone("third", 6, 6),
                new RoutePlan.Zone("finish", 7, -1)));
        var initial = RoutePlan.load(plan.save()).migrate(scenes).resolve(scenes, 42);
        test.assertTrue(initial.loops() && initial.nextStation(0) == null && initial.terminus() == Long.MAX_VALUE
                && initial.segmentAt(32000) == 1 && initial.segmentAt(32016) == 2, "Small map exhausted");
        var changed = initial.switchTo("cd", 32001);
        long start = changed.visits().getLast().at();
        test.assertTrue(start == 32160 && changed.switchTo("cd", 32002) == changed, "Repeated trigger rescheduled");
        rejects(test, () -> changed.switchTo("third", 32002), "conflicting trigger");
        rejects(test, () -> changed.switchTo("missing", start), "invalid zone");
        var copy = Itinerary.load(changed.save());
        test.assertTrue(copy.equals(changed) && copy.window(start - 512, start - 1).equals(initial.window(start - 512, start - 1)),
                "Save or switch changed the view behind the head");
        test.assertTrue(copy.window(start - 16, start + 79).stream().map(Itinerary.Occurrence::index).toList()
                .equals(List.of(1, 2, 3, 4, 3, 4)), "Entry must play exactly once");
        var third = copy.switchTo("once", start + 18);
        long at = third.visits().getLast().at();
        test.assertTrue(third.segmentAt(at) == 6 && third.segmentAt(at + 16) == 7 && third.segmentAt(at + 8000) == 7,
                "Single pass did not continue into the third loop");
        var back = third.switchTo("ab", at + 20);
        var finish = back.switchTo("finish", back.visits().getLast().at() + 16);
        long stop = finish.visits().getLast().at() + 100;
        test.assertTrue(finish.nextStation(at * 72).stop() == stop && finish.nextStation(stop * 72) == null
                && finish.terminus() == stop + 12 && !finish.loops() && finish.window(stop + 12, stop + 20).isEmpty(),
                "Terminal zone ignored the real platform or ended early");
        var journey = new Journey();
        journey.ready();
        journey.setSpeed(360);
        while (!journey.advance(stop)) {}
        test.assertTrue(journey.units() == stop * 72 && journey.speed() == 0, "Station overshoot");
        var frozen = Journey.load(journey.save());
        frozen.setSpeed(72);
        while (!frozen.advance(finish.terminus())) {}
        test.assertTrue(frozen.distance() == stop + 12, "Resume changed the terminal mileage");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void migrateOldCatalogueWithoutReadingSceneryBlocks(GameTestHelper test) {
        var data = new TrainData();
        data.templates.put("a", scene("a", "open", "open", 32, TrainTemplate.Layer.TRACK));
        data.templates.put("trees", scene("trees", "open", "open", 32, TrainTemplate.Layer.LEFT));
        data.routes.put("old", new RoutePlan("old", RoutePlan.Mode.FIXED, List.of("a+trees")));
        var registry = test.getLevel().registryAccess();
        var migrated = TrainData.load(data.save(new net.minecraft.nbt.CompoundTag(), registry), registry);
        test.assertTrue(migrated.available() && migrated.templates.isEmpty(), "Old scenery left in active library");
        test.assertTrue(migrated.route("old").resolve(Map.of(), 42).loops(), "Old route needs scenery");
        var saved = migrated.save(new net.minecraft.nbt.CompoundTag(), registry);
        test.assertTrue(saved.getList("RetiredScenery", 10).size() == 2, "Template metadata lost");
        test.assertTrue(TrainData.load(saved, registry).route("old").equals(migrated.route("old")), "Non-idempotent migration");
        test.succeed();
    }

    private static CarInstance coach(int number, int offset) {
        return new CarInstance(UUID.randomUUID(), number, "coach", 42,
                COACH.at(ORIGIN.offset(offset, 0, 0), 2, 4), List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), 90)),
                List.of(CarInstance.room(number, "A")), List.of(LAMP, PORT));
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void sceneryMeasuresPlacedBlocksAndSurvivesReload(GameTestHelper test) {
        var plan = new TrainPlan("measured", 1, ORIGIN, List.of(new TrainPlan.Slot(List.of("coach"))), "");
        var car = coach(1, 0);
        Placement placement = new Placement();
        var source = TemplateSnapshot.generated(TrainTemplate.car("coach", COACH), Map.of(
                new BlockPos(0, 1, 1), Blocks.IRON_BLOCK.defaultBlockState(),
                new BlockPos(23, 4, 6), Blocks.IRON_BLOCK.defaultBlockState()));
        placement.add(source, car.box(), 1);
        placement.add(car.box().world(new BlockPos(0, 5, 4)), Blocks.GLASS.defaultBlockState(), null);
        TrainRun run = new TrainRun(Journey.Mode.STANDALONE, plan, 42L, List.of(car), Itinerary.EMPTY, Map.of());
        run.sceneryBounds = placement.occupiedBounds();
        TrainRun restored = TrainRun.load(run.save());
        var env = TrainEnvelope.fromCars(ORIGIN, restored.cars(), true, restored.sceneryBounds());
        test.assertTrue(env.trainWidth() == 6 && env.trainHeight() == 5 && env.railY() == ORIGIN.getY() - 2,
                "Empty selection padding or sealed end window measured incorrectly");
        test.assertTrue(env.centerZ() == ORIGIN.getZ() && env.mainMinZ() == -5 && env.mainMaxZ() == 4,
                "Even-width train shifted relative to its origin");
        test.assertTrue(TrainEnvelope.load(env.save()).equals(env), "Session did not preserve actual clearance");
        test.succeed();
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
        run.route = new Itinerary("express", RoutePlan.Mode.FIXED,
                List.of(new Itinerary.Segment(List.of("platform"), 0, 200, 100),
                        new Itinerary.Segment(List.of("hills"), 200, 1000, -1)));
        TrainView view = TrainView.load(run.view(test.getLevel()).save());
        test.assertTrue(view.limit() == 100 && view.terminus() == 1000, "Intermediate stop is not the terminus");
        test.assertTrue(view.cars().getFirst().rooms().isEmpty() && view.cars().getFirst().spawns().isEmpty()
                && view.cars().getFirst().markers().isEmpty() && !view.save().toString().contains("private_room")
                && !view.save().contains("Seed"), "Private data in passenger summary");
        test.assertTrue(view.units() == run.journey.units() && view.speed() == 72, "Public odometer mismatch");
        test.succeed();
    }

    private static TrainView sampleView(UUID run, long tick, long units, int speed) {
        return new TrainView(run, run, Journey.Mode.STANDALONE,
                speed == 0 ? Journey.Phase.STOPPED : Journey.Phase.RUNNING,
                ORIGIN, List.of(), tick, units, speed, Long.MAX_VALUE, Long.MAX_VALUE, "line", 1, 0, "", 0, null, Set.of(), 0);
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void confirmedPlaybackNeverRewinds(GameTestHelper test) {
        UUID id = UUID.randomUUID(), other = UUID.randomUUID();
        TrainPlayback clock = new TrainPlayback();
        clock.sync(sampleView(id, 20, 720, 72), 93);
        test.assertTrue(clock.distance(94, 0.5f) == 10, "First frame predicted unconfirmed travel");
        clock.sample(id, 22, 864, 95);
        test.assertTrue(clock.distance(96, 0.5f) == 10, "Playback started before the jitter buffer filled");
        test.assertTrue(clock.distance(98, 0.5f) == 11.5, "Missing sub-tick interpolation");
        test.assertTrue(clock.distance(90, 0.1f) == 11.5, "World time correction reversed the train");
        clock.sample(other, 23, 9999, 96);
        clock.sample(id, 21, 500, 96);
        clock.sample(id, 22, 864, 96);
        test.assertTrue(clock.distance(200, 0.5f) == 12, "Late packet or network stall changed confirmed mileage");
        clock.sync(sampleView(id, 24, 936, 36), 202);
        test.assertTrue(clock.distance(205, 0) == 12.5, "Speed change rewrote prior distance");
        clock.sync(sampleView(id, 25, 972, 0), 205);
        clock.sample(id, 26, 1008, 206);
        test.assertTrue(clock.distance(205, 0) == 13.5 && clock.distance(300, 0.7f) == 13.5, "Drifted at a stop");
        clock.sync(sampleView(id, 125, 972, 36), 300);
        clock.sample(id, 126, 1008, 301);
        test.assertTrue(clock.distance(304, 0.5f) == 13.75, "Restart failed to interpolate");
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
    public static void playbackSurvivesJitterAndRepeatedRuns(GameTestHelper test) {
        TrainPlayback clock = new TrainPlayback();
        int speed = 130;
        int framesPerTick = 6;
        for (int pass = 0; pass < 3; pass++) {
            UUID id = UUID.randomUUID();
            clock.sync(sampleView(id, 0, 0, speed), 0);
            test.assertTrue(clock.distance(0, 0) == 0, "Previous run left buffered motion");
            double previous = 0;
            int next = 2;
            for (int frame = 0; frame < 1200; frame++) {
                int now = frame / framesPerTick;
                float partial = (float) (frame % framesPerTick) / framesPerTick;
                // Alternate across a tick boundary, hold a half-tick offset, then drift gradually.
                int lag = switch (pass) {
                    case 0 -> next % 4 == 0 ? 6 : 5;
                    case 1 -> 3;
                    default -> next / 40;
                };
                if (frame == next * framesPerTick + lag) {
                    if (next % 20 == 0) clock.sync(sampleView(id, next, next * speed, speed), now);
                    else clock.sample(id, next, next * speed, now);
                    next += 2;
                }
                double distance = clock.distance(now, partial);
                if (now > TrainPlayback.DELAY + 2) {
                    double step = speed / (72.0 * framesPerTick);
                    test.assertTrue(Math.abs(distance - previous - step) < 1e-5, "Stalled or jumped at frame " + frame);
                }
                test.assertTrue(clock.distance(now, partial) == distance, "Wheel and window disagree in one frame");
                previous = distance;
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void rolesArePrivateAndDecoysStable(GameTestHelper test) {
        var level = test.getLevel();
        var registries = level.registryAccess();
        GameState game = new GameState(level);
        game.setGameMode(ModGameModes.BAIYU);
        GameState lobby = new GameState(level);
        lobby.deserializeNBT(registries, game.serializeNBT(registries));
        test.assertTrue(lobby.getGameMode() == ModGameModes.BAIYU, "Saved mode must remain Baiyu");
        game.setGameStatus(GameState.GameStatus.ACTIVE);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID();
        game.addRole(first, ModRoles.TRAVELER);
        game.addRole(second, ModRoles.TRAVELER);
        game.addRole(third, ModRoles.TRAVELER);
        GameState client = new GameState(level);
        var firstTag = game.writeSyncTagForUuid(first);
        client.deserializeNBT(registries, firstTag);
        test.assertTrue(!firstTag.contains("CohortSeed") && client.getRoles().size() == 1
                && client.getRole(first) == ModRoles.TRAVELER && client.getRole(second) == null,
                "Expected only the viewer's own role without server seed");
        test.assertTrue(client.visiblePoison(game.poisonMarker(first.toString()).toString()),
                "Active player should see their own poison marker");
        client.deserializeNBT(registries, game.writeSyncTagForUuid(null));
        test.assertTrue(client.getRoles().isEmpty(), "Public packet contained roles");
        GameState reload = new GameState(level);
        reload.deserializeNBT(registries, game.serializeNBT(registries));
        test.assertTrue(reload.getRoles().size() == 3 && reload.writeSyncTagForUuid(first).equals(firstTag),
                "Changed roles or poison marker after save");
        reload.setGameStatus(GameState.GameStatus.INACTIVE);
        test.assertTrue(reload.getGameMode() == ModGameModes.BAIYU, "Mode must stay Baiyu after finishing");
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

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void chineseIdsAcrossTemplatesRoutesCommandsAndNetwork(GameTestHelper test) {
        String maxChinese = "车".repeat(48);
        for (String valid : List.of("车头", "1号车厢", "CRH380A_餐车", "雪原-隧道.1", "_卧铺", maxChinese)) {
            test.assertTrue(valid.equals(TrainTemplate.id(valid)), "Rejected valid Chinese ID: " + valid);
        }
        rejects(test, () -> TrainTemplate.id(null), "null ID");
        for (String invalid : List.of("", ".车头", "-车头", "车 头", "车头+车尾", "车头|车尾", "车头\t1", "\"车头\"", "@p",
                "车".repeat(49), "\uD840\uDC00".repeat(25))) {
            rejects(test, () -> TrainTemplate.id(invalid), "invalid ID: " + invalid);
        }

        TrainTemplate.Marker chineseDoor = new TrainTemplate.Marker(
                "北侧门", TrainTemplate.Purpose.SIDE, new BlockPos(5, 3, 0), Direction.NORTH, 1, 2, 3);
        TrainTemplate engine = TrainTemplate.car("车头", COACH)
                .edit(new BlockPos(1, 2, 4), List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), 90)), List.of(chineseDoor));
        test.assertTrue(TrainTemplate.load(engine.save()).equals(engine), "Chinese car template save/load");

        var scenes = Map.of(
                "雪原", scene("雪原", "雪原口", "雪原口", 32, TrainTemplate.Layer.TRACK),
                "树木", scene("树木", "雪原口", "雪原口", 32, TrainTemplate.Layer.LEFT),
                "隧道入口", scene("隧道入口", "雪原口", "隧道口", 16, TrainTemplate.Layer.SLICE),
                "隧道", scene("隧道", "隧道口", "隧道口", 64, TrainTemplate.Layer.SLICE),
                "隧道出口", scene("隧道出口", "隧道口", "雪原口", 16, TrainTemplate.Layer.SLICE));
        var route = new RoutePlan("雪线_1", RoutePlan.Mode.EVENT,
                List.of("雪原+树木", "隧道入口", "隧道", "隧道出口"),
                List.of(new RoutePlan.Zone("雪原区", 0, 0),
                        new RoutePlan.Zone("隧道区", 1, 2),
                        new RoutePlan.Zone("出洞区", 3, -1)));
        RoutePlan loadedRoute = RoutePlan.load(route.save());
        test.assertTrue(loadedRoute.equals(route), "Chinese route save/load");
        Itinerary itinerary = loadedRoute.migrate(scenes).resolve(Map.of(), 42);
        Itinerary switched = itinerary.switchTo("隧道区", 1);
        test.assertTrue(Itinerary.load(switched.save()).equals(switched), "Chinese itinerary save/load");

        var randomRoute = new RoutePlan("随机线", RoutePlan.Mode.RANDOM, List.of("隧道入口|雪原", "隧道|雪原", "隧道出口|雪原"));
        test.assertTrue(randomRoute.migrate(scenes).resolve(Map.of(), 7).loops(), "Chinese random route");

        TrainPlan plan = new TrainPlan("我的列车", 1, ORIGIN, List.of(), "雪线_1")
                .set(1, List.of("车头")).set(2, List.of("车头", "餐车_1"));
        test.assertTrue(TrainPlan.load(plan.save()).equals(plan), "Chinese train plan save/load");

        var arg = TrainIdArgumentType.trainId();
        try {
            test.assertTrue("车头".equals(arg.parse(new StringReader("车头"))), "Unquoted Chinese argument");
            test.assertTrue("餐车_1".equals(arg.parse(new StringReader("\"餐车_1\""))), "Quoted Chinese argument");
            StringReader pair = new StringReader("雪原口 隧道口");
            String first = arg.parse(pair);
            pair.expect(' ');
            String second = arg.parse(pair);
            test.assertTrue("雪原口".equals(first) && "隧道口".equals(second) && !pair.canRead(), "Consecutive Chinese arguments");
        } catch (CommandSyntaxException e) {
            test.fail("TrainIdArgumentType rejected valid Chinese input: " + e.getMessage());
        }
        for (String bad : List.of("", ".无效", "车头+1", "\"\"")) {
            StringReader reader = new StringReader(bad);
            try {
                arg.parse(reader);
                test.fail("TrainIdArgumentType accepted invalid ID: " + bad);
            } catch (CommandSyntaxException expected) {
                test.assertTrue(reader.getCursor() == 0, "Cursor not reset on invalid ID: " + bad);
            }
        }

        var dispatcher = test.getLevel().getServer().getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("appletrain:train");
        test.assertTrue(root.getChild("scenery") == null && root.getChild("route").getChild("append") == null
                        && root.getChild("power") == null && root.getChild("yard") == null
                        && root.getChild("combat") == null && root.getChild("compat") == null,
                "Retired train commands still registered");
        var op = test.getLevel().getServer().createCommandSourceStack();
        for (String cmd : List.of(
                "appletrain:train car save 车头",
                "appletrain:train car info 车头",
                "appletrain:train car mark 车头 北侧门 side north 1 2 3",
                "appletrain:train plan create 我的列车 0 100 64",
                "appletrain:train plan copy 我的列车 副本_1",
                "appletrain:train plan route 我的列车 雪线_1",
                "appletrain:train slot set 我的列车 1 fixed 车头",
                "appletrain:train slot set 我的列车 2 pool 车头 餐车_1",
                "appletrain:train zone 隧道区",
                "appletrain:train side trigger 货运列车",
                "appletrain:train side approach 副车方案 3 右门 2 左门 0")) {
            var parsed = dispatcher.parse(cmd, op);
            test.assertTrue(parsed.getExceptions().isEmpty() && !parsed.getReader().canRead()
                    && parsed.getContext().getCommand() != null, "Command failed to parse: " + cmd);
        }

        UUID runId = UUID.randomUUID();
        TrainNetwork.Request request = new TrainNetwork.Request(runId, maxChinese, 99L);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TrainNetwork.Request.CODEC.encode(buf, request);
            TrainNetwork.Request decoded = TrainNetwork.Request.CODEC.decode(buf);
            test.assertTrue(decoded.equals(request), "48-char Chinese ID network packet round-trip");
        } finally {
            buf.release();
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase7_to_13")
    public static void unifiedWandAndChecklistWorkflow(GameTestHelper test) {
        // Verify consolidated 2-tool registration (Console + Wand) and wand mode cycling
        var wand = new net.minecraft.world.item.ItemStack(com.mike5321.appletrain.registry.ModItems.TRAIN_WAND.get());
        var console = new net.minecraft.world.item.ItemStack(com.mike5321.appletrain.registry.ModItems.TRAIN_CONSOLE.get());
        test.assertTrue(com.mike5321.appletrain.registry.ModItems.isTrainWand(wand)
                && !com.mike5321.appletrain.registry.ModItems.isTrainWand(console), "Wand predicate matches only TRAIN_WAND");
        test.assertTrue(com.mike5321.appletrain.item.TrainToolItem.overworldMode(wand)
                .equals(com.mike5321.appletrain.item.TrainToolItem.MODE_READY_AREA), "Default wand mode is ready_area");
        String m1 = com.mike5321.appletrain.item.TrainToolItem.cycleOverworldMode(wand, 1);
        String m2 = com.mike5321.appletrain.item.TrainToolItem.cycleOverworldMode(wand, 1);
        String m3 = com.mike5321.appletrain.item.TrainToolItem.cycleOverworldMode(wand, 1);
        test.assertTrue(com.mike5321.appletrain.item.TrainToolItem.MODE_LOBBY.equals(m1)
                && com.mike5321.appletrain.item.TrainToolItem.MODE_TRAIN_ORIGIN.equals(m2)
                && com.mike5321.appletrain.item.TrainToolItem.MODE_READY_AREA.equals(m3), "Wand mode cycles cleanly");

        // Verify /appletrain:start test and /appletrain:story test commands parse cleanly
        var dispatcher = test.getLevel().getServer().getCommands().getDispatcher();
        var op = test.getLevel().getServer().createCommandSourceStack();
        for (String cmd : List.of(
                "appletrain:start test",
                "appletrain:start test appletrain:harpy_express_day 5",
                "appletrain:story test",
                "appletrain:story test 2 15")) {
            var parsed = dispatcher.parse(cmd, op);
            test.assertTrue(parsed.getExceptions().isEmpty() && !parsed.getReader().canRead()
                    && parsed.getContext().getCommand() != null, "Command failed to parse: " + cmd);
        }

        // Verify syncArenaForPlan + writeChecklist report all arena steps healthy when configured
        var world = test.getLevel().getServer().overworld();
        TrainData data = new TrainData(l -> l);
        TrainTemplate car = TrainTemplate.car("c1", new TrainBox(new BlockPos(0, 80, 0), new BlockPos(15, 86, 8)))
                .edit(new BlockPos(1, 2, 4), List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), 0)), List.of());
        data.templates.put("c1", car);
        TrainPlan plan = new TrainPlan("p1", 1, new BlockPos(0, 140, 64), List.of(new TrainPlan.Slot(List.of("c1"))), "");
        data.plans.put("p1", plan);
        data.selected = "p1";

        BlockPos lobbyBlock = new BlockPos(0, 100, 0);
        var map = world.getData(com.mike5321.appletrain.state.ModAttachments.MAP_VARIABLES);
        var savedSpawn = map.getSpawnPos();
        var savedObs = map.getSpectatorSpawnPos();
        var savedReady = map.getReadyArea();
        var savedPlay = map.getPlayArea();
        var prevFloor = world.getBlockState(lobbyBlock.below());
        var prevFeet = world.getBlockState(lobbyBlock);
        var prevHead = world.getBlockState(lobbyBlock.above());
        try {
            world.setBlock(lobbyBlock.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            world.setBlock(lobbyBlock, Blocks.AIR.defaultBlockState(), 3);
            world.setBlock(lobbyBlock.above(), Blocks.AIR.defaultBlockState(), 3);
            LaunchSetup.syncArenaForPlan(world, data, plan);
            map.setSpawnPos(new com.mike5321.appletrain.state.world.MapVariablesState.PosWithOrientation(
                    Vec3.atBottomCenterOf(lobbyBlock), 0, 0));
            map.setReadyArea(net.minecraft.world.phys.AABB.encapsulatingFullBlocks(
                    lobbyBlock.offset(2, 0, -2), lobbyBlock.offset(6, 3, 2)));
            CompoundTag check = new CompoundTag();
            LaunchSetup.read(world, data).writeChecklist(world, data, plan, check);
            test.assertTrue(check.getBoolean("Step1Ok") && check.getBoolean("Step2Ok") && check.getBoolean("Step3Ok"),
                    "Checklist steps 1-3 must pass after syncArenaForPlan: "
                            + check.getString("Step1Text") + " | " + check.getString("Step2Text") + " | " + check.getString("Step3Text"));
        } finally {
            world.setBlock(lobbyBlock.below(), prevFloor, 3);
            world.setBlock(lobbyBlock, prevFeet, 3);
            world.setBlock(lobbyBlock.above(), prevHead, 3);
            map.setSpawnPos(savedSpawn);
            map.setSpectatorSpawnPos(savedObs);
            map.setReadyArea(savedReady);
            map.setPlayArea(savedPlay);
        }
        test.succeed();
    }
}
