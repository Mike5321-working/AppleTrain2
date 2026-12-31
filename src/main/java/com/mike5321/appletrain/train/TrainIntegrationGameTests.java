package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.HeatField;
import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModMapEffects;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.journey.DoctorRound;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.gametest.Phase5MultiplayerGameTests;
import com.mike5321.appletrain.gametest.Phase5MultiplayerGameTests.TestClient;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.TickPriority;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.mike5321.appletrain.train.ModularTrainGameTests.rejects;

/**
 * Registered only by runGameTestServer. Its vanilla flat preset omits datapack dimensions,
 * so isolated source and destination plots in the disposable test level exercise the real jobs.
 */
@PrefixGameTestTemplate(false)
public final class TrainIntegrationGameTests {
    private TrainIntegrationGameTests() {}

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "phase9_12_world", timeoutTicks = 3100)
    public static void fullDispatchAndRoundTrip(GameTestHelper test) {
        new Trip(test).run();
    }

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "phase9_recovery")
    public static void boundedChunkLoad(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        BlockPos remote = test.absolutePos(new BlockPos(8192, 120, -8192));
        ChunkLease lease = new ChunkLease(level);
        // No world tick between calls. The ticket cannot finish background generation here.
        try {
            lease.include(new TrainBox(remote, remote), "timeout fixture");
            for (int i = 0; i < ChunkLease.TIMEOUT; i++) test.assertTrue(!lease.ready(), "Unexpected remote chunk");
            rejects(test, lease::ready, "region timeout");
        } finally {
            lease.close();
        }
        test.assertTrue(lease.ready(), "Lease retained regions after release");
        test.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "phase9_recovery")
    public static void interruptedDemoPreservesForeignBlocks(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        TrainData original = TrainData.get(level);
        TrainData building = new TrainData(world -> world);
        BlockJournal journal = new BlockJournal();
        building.unfinishedDemo = journal;
        BlockPos site = test.absolutePos(new BlockPos(0, 120, 0));
        try {
            for (BlockPos pos : BlockPos.betweenClosed(site, site.offset(11, 9, 9))) {
                journal.write(level, pos, Blocks.STONE.defaultBlockState(), null, 0);
            }
            level.setBlock(site, Blocks.GOLD_BLOCK.defaultBlockState(), BlockJournal.FLAGS);
            TrainData restored = TrainData.read(building.save(new CompoundTag(), level.registryAccess()), world -> world);
            level.getDataStorage().set(TrainData.STORAGE, restored);
            TrainService.tick(level);
            test.assertTrue(!restored.service.restoring && restored.unfinishedDemo.size() == 1200
                    && level.getBlockState(site).is(Blocks.GOLD_BLOCK), "Rollback erased or ignored a replacement");
            level.setBlock(site, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
            restored.service.retryDemoRollback(s -> {});
            TrainService.tick(level);
            test.assertTrue(restored.unfinishedDemo.size() == 1200 - Placement.BUDGET, "Ignored rollback budget");
            TrainService.tick(level);
            test.assertTrue(restored.unfinishedDemo == null && !restored.service.restoring && level.isEmptyBlock(site.above()),
                    "Failed to resume the interrupted demo rollback");
        } finally {
            level.getDataStorage().set(TrainData.STORAGE, original);
        }
        test.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "phase9_ticks")
    public static void preserveAndRetireScheduledTicks(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        BlockPos from = test.absolutePos(new BlockPos(1, 152, 1));
        BlockPos to = from.south(3);
        BlockJournal original = new BlockJournal();
        BlockJournal copy = new BlockJournal();
        try {
            original.write(level, from, Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), null, 0);
            original.write(level, from.east(), Blocks.IRON_BLOCK.defaultBlockState(), null, 0);
            level.getData(ModAttachments.HEAT_SOURCES).embed(from.east(), level.getBlockState(from.east()), Direction.UP);
            original.write(level, to.east(2), Blocks.STONE.defaultBlockState(), null, 0);
            level.scheduleTick(from, Fluids.WATER, 950, TickPriority.LOW);
            level.scheduleTick(from.east(), Blocks.IRON_BLOCK, 800, TickPriority.HIGH);
            level.scheduleTick(to.east(2), Blocks.STONE, 900);
            var template = TrainTemplate.car("ticks", new TrainBox(from, from.east()));
            TemplateSnapshot snapshot = TemplateSnapshot.read(level, template, new ArrayList<>());
            TemplateSnapshot restored = TemplateSnapshot.load(snapshot.save());
            test.assertTrue(restored.ticks.size() == 2 && restored.ticks.equals(snapshot.ticks)
                    && restored.ticks.getFirst().priority() == TickPriority.HIGH && restored.ticks.getLast().fluid(),
                    "Scheduled block or fluid tick missing from snapshot");
            TrainBox destination = new TrainBox(to, to.east());
            Placement placement = new Placement();
            placement.add(restored, destination, 1);
            test.assertTrue(placement.tick(level, copy), "Tiny fixture should finish in one tick");
            test.assertTrue(HeatField.sample(level, destination.bounds()).at(to.east().above()) == HeatField.SOURCE_HEAT,
                    "Embedded heater lost during snapshot or assembly");
            TemplateTick.apply(level, restored, destination);
            test.assertTrue(level.getFluidTicks().hasScheduledTick(to, Fluids.WATER)
                    && level.getBlockTicks().hasScheduledTick(to.east(), Blocks.IRON_BLOCK), "Updates not translated");
            copy.remove(level, 2);
            test.assertFalse(HeatField.sample(level, destination.bounds()).enabled(), "Retired car left a heater behind");
            test.assertTrue(!level.getFluidTicks().hasScheduledTick(to, Fluids.WATER)
                    && !level.getBlockTicks().hasScheduledTick(to.east(), Blocks.IRON_BLOCK)
                    && level.getBlockTicks().hasScheduledTick(to.east(2), Blocks.STONE)
                    && level.getBlockTicks().hasScheduledTick(from.east(), Blocks.IRON_BLOCK)
                    && level.getFluidTicks().hasScheduledTick(from, Fluids.WATER), "Removed foreign ticks or kept stale ones");
        } finally {
            copy.remove(level, 2);
            original.remove(level, 3);
        }
        test.succeed();
    }

    private static final class Trip {
        final BlockPos site, head, lobby, obstruction;
        final GameTestHelper test;
        final ServerLevel level;
        final TrainData previous;
        final TrainData data = new TrainData(world -> world);
        final TrainService service = data.service;
        final GameState game;
        final MapVariablesState map;
        final CompoundTag originalMap, originalGame;
        final List<TestClient> clients = new ArrayList<>();
        final List<String> feedback = new ArrayList<>();
        final ChunkLease hold;
        final GameTestSequence steps;
        ItemEntity unrelated;
        UUID previousRun;
        UUID observerId;
        long daytime;

        Trip(GameTestHelper test) {
            this.test = test;
            level = test.getLevel();
            // Keep the source and all possible train footprints away from other test structures.
            BlockPos origin = test.absolutePos(BlockPos.ZERO);
            BlockPos base = new BlockPos(origin.getX() & ~15, 0, origin.getZ() & ~15);
            site = base.offset(160, 180, 160);
            head = base.offset(-48, 160, -64);
            lobby = base.offset(-61, 160, -80);
            obstruction = head.east(82);
            previous = TrainData.get(level);
            game = level.getData(ModAttachments.GAME_STATE);
            map = level.getData(ModAttachments.MAP_VARIABLES);
            originalMap = map.serializeNBT(level.registryAccess());
            originalGame = game.serializeNBT(level.registryAccess());
            hold = new ChunkLease(level);
            steps = test.startSequence();
        }

        void run() {
            level.getDataStorage().set(TrainData.STORAGE, data);
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            game.cancelPendingMapReset();
            level.getData(ModAttachments.AUTO_START).setStartTime(0);
            preload(new TrainBox(head.offset(-24, -3, -19), head.offset(102, 10, 8)));
            preload(new TrainBox(site, site.offset(136, 20, 160)));
            service.createDemo(level, site, head, feedback::add);
            steps.thenWaitUntil(() -> test.assertTrue(hold.ready() && data.plans.containsKey("demo"), "Demo did not register: " + feedback))
                    .thenExecute(this::invalidInputs)
                    .thenWaitUntil(this::idle)
                    .thenExecute(this::interruptedAssembly)
                    .thenWaitUntil(this::idle)
                    .thenExecute(() -> service.prepare(level, "demo", Journey.Mode.PREVIEW, false, 42, feedback::add))
                    .thenWaitUntil(() -> test.assertTrue(data.active != null && data.active.body.size() == Placement.BUDGET,
                            "Missed the in-progress train"))
                    .thenExecute(() -> level.setBlock(head.offset(16, 1, 0), Blocks.AMETHYST_BLOCK.defaultBlockState(), BlockJournal.FLAGS))
                    .thenWaitUntil(this::idle)
                    .thenExecute(this::checkLateObstruction)
                    .thenExecute(this::startLong)
                    .thenWaitUntil(this::ready)
                    .thenExecute(this::verifyLong)
                    .thenWaitUntil(this::idle)
                    .thenExecute(() -> {
                        var visuals = level.getData(ModAttachments.TRAIN_STATE);
                        test.assertTrue(!visuals.modular() && !visuals.getSnowFlag() && !visuals.isFoggy() && !visuals.hasHud()
                                && visuals.getSpeed() == 0, "Preview effects leaked into the ordinary world");
                        service.prepare(level, "demo", Journey.Mode.STANDALONE, false, 42, feedback::add);
                    })
                    .thenWaitUntil(this::ready)
                    .thenExecute(this::verifyShort)
                    .thenWaitUntil(() -> test.assertTrue(data.active.station() == TrainRun.Station.OPEN, "No usable platform"))
                    .thenExecute(this::verifyPlatform)
                    .thenWaitUntil(() -> test.assertTrue(data.active.station() == TrainRun.Station.NONE, "Departure held"))
                    .thenExecute(() -> {
                        test.assertTrue(data.active.journey.speed() == 0 && data.active.distance() == 548, "Lost a stop command during departure");
                        service.speed(level, 36);
                    })
                    .thenWaitUntil(() -> test.assertTrue(data.active.ended, "Did not reach terminus"))
                    .thenExecute(this::verifyTerminus)
                    .thenWaitUntil(this::idle)
                    .thenExecute(() -> {
                        var tour = DemoTrain.tour(data, "tour");
                        tour.validate(data);
                        service.preview(level, tour.release(), tour.line, 42, tour.picks, feedback::add);
                    })
                    .thenWaitUntil(this::ready)
                    .thenExecute(() -> service.speed(level, 360))
                    .thenWaitUntil(() -> test.assertTrue(data.active.distance() > 560, "Snow loop reached old terminus"))
                    .thenExecute(() -> {
                        service.switchZone(level, "forest");
                        service.speed(level, 0);
                        var saved = TrainRun.load(data.active.save());
                        test.assertTrue(saved.cruiseSpeed == 360 && saved.speed() == 0
                                && saved.route.equals(data.active.route) && saved.scenes.keySet().equals(java.util.Set.of("station")),
                                "Pause lost the target or cruise speed");
                        service.speed(level, saved.cruiseSpeed);
                    })
                    .thenWaitUntil(() -> test.assertTrue(data.active.view(level).segment() == 9, "Missed forest after tunnel"))
                    .thenExecute(() -> service.switchZone(level, "station"))
                    .thenWaitUntil(() -> test.assertTrue(data.active.station() == TrainRun.Station.OPEN, "Tour station never opened"))
                    .thenExecute(() -> {
                        var run = data.active;
                        test.assertTrue(run.distance() == run.route.terminus() - 12 && run.doors.size() == 4,
                                "Shifted stop line did not line up with the real platform");
                        service.speed(level, 72);
                    })
                    .thenWaitUntil(() -> test.assertTrue(data.active.ended, "One-shot station never ended"))
                    .thenExecute(() -> service.end(level, Journey.Mode.PREVIEW))
                    .thenWaitUntil(this::idle)
                    .thenExecute(this::connect);
            abortBoarding();
            round(ModGameModes.JOURNEY, "demo", 6, true);
            round(ModGameModes.JOURNEY, "short", 6, false);
            publishedCoachRound();
            steps.thenExecute(this::checkAfterGames)
                    .thenWaitUntil(this::ready)
                    .thenExecute(this::finish)
                    .thenWaitUntil(this::idle)
                    .thenExecute(this::cleanup)
                    .thenSucceed();
        }

        private void preload(TrainBox plot) {
            // GameTestServer advances hundreds of simulated ticks during one background generation job.
            hold.include(plot, "test plot");
            for (int x = plot.min().getX() >> 4; x <= plot.max().getX() >> 4; x++) {
                for (int z = plot.min().getZ() >> 4; z <= plot.max().getZ() >> 4; z++) level.getChunk(x, z);
            }
        }

        void idle() {
            test.assertTrue(!TrainService.occupied(level), "Run not reclaimed " + feedback);
        }

        void ready() {
            test.assertTrue(data.active != null && data.active.journey.accessible(), "Train not ready " + feedback);
        }

        void invalidInputs() {
            rejects(test, () -> service.createDemo(level, site, head, feedback::add), "duplicate example");
            var empty = TrainTemplate.car("empty", new TrainBox(site.above(10), site.offset(2, 12, 2)));
            rejects(test, () -> TemplateSnapshot.read(level, empty, feedback), "entirely empty building");
            TrainTemplate coach = data.templates.get("coach");
            var truncated = TrainTemplate.car("truncated", new TrainBox(coach.box().min(), site.offset(43, 3, 8)));
            rejects(test, () -> TemplateSnapshot.read(level, truncated, feedback), "missing upper door half");
            verifyAutomaticRoute();
            var unsafe = coach.edit(coach.anchor(), List.of(new TrainTemplate.Spawn(new BlockPos(2, 3, 0), 90)), List.of());
            rejects(test, () -> TemplateSnapshot.read(level, unsafe, feedback), "spawn inside wall");
            var atWindow = coach.edit(coach.anchor(), List.of(new TrainTemplate.Spawn(new BlockPos(23, 3, 4), 90)), coach.markers());
            rejects(test, () -> TemplateSnapshot.read(level, atWindow, feedback), "end window would obstruct spawn");
            var dangling = coach.edit(new BlockPos(1, 0, 4), List.of(), List.of());
            rejects(test, () -> TemplateSnapshot.read(level, dangling, feedback), "removed anchor");
            level.setBlock(obstruction, Blocks.GOLD_BLOCK.defaultBlockState(), BlockJournal.FLAGS);
            service.prepare(level, "demo", Journey.Mode.PREVIEW, false, 42, feedback::add);
        }

        void verifyAutomaticRoute() {
            test.assertTrue(data.templates.values().stream().allMatch(t -> t.isCar() || t.scenery().station()),
                    "Demo wrote a scenery template");
            var timetable = data.route("snow_line");
            var route = timetable.resolve(data.templates, 42);
            test.assertTrue(timetable.references().equals(java.util.Set.of("station"))
                    && route.nextStation(0).stop() == 548, "Unexpected platform dependencies");
        }

        void interruptedAssembly() {
            test.assertTrue(level.getBlockState(obstruction).is(Blocks.GOLD_BLOCK) && level.isEmptyBlock(head)
                    && feedback.stream().anyMatch(s -> s.contains(obstruction.toShortString())), "Conflict was not atomic or not reported");
            level.setBlock(obstruction, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
            TrainRun partial;
            try (Assembly job = new Assembly(level, level, data, data.plan("demo"), Journey.Mode.PREVIEW, 42)) {
                int attempts = 0;
                while (!job.prepare(feedback::add)) test.assertTrue(++attempts < 128, "Blocked preflight on loaded chunks");
                partial = job.begin();
                test.assertTrue(!job.place(partial) && partial.body.size() == Placement.BUDGET, "No partial assembly");
            }
            CompoundTag interrupted = data.save(new CompoundTag(), level.registryAccess());
            interrupted.put("Active", partial.save());
            TrainData restored = TrainData.read(interrupted, world -> world);
            level.getDataStorage().set(TrainData.STORAGE, restored);
            try {
                TrainService.tick(level);
                test.assertTrue(restored.active.journey.phase() == Journey.Phase.RECYCLING, "Partial copy became available");
                TrainService.tick(level);
                test.assertTrue(restored.active == null && level.isEmptyBlock(head)
                        && level.getBlockState(site.offset(0, 2, 4)).is(Blocks.STRIPPED_SPRUCE_LOG),
                        "Partial train survived recovery or source was damaged");
            } finally {
                level.getDataStorage().set(TrainData.STORAGE, data);
            }
        }

        void checkLateObstruction() {
            BlockPos corridor = head.offset(16, 1, 0);
            test.assertTrue(level.getBlockState(corridor).is(Blocks.AMETHYST_BLOCK) && level.isEmptyBlock(head)
                    && feedback.stream().anyMatch(s -> s.contains("demo #2 coach") && s.contains(corridor.toShortString())),
                    "A late obstruction was overwritten or the partial copy survived");
            level.setBlock(corridor, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        }

        void startLong() {
            BlockPos base = site.offset(102, 0, 0);
            TrainBox box = new TrainBox(base, base.offset(27, 6, 8));
            for (int x = 0; x < 28; x++) for (int z = 0; z < 9; z++) {
                level.setBlock(base.offset(x, 2, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), BlockJournal.FLAGS);
            }
            data.templates.put("sleeper", TrainTemplate.car("sleeper", box));
            TrainPlan longPlan = data.plan("demo").set(2, List.of("sleeper"));
            data.plans.put("long", new TrainPlan("long", 1, head, longPlan.slots(), longPlan.route()));
            // Only the sleeper's rear is raised. The preceding join must still pass.
            for (int z = 0; z < 9; z++) {
                level.setBlock(base.offset(27, 3, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), BlockJournal.FLAGS);
            }
            try (Assembly job = new Assembly(level, level, data, data.plan("long"), Journey.Mode.PREVIEW, 42)) {
                int attempts = 0;
                while (!job.prepare(feedback::add)) test.assertTrue(++attempts < 128, "Sleeper survey stalled");
                test.fail("Raised rear aisle passed preflight");
            } catch (TemplateSnapshot.Fault fault) {
                test.assertTrue(fault.getMessage().contains("long #2 sleeper → #3 dining")
                        && fault.getMessage().contains("尾端比下一节高 1 格")
                        && fault.source.equals(data.template("sleeper", true))
                        && fault.position.equals(base.offset(27, 3, 4))
                        && level.isEmptyBlock(head), "Wrong join location: " + fault.getMessage());
            } finally {
                for (int z = 0; z < 9; z++) {
                    level.setBlock(base.offset(27, 3, z), Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                }
            }
            try (Assembly check = Assembly.seams(level, level, data, data.plan("long"), 2)) {
                int attempts = 0;
                while (!check.prepare(feedback::add)) test.assertTrue(++attempts < 128, "Local survey stalled");
                test.assertTrue(check.versions().keySet().equals(java.util.Set.of("engine", "sleeper", "dining"))
                        && level.isEmptyBlock(head), "Local check read unrelated templates or touched the destination");
                rejects(test, check::begin, "start from local check");
            }
            service.prepare(level, "long", Journey.Mode.PREVIEW, false, 42, feedback::add);
        }

        void verifyLong() {
            test.assertTrue(data.active.length() == 88 && data.active.cars.get(2).box().min().getX() == head.getX() + 44
                    && level.getBlockState(head.offset(49, 1, -4)).getBlock() instanceof TrainDoorBlock, "Long car did not shift doors");
            test.assertTrue(level.getBlockState(head.offset(87, 1, 0)).is(Blocks.GLASS), "Unprotected end of long train");
            level.scheduleTick(site.offset(17, 1, 110), Blocks.BARREL, 12000, TickPriority.HIGH);
            level.scheduleTick(site.offset(21, 2, 4), Blocks.STRIPPED_SPRUCE_LOG, 12000, TickPriority.LOW);
            previousRun = data.active.id;
            var visuals = level.getData(ModAttachments.TRAIN_STATE);
            visuals.setSnow(true);
            visuals.setFog(true);
            visuals.setHud(true);
            test.assertTrue(data.active.intersects(new AABB(head.offset(5, 6, 0)).move(0, 0.25, 0)), "Jump above roof left the protected area");
            service.end(level, Journey.Mode.PREVIEW);
        }

        SmallDoorBlockEntity door(BlockPos pos) {
            return (SmallDoorBlockEntity) level.getBlockEntity(pos);
        }

        BeveragePlateBlockEntity plate(int x) {
            return (BeveragePlateBlockEntity) level.getBlockEntity(head.offset(x, 2, -2));
        }

        void verifyShort() {
            TrainRun run = data.active;
            test.assertTrue(!run.id.equals(previousRun) && run.length() == 84 && level.isEmptyBlock(head.east(87)), "Stale tail");
            for (int y = 1; y <= 3; y++) {
                test.assertTrue(level.getBlockState(head.offset(83, y, 0)).is(Blocks.GLASS)
                        && level.isEmptyBlock(head.offset(87, y, 0)) && level.isEmptyBlock(site.offset(43, 2 + y, 4)),
                        "Missing rear window, stale window, or modified workshop");
                for (int x : new int[]{15, 16, 39, 40, 59, 60}) {
                    test.assertTrue(level.isEmptyBlock(head.offset(x, y, 0)), "End window blocked a through passage");
                }
            }
            test.assertTrue(level.getBlockTicks().hasScheduledTick(head.east(17), Blocks.STRIPPED_SPRUCE_LOG)
                    && level.getBlockTicks().hasScheduledTick(head.east(61), Blocks.STRIPPED_SPRUCE_LOG), "Repeated car lost an update");
            test.assertTrue(door(head.offset(20, 1, 1)).getKeyName().equals("02 厢 A")
                    && door(head.offset(64, 1, 1)).getKeyName().equals("04 厢 A")
                    && door(site.offset(24, 3, 5)).getKeyName().equals("A"), "Room lock aliases");
            plate(30).getStoredItems().clear();
            test.assertTrue(plate(74).getStoredItems().getFirst().is(Items.APPLE), "Shared tray inventory");
            SmallDoorBlockEntity external = door(head.offset(5, 1, -4));
            external.toggle(false);
            external.blast();
            external.jam();
            test.assertTrue(!external.isOpen() && !external.isBlasted() && !external.isJammed(), "External door bypass");
            var copy = TrainData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            test.assertTrue(copy.active.route.equals(run.route) && copy.active.body.size() == run.body.size()
                    && copy.active.scenes.get("station").entities.size() == 1
                    && copy.active.scenes.get("station").ticks.size() == 1, "Incomplete recovery record");
            var station = run.scenes.get("station");
            BlockPos original = station.template.box().min();
            level.setBlock(original, Blocks.DIAMOND_BLOCK.defaultBlockState(), BlockJournal.FLAGS);
            test.assertTrue(!station.getBlockState(BlockPos.ZERO).is(Blocks.DIAMOND_BLOCK), "Live snapshot changed");
            level.setBlock(original, station.getBlockState(BlockPos.ZERO), BlockJournal.FLAGS);
            service.setTraction((vehicle, requested) -> vehicle.equals(run.vehicle().id()) ? 36 : 0);
            service.speed(level, 130);
            test.assertTrue(run.speed() == 36 && run.pose().velocity().x == -0.5 && run.phase() == Journey.Phase.RUNNING,
                    "Traction provider not reflected in relative motion");
            service.setTraction(VehicleState.Traction.MANUAL);
            service.speed(level, 360);
        }

        void verifyPlatform() {
            TrainRun run = data.active;
            test.assertTrue(level.getBlockTicks().hasScheduledTick(head.offset(5, 1, -8), Blocks.BARREL), "Station tick not translated");
            test.assertTrue(run.distance() == 548 && run.journey.speed() == 0 && run.doors.size() == 4, "Incorrect platform stop");
            BlockPos threshold = head.offset(5, 1, -4);
            test.assertTrue(run.mayExitAt(threshold) && run.stationId().equals("station"), "Station not available through public API");
            test.assertTrue(door(threshold).isOpen() && !level.isEmptyBlock(threshold.north().below()), "No physical platform");
            ItemEntity item = new ItemEntity(level, threshold.getX() + 0.5, threshold.getY(), threshold.getZ() - 1.5, new ItemStack(Items.EMERALD));
            level.addFreshEntity(item);
            rejects(test, () -> service.speed(level, 36), "leave with station item");
            item.setPos(Vec3.atBottomCenterOf(threshold));
            rejects(test, () -> service.speed(level, 36), "leave with threshold item");
            item.discard();
            service.speed(level, 36);
            test.assertTrue(!door(threshold).isOpen() && !run.mayExitAt(threshold), "Door remained open during departure");
            service.speed(level, 0);
        }

        void verifyTerminus() {
            TrainRun run = data.active;
            test.assertTrue(!level.getBlockTicks().hasScheduledTick(head.offset(5, 1, -8), Blocks.BARREL), "Station tick not retired");
            test.assertTrue(run.distance() == 560 && run.vehicle.sequence() == 3 && run.platform.size() == 0
                    && level.isEmptyBlock(head.offset(5, 0, -5)), "Platform not released or duplicate arrival");
            rejects(test, () -> service.speed(level, 72), "run past terminal");
            service.end(level, Journey.Mode.STANDALONE);
        }

        void connect() {
            test.assertTrue(!level.getBlockTicks().hasScheduledTick(head.east(17), Blocks.STRIPPED_SPRUCE_LOG)
                    && !level.getBlockTicks().hasScheduledTick(head.east(61), Blocks.STRIPPED_SPRUCE_LOG)
                    && level.getBlockTicks().hasScheduledTick(site.offset(21, 2, 4), Blocks.STRIPPED_SPRUCE_LOG),
                    "Recycling leaked an update or altered the original");
            for (BlockPos p : BlockPos.betweenClosed(lobby.offset(-3, -1, -1), lobby.offset(12, -1, 2))) {
                level.setBlock(p, Blocks.SMOOTH_STONE.defaultBlockState(), BlockJournal.FLAGS);
            }
            var recommended = LaunchSetup.suggest(data, data.plan("demo"), lobby, 0);
            var before = LaunchSetup.read(level, data);
            test.assertTrue(!recommended.play().intersects(recommended.ready()) && recommended.ready().contains(lobby.east(4).getCenter())
                    && !recommended.ready().contains(lobby.getCenter()) && recommended.play().contains(head.east(83).getCenter())
                    && recommended.play().contains(head.offset(-12, 0, -10).getCenter()), "Suggested map misses car or platform");
            var invalid = LaunchSetup.suggest(data, data.plan("demo"), lobby.above(4), 0);
            rejects(test, () -> invalid.apply(level, data, data.plan("demo")), "unsafe lobby");
            test.assertTrue(LaunchSetup.read(level, data).equals(before), "Invalid proposal changed global settings");
            recommended.apply(level, data, data.plan("demo"));
            test.assertTrue(LaunchSetup.read(level, data).equals(recommended), "Suggested settings not applied");
            map.setSpawnPos(new MapVariablesState.PosWithOrientation(Vec3.atBottomCenterOf(lobby), 0, 0));
            map.setReadyArea(AABB.encapsulatingFullBlocks(lobby.east(2), lobby.offset(10, 3, 2)));
            map.setPlayArea(AABB.encapsulatingFullBlocks(head.offset(-16, -6, -12), head.offset(100, 12, 12)));
            map.setSpectatorSpawnPos(new MapVariablesState.PosWithOrientation(Vec3.atBottomCenterOf(head.above()), 0, 0));
            // Docking requires at least 768 m remaining after departure. Keep the terminus reachable in this test.
            data.routes.put("direct", new RoutePlan("direct", RoutePlan.Mode.FIXED, List.of("#960")));
            data.plans.put("short", new TrainPlan("short", 1, head, data.plan("demo").move(4, 0).move(2, 0).slots(), "direct"));
            for (int i = 0; i < 7; i++) {
                TestClient client = Phase5MultiplayerGameTests.connectTestClient(level, UUID.randomUUID(), "TrainTest" + i,
                        Vec3.atBottomCenterOf(lobby), GameType.ADVENTURE);
                clients.add(client);
                client.player().setNoGravity(true);
            }
            ServerPlayer observer = clients.getLast().player();
            observer.addItem(new ItemStack(Items.DIAMOND, 13));
            test.assertTrue(!Workshop.allowed(observer), "Ordinary player can administer workshop");
            rejects(test, () -> Workshop.enter(observer), "ordinary player entered workshop");
            unrelated = new ItemEntity(level, lobby.getX() - 2, lobby.getY(), lobby.getZ(), new ItemStack(Items.COPPER_INGOT));
            unrelated.setNeverPickUp();
            level.addFreshEntity(unrelated);
        }

        // Exercise real modular dispatch, skipping only the interactive wait in this server test.
        void finishPacking() {
            test.assertTrue(game.boarding().ticks() > 0, "Modular departure must open luggage");
            while (game.boarding().ticks() > 0) game.boarding().tick();
        }

        void abortBoarding() {
            steps.thenExecute(() -> {
                data.selected = "demo";
                ServerPlayer rider = clients.getFirst().player();
                rider.addItem(new ItemStack(Items.EMERALD, 3));
                for (int i = 0; i < 6; i++) {
                    Vec3 feet = Vec3.atBottomCenterOf(lobby.east(i + 3));
                    clients.get(i).player().teleportTo(feet.x, feet.y, feet.z);
                }
                test.assertTrue(GameFunctions.startGame(level, ModGameModes.MURDER,
                        ModMapEffects.HARPY_EXPRESS_DAY, 6000), "Start request rejected");
            }).thenWaitUntil(this::ready).thenExecute(() -> {
                test.assertTrue(game.getGameStatus() == GameState.GameStatus.STARTING, "Missing start fade");
                finishPacking();
                rejects(test, () -> service.speed(level, 72), "moving before boarding");
                rejects(test, () -> service.speed(level, 0), "leaving READY before boarding");
                test.assertTrue(data.active.journey.phase() == Journey.Phase.READY, "Lost readiness during fade");
                Vec3 back = Vec3.atBottomCenterOf(lobby);
                clients.getFirst().player().teleportTo(back.x, back.y, back.z);
            }).thenWaitUntil(this::idle).thenExecute(() -> {
                ServerPlayer rider = clients.getFirst().player();
                test.assertTrue(game.getGameStatus() == GameState.GameStatus.INACTIVE && game.getRoles().isEmpty()
                        && !game.isMapResetPending() && rider.blockPosition().equals(lobby)
                        && rider.getInventory().countItem(Items.EMERALD) == 3 && rider.getInventory().countItem(ModItems.KEY.get()) == 0
                        && level.isEmptyBlock(head), "Late departure started a round or changed inventory");
            });
        }

        void round(GameMode mode, String plan, int count) {
            round(mode, plan, count, false);
        }

        long editorToken(TestClient director) {
            var reply = director.drainPayloads().stream().filter(p -> p instanceof TrainNetwork.Update)
                    .map(p -> ((TrainNetwork.Update) p).tag()).filter(t -> "Editor".equals(t.getString("Kind")))
                    .findFirst().orElseThrow();
            test.assertTrue(!reply.getBoolean("Failed"), reply.getString("Status"));
            return reply.getLong("Token");
        }

        void triggerInRound(TrainRun run) {
            var fixture = WorkshopGuide.buildInLevel(level, data, site.south(60), "npc", "rescue_car", 16, true);
            var director = Phase5MultiplayerGameTests.connectDirector(level);
            try {
                TrainConsole.openTool(director.player(), "events", false);
                new TrainControl("edit.npcNew", editorToken(director), "rescue\t" + fixture.template().name()).handle(director.player());
                new TrainControl("edit.npcTest", editorToken(director), "rescue\t" + run.id).handle(director.player());
                editorToken(director);
                test.assertTrue(service.side.preparing(), "director did not dispatch a visitor");
            } finally {
                Phase5MultiplayerGameTests.disconnectTestClients(level, new ArrayList<>(List.of(director)));
            }
        }

        void round(GameMode mode, String plan, int count, boolean checkReconnect) {
            steps.thenExecute(() -> {
                data.selected = plan;
                daytime = level.getDayTime();
                for (int i = 0; i < count; i++) {
                    Vec3 feet = Vec3.atBottomCenterOf(lobby.east(i + 3));
                    clients.get(i).player().teleportTo(feet.x, feet.y, feet.z);
                }
                test.assertTrue(GameFunctions.getReadyPlayerCount(level) == count, "Wrong ready count");
                var launch = LaunchSetup.read(level, data);
                String key = mode.identifier.getPath();
                rejects(test, () -> launch.start(level, data, data.plan(plan), List.of(key, "night", "5", "0")), "stale headcount");
                rejects(test, () -> launch.start(level, data, data.plan(plan), List.of(key, "night", "0", "" + count)), "invalid duration");
                launch.start(level, data, data.plan(plan), List.of(key, "night", "5", "" + count));
                rejects(test, () -> launch.start(level, data, data.plan(plan), List.of(key, "night", "5", "" + count)), "duplicate game launch");
                test.assertTrue(!game.isRunning(), "Gameplay started during preparation");
            }).thenWaitUntil(this::ready).thenExecute(this::finishPacking)
                    .thenWaitUntil(() -> test.assertTrue(game.isRunning(), "Game did not start " + mode.identifier))
                    .thenIdle(14)
                    .thenExecute(() -> {
                        TrainRun run = data.active;
                        test.assertTrue(run != null && run.game != null && run.players.size() == count && !game.isMapResetPending(),
                                "Hot reset queued or missing players");
                        test.assertTrue(game.getGameMode() == mode && game.getRoles().size() == count, "Invalid role count");
                        test.assertTrue(game.journey().people().size() == count
                                && game.getAllWithRole(ModRoles.TRAVELER).size() == count
                                && game.journey().doctor() != null && game.journey().counterpart() != null,
                                "Missing individual journey or unexpected faction");
                        test.assertTrue(run.phase() == Journey.Phase.RUNNING && run.distance() > 0,
                                "Train failed during play: " + run.problem);
                        test.assertTrue(Math.abs(level.getDayTime() - daytime) < 500, "World clock changed");
                        test.assertTrue(clients.getFirst().drainPayloads().stream().anyMatch(packet ->
                                        packet instanceof TrainNetwork.Progress p && p.run().equals(run.id)
                                                && p.units() > 0 && p.units() <= run.journey.units()),
                                "Passenger did not receive an intermediate odometer sample");
                        test.assertTrue(!run.id.equals(previousRun) && level.getBlockState(head).is(Blocks.STRIPPED_SPRUCE_LOG),
                                "Old reset overwrote new train");
                        previousRun = run.id;
                        List<ServerPlayer> participants = TrainGame.participants(level);
                        test.assertTrue(participants.stream().map(ServerPlayer::blockPosition).distinct().count() == count,
                                "Overlapping spawn points");
                        game.getMapEffect().initializeMapEffects(level, participants);
                        for (ServerPlayer passenger : participants) {
                            int keys = passenger.getInventory().countItem(ModItems.KEY.get());
                            test.assertTrue(run.contains(passenger.blockPosition()) && keys == (plan.equals("short") ? 0 : 1),
                                    "Wrong room keys or spawn for " + mode.identifier);
                        }
                        if (plan.equals("club")) {
                            cleanCoach(run);
                            rejects(test, () -> TrainCombat.mode(run, "drill"), "skirmish during a journey");
                            PowerService.enable(level, run);
                            run.grid.configure(run.grid.index(4, "lamp"), "cut");
                        }
                        if (checkReconnect) verifyReconnect(run);
                        checkUnrelated();
                        if (plan.equals("short")) {
                            triggerInRound(run);
                            // Leave the train moving. The real odometer and terminus must settle this round.
                            var round = game.journey();
                            UUID doctor = round.doctor(), partner = round.counterpart();
                            round.interact(doctor, partner, false, false, 1);
                            round.interact(partner, doctor, false, false, 2);
                            if (round.story() == DoctorRound.Story.FAMILY) {
                                round.interact(doctor, partner, true, false, 3);
                                round.interact(partner, doctor, true, false, 4);
                            } else {
                                round.interact(doctor, partner, true, true, 3);
                            }
                        } else if (checkReconnect) {
                            level.getData(ModAttachments.GAME_TIME).setTime(0);
                        } else GameFunctions.finalizeGame(level);
                    });
            if (plan.equals("short")) {
                steps.thenWaitUntil(() -> {
                    var side = data.active == null ? null : data.active.side;
                    test.assertTrue(side != null && side.phase == SideRun.Phase.WAITING,
                            side == null ? "no visitor during game: " + service.side.problem() : side.status());
                }).thenExecute(() -> {
                    var run = data.active;
                    test.assertTrue(game.isRunning() && run.players.size() == count && run.side.deck.size() == 15
                            && !run.mayExitAt(run.side.main.position()), "opened before client confirmation");
                });
            }
            steps.thenWaitUntil(() -> {
                        if (plan.equals("short")) {
                            var round = game.journey();
                            test.assertTrue(round.outcome() == DoctorRound.Outcome.ARRIVED
                                    && round.card(round.doctor()).won() && round.card(round.counterpart()).won(),
                                    "End of the live route did not produce two winners");
                        } else if (checkReconnect) {
                            test.assertTrue(game.journey().outcome() == DoctorRound.Outcome.TIMEOUT, "Timer did not expire");
                        }
                    })
                    .thenWaitUntil(this::idle)
                    .thenExecute(() -> {
                        test.assertTrue(game.journey().people().isEmpty() && game.getRoles().isEmpty() && !game.isRunning(), "Leftover roles");
                        if (checkReconnect) verifyObserverReturn();
                        for (int i = 0; i < count; i++) {
                            ServerPlayer p = clients.get(i).player();
                            test.assertTrue(p.blockPosition().equals(lobby) && p.getInventory().isEmpty(), "Missing lobby cleanup");
                        }
                        checkUnrelated();
                    });
        }

        void verifyReconnect(TrainRun run) {
            ServerPlayer participant = clients.getFirst().player();
            UUID id = participant.getUUID();
            String key = run.keys.get(id);
            var role = game.getRole(participant);
            // A normal server stop saves online players before removing connections.
            // A /save-all must reserve the same support in the file without blocking a live passenger.
            TrainService.recordPlayerSave(participant);
            TrainRun saved = TrainRun.load(run.save());
            test.assertTrue(!run.offline.contains(id) && saved.offline.contains(id), "Online save failed to protect the landing");
            rejects(test, () -> StationService.checkVacant(level, saved), "reclaim after restart before the rider rejoins");
            TrainService.recordPlayerSave(clients.get(6).player());
            test.assertTrue(!TrainRun.load(run.save()).offline.contains(clients.get(6).player().getUUID()),
                    "Outside bystander held the train");

            level.getServer().getPlayerList().remove(participant);
            test.assertTrue(run.offline.contains(id), "Missing offline passenger protection");
            var rejoined = Phase5MultiplayerGameTests.reconnectTestClient(level, id, "TrainTest0");
            clients.set(0, rejoined);
            test.assertTrue(run == data.active && !run.offline.contains(id) && game.getRole(rejoined.player()) == role
                    && key.equals(run.keys.get(id)) && rejoined.player().getInventory().countItem(ModItems.KEY.get()) == 1,
                    "Reconnect lost or duplicated the assigned key or role");

            observerId = UUID.randomUUID();
            TestClient late = Phase5MultiplayerGameTests.connectTestClient(level, observerId, "TrainViewer",
                    Vec3.atBottomCenterOf(lobby.east(4)), GameType.SURVIVAL);
            late.player().addItem(new ItemStack(Items.EMERALD, 7));
            TrainGame.spectateIfNeeded(late.player(), run);
            test.assertTrue(late.player().isSpectator() && run.observer(observerId) && game.getRole(late.player()) == null,
                    "Late joiner was not a spectator");
            level.getServer().getPlayerList().remove(late.player());
        }

        void verifyObserverReturn() {
            test.assertTrue(data.pendingObservers.get(observerId) == GameType.SURVIVAL, "Observer return was lost");
            var saved = TrainData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            test.assertTrue(saved.pendingObservers.equals(data.pendingObservers), "Pending spectator mode was not saved");
            TestClient late = Phase5MultiplayerGameTests.reconnectTestClient(level, observerId, "TrainViewer");
            test.assertTrue(late.player().gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && late.player().blockPosition().equals(lobby) && late.player().getInventory().countItem(Items.EMERALD) == 7
                    && !data.pendingObservers.containsKey(observerId), "Offline spectator lost mode, items or lobby return");
            level.getServer().getPlayerList().remove(late.player());
        }

        void checkUnrelated() {
            ServerPlayer bystander = clients.getLast().player();
            test.assertTrue(unrelated.isAlive() && !bystander.isSpectator() && bystander.getInventory().countItem(Items.DIAMOND) == 13,
                    "Non-player inventory, gamemode or unrelated drop changed");
        }

        /** Use the real approval queue and then put the same published car through both lifecycles. */
        void publishedCoachRound() {
            var car = new YardCar(1022, 1, 16);
            var localGlass = new BlockPos(3, 4, 0);
            steps.thenExecute(() -> {
                var author = new YardBook.Author(1022, clients.getFirst().player().getUUID(), "TrainTest0");
                author.bays.put(1, car);
                data.yard.authors.put(author.owner, author);
                car.construct(level, true);
                var e = data.yard.submit(level, author);
                var demo = data.plan("demo");
                data.plans.put("club", new TrainPlan("club", 1, head, demo.slots(), demo.route()));
                data.yard.review("dispatch", e.id(), "club", 4);
                data.yard.pending = new YardReview(data.yard, level.getServer().createCommandSourceStack(),
                        "dispatch", e.id(), "club", 4, 1, false);
            }).thenWaitUntil(() -> test.assertTrue(data.yard.pending == null, "Approval not completed"))
                    .thenExecute(() -> {
                        var draft = PlanDraft.open(data, "club");
                        test.assertTrue(draft.plan.revision() == 2 && draft.plan.draw(0).getLast().equals("yard_1022_1_v1"),
                                "Approval missed the pool");
                        draft.edit(data, "removeCandidate", List.of("4", "coach"));
                        data.editor.publish(draft, Map.of());
                        // Block the original after publication. No future dispatch may see this change.
                        car.change(level, car.envelope.min().offset(5, 3, 2), YardCar.Material.STONE, false, false);
                        service.prepare(level, "club", Journey.Mode.STANDALONE, false, 0, feedback::add);
                    }).thenWaitUntil(this::ready).thenExecute(() -> {
                        var run = data.active;
                        cleanCoach(run);
                        service.speed(level, 130);
                        PowerService.enable(level, run);
                        test.assertTrue(run.grid.result.demand() == 95, "A replaced tail still consumed power");
                        rejects(test, () -> run.grid.index(4, "tail_crane"), "ghost crane");
                        TrainCombat.mode(run, "drill");
                        TrainDamage.strike(level, TrainDamage.hull(run, false, 4), localGlass);
                        test.assertTrue(level.isEmptyBlock(head.offset(63, 2, -4)) && run.damage.holes.size() == 1,
                                "Player window did not break");
                        previousRun = run.id;
                    }).thenExecuteAfter(4, () -> service.end(level, Journey.Mode.STANDALONE))
                    .thenWaitUntil(this::idle);
            round(ModGameModes.JOURNEY, "club", 6);
            steps.thenExecute(() -> service.prepare(level, "club", Journey.Mode.STANDALONE, false, 0, feedback::add))
                    .thenWaitUntil(this::ready).thenExecute(() -> {
                        cleanCoach(data.active);
                        test.assertTrue(data.active.keys.isEmpty() && data.active.players.isEmpty()
                                && !data.active.id.equals(previousRun), "Game data reached ordinary travel");
                        PowerService.enable(level, data.active);
                        var grid = data.active.grid;
                        test.assertTrue(grid.result.output()[grid.index(4, "lamp")] == 5, "Lamp cut leaked from round");
                        service.end(level, Journey.Mode.STANDALONE);
                    }).thenWaitUntil(this::idle).thenExecute(() -> {
                        for (var p : car.envelope.positions()) level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                    });
        }

        void cleanCoach(TrainRun run) {
            test.assertTrue(run.plan.name().equals("club") && run.plan.revision() == 3 && run.length() == 76
                    && run.cars.getLast().template().equals("yard_1022_1_v1") && level.isEmptyBlock(head.offset(65, 1, -2))
                    && level.getBlockState(head.offset(63, 2, -4)).is(Blocks.GLASS), "Wrong or mutated player car");
            test.assertTrue(run.side == null && run.air == null && run.grid == null && run.drive == null
                    && run.damage.holes.isEmpty() && run.damage.mode == DamageBook.Mode.PEACE, "Previous trip leaked");
        }

        void checkAfterGames() {
            service.prepare(level, "short", Journey.Mode.STANDALONE, false, 66, feedback::add);
        }

        void finish() {
            test.assertTrue(data.active.game == null && data.active.keys.isEmpty() && !game.isRunning(), "Roles leaked into free travel");
            ServerPlayer editor = clients.getLast().player();
            BlockPos door = head.offset(5, 1, -4);
            test.assertTrue(NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, door, level.getBlockState(door), editor)).isCanceled(),
                    "Exterior door can be broken to bypass the interlock");
            BlockPos glass = head.offset(3, 2, -4);
            var state = level.getBlockState(glass);
            test.assertTrue(state.is(Blocks.GLASS) && !NeoForge.EVENT_BUS.post(
                    new BlockEvent.BreakEvent(level, glass, state, editor)).isCanceled(), "Cannot modify an ordinary window");
            level.setBlock(glass, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
            var before = BlockSnapshot.create(level.dimension(), level, glass);
            level.setBlock(glass, state, BlockJournal.FLAGS);
            NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(before, level.getBlockState(glass.below()), editor));
            test.assertTrue(!data.active.body.owns(glass) && data.active.vehicle.sequence() == 1, "Same-type replacement still owned");
            service.end(level, Journey.Mode.STANDALONE);
        }

        void cleanup() {
            BlockPos glass = head.offset(3, 2, -4);
            test.assertTrue(level.getBlockState(glass).is(Blocks.GLASS), "Reclaimed a player replacement");
            level.setBlock(glass, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
            unrelated.discard();
            Phase5MultiplayerGameTests.disconnectTestClients(level, clients);
            level.getDataStorage().set(TrainData.STORAGE, previous);
            map.deserializeNBT(level.registryAccess(), originalMap);
            game.deserializeNBT(level.registryAccess(), originalGame);
            hold.close();
        }
    }
}
