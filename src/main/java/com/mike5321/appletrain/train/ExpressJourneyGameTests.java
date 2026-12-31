package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.mike5321.appletrain.train.ModularTrainGameTests.rejects;
import static com.mike5321.appletrain.train.SideRun.Phase;

/** Exercises the actual server tick path, placement journal, saves and vanilla block entities. */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExpressJourneyGameTests {
    private ExpressJourneyGameTests() {}

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "express_journey", timeoutTicks = 3600)
    public static void visitingTrainRoundTrip(GameTestHelper test) {
        new Trip(test).start();
    }

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "manual_docking", timeoutTicks = 2400)
    public static void directorRandomDocking(GameTestHelper test) {
        new Trip(test).manual();
    }

    private static final class Trip implements GameTestListener {
        final GameTestHelper test;
        final ServerLevel level;
        final TrainData previous, data = new TrainData(world -> world);
        final TrainService service = data.service;
        final ChunkLease hold;
        final BlockPos site, head;
        final TrainBox track;
        final List<String> feedback = new ArrayList<>();
        final GameState state;
        final CompoundTag game;
        UUID actor, vehicle;
        ItemEntity item;

        Trip(GameTestHelper test) {
            this.test = test;
            level = test.getLevel();
            previous = TrainData.get(level);
            state = level.getData(ModAttachments.GAME_STATE);
            game = state.serializeNBT(level.registryAccess());
            BlockPos origin = test.absolutePos(BlockPos.ZERO);
            BlockPos base = new BlockPos(origin.getX() & ~15, 0, origin.getZ() & ~15);
            site = base.offset(160, 216, 160);
            head = base.offset(-48, 210, -64);
            track = new TrainBox(head.offset(-144, -4, -18), head.offset(144, 8, 14));
            hold = new ChunkLease(level);
        }

        private void preload(TrainBox box, int margin) {
            hold.include(box, "express test");
            for (int x = (box.min().getX() >> 4) - margin; x <= (box.max().getX() >> 4) + margin; x++) {
                for (int z = (box.min().getZ() >> 4) - margin; z <= (box.max().getZ() >> 4) + margin; z++) {
                    level.getChunk(x, z);
                }
            }
        }

        private void trackReady() {
            // GameTestServer ticks much faster than a dedicated world. FULL alone neither loads
            // the entity section nor guarantees the 5x5 neighborhood needed for entity ticks.
            for (int x = track.min().getX() >> 4; x <= track.max().getX() >> 4; x++) {
                for (int z = track.min().getZ() >> 4; z <= track.max().getZ() >> 4; z++) {
                    ChunkPos chunk = new ChunkPos(x, z);
                    test.assertTrue(level.areEntitiesLoaded(chunk.toLong()), "Track entities not loaded at " + chunk);
                    test.assertTrue(level.isPositionEntityTicking(chunk.getMiddleBlockPosition(0)), "Track not ticking at " + chunk);
                }
            }
        }

        void trigger() {
            var server = level.getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "appletrain:train side trigger 测试货车");
            test.assertTrue(service.side.preparing(), "manual trigger rejected");
        }

        void manual() {
            test.testInfo.addListener(this);
            level.getDataStorage().set(TrainData.STORAGE, data);
            state.setGameStatus(GameState.GameStatus.INACTIVE);
            state.cancelPendingMapReset();
            var plot = site.below(40);
            var origin = head.below(40);
            var area = new TrainBox(track.min().below(40), track.max().below(40));
            preload(new TrainBox(plot, plot.offset(84, 20, 24)), 0);
            preload(area, 2);
            var first = origin.offset(5, 1, -4);
            var second = first.east(16);
            var obstruction = first.north(2);
            test.startSequence().thenWaitUntil(() -> test.assertTrue(hold.ready(), "loading plots"))
                    .thenExecute(() -> {
                        var main = WorkshopGuide.buildInLevel(level, data, plot, "car", "regular", 16, true);
                        var npc = WorkshopGuide.buildInLevel(level, data, plot, "npc", "visitor", 16, true);
                        var t = npc.template();
                        data.templates.put(t.name(), t.edit(t.anchor(), t.spawns(), t.markers().stream()
                                .filter(m -> m.purpose() != TrainTemplate.Purpose.SIDE).toList()));
                        test.assertTrue(level.getBlockState(main.box().min().offset(5, 2, 0)).is(
                                ModBlocks.DOCKING_BLOCK.get()), "missing main docking block");
                        var slot = new TrainPlan.Slot(List.of("regular"));
                        data.plans.put("home", new TrainPlan("home", 1, origin, List.of(slot, slot), ""));
                        var visitor = new TrainPlan("测试货车", 1, BlockPos.ZERO,
                                List.of(new TrainPlan.Slot(List.of("visitor"))), "");
                        data.npcPlans.put(visitor.name(), visitor);
                        var saved = TrainData.read(data.save(new CompoundTag(), level.registryAccess()), world -> world);
                        test.assertTrue(visitor.equals(saved.npcPlans.get(visitor.name())) && !saved.plans.containsKey(visitor.name()),
                                "director formation lost or published as main");
                        service.prepare(level, "home", Journey.Mode.STANDALONE, false, 42, feedback::add);
                    })
                    .thenWaitUntil(() -> test.assertTrue(data.active != null && data.active.journey.accessible(), feedback.toString()))
                    .thenExecute(() -> {
                        service.speed(level, 72);
                        level.setBlock(obstruction, Blocks.STONE.defaultBlockState(), BlockJournal.FLAGS);
                        trigger();
                        command("cancel");
                        test.assertTrue(side() == null && !service.side.preparing(), "cancelled request leaked");
                        trigger();
                    })
                    .thenWaitUntil(() -> phase(Phase.OPEN))
                    .thenExecute(() -> {
                        SideRun s = side();
                        actor = s.crew;
                        vehicle = s.vehicle.id();
                        test.assertTrue(s.main.position().equals(second) && s.guest.position().equals(second.north(4))
                                && s.deck.size() == 15 && !data.active.mayExitAt(first), "blocked pair was selected");
                        test.assertTrue(level.getBlockState(obstruction).is(Blocks.STONE), "obstruction replaced");
                        level.setBlock(obstruction, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                        var copy = s.copies.getFirst();
                        int floor = copy.index(new BlockPos(5, 2, 8));
                        var savedBlock = copy.states[floor];
                        copy.states[floor] = Blocks.STONE.defaultBlockState();
                        rejects(test, () -> new Docking(level, data.active, s.name, s.cars, s.copies), "guest without docking block");
                        copy.states[floor] = savedBlock;
                        level.setBlock(second.below(), Blocks.STONE.defaultBlockState(), BlockJournal.FLAGS);
                        rejects(test, () -> BoardingBridge.verify(level, s), "ordinary floor permitted docking");
                        level.setBlock(second.below(), savedBlock, BlockJournal.FLAGS);
                        var pairs = new Docking(level, data.active, s.name, s.cars, s.copies);
                        test.assertTrue(!pairs.draw(level).main.equals(pairs.draw(level).main) && !pairs.remaining(),
                                "draw must include both instances exactly once");
                        s.health = 13;
                        command("leave");
                    })
                    .thenWaitUntil(() -> phase(Phase.AWAY))
                    .thenExecute(() -> {
                        level.setBlock(second.north(2), Blocks.STONE.defaultBlockState(), BlockJournal.FLAGS);
                        command("return");
                    })
                    .thenWaitUntil(() -> phase(Phase.OPEN))
                    .thenExecute(() -> {
                        SideRun s = side();
                        test.assertTrue(s.main.position().equals(first) && s.crew.equals(actor) && s.health == 13
                                && s.vehicle.id().equals(vehicle), "recall failed to re-pair the existing visitor");
                        level.setBlock(second.north(2), Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                        service.end(level, Journey.Mode.STANDALONE);
                    })
                    .thenWaitUntil(() -> test.assertTrue(!TrainService.occupied(level), feedback.toString()))
                    .thenExecute(() -> {
                        test.assertTrue(level.isEmptyBlock(first.north(2).below()) && level.getEntity(actor) == null, "bridge leaked");
                        for (var t : data.templates.values()) for (var pos : t.box().positions())
                            level.setBlock(pos, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                        restoreFixture();
                    }).thenSucceed();
        }

        void start() {
            test.testInfo.addListener(this);
            level.getDataStorage().set(TrainData.STORAGE, data);
            state.setGameStatus(GameState.GameStatus.INACTIVE);
            state.cancelPendingMapReset();
            preload(new TrainBox(site, site.offset(136, 20, 230)), 0);
            preload(track, 2);
            test.startSequence()
                    .thenWaitUntil(this::trackReady)
                    .thenExecute(() -> service.createDemo(level, site, head, feedback::add))
                    .thenWaitUntil(() -> test.assertTrue(hold.ready() && data.plans.containsKey("demo"), feedback.toString()))
                    .thenExecute(() -> service.createDemo(level, site.south(168), head, feedback::add, true))
                    .thenWaitUntil(() -> test.assertTrue(data.plans.containsKey("express"), feedback.toString()))
                    .thenExecute(() -> service.prepare(level, "express", Journey.Mode.STANDALONE, false, 42, feedback::add))
                    .thenWaitUntil(() -> test.assertTrue(data.active != null && data.active.journey.accessible(), feedback.toString()))
                    .thenExecute(this::roof)
                    .thenExecute(this::power)
                    .thenExecuteAfter(45, this::powered)
                    .thenExecuteAfter(30, () -> {
                        test.assertTrue(data.active.speed() == 130, "did not recover rated speed");
                        service.side.prepare(level, "freight", 3, "right", 2, "left", 1);
                    })
                    .thenWaitUntil(() -> phase(Phase.APPROACH))
                    .thenExecute(() -> test.assertTrue(side().elapsed > 0 && side().speed == 160, "invalid first step " + side().status()))
                    .thenWaitUntil(() -> phase(Phase.MATCHED))
                    .thenExecute(this::miss)
                    .thenWaitUntil(() -> phase(Phase.MATCHED))
                    .thenExecute(() -> command("dock"))
                    .thenWaitUntil(() -> {
                        phase(Phase.BUILDING);
                        test.assertTrue(side().body.size() > 0, "No partial copy");
                    })
                    .thenExecute(() -> {
                        BlockPos at = new BlockPos(11, 4, 8);
                        String hit = TrainDamage.strike(level, TrainDamage.hull(data.active, true, 2), at);
                        test.assertTrue(hit.contains("破窗") && side().copies.get(1).getBlockState(at).isAir(), "placement hit lost");
                        command("cancel");
                    })
                    .thenWaitUntil(this::departed)
                    .thenExecute(() -> rejects(test, () -> command("return"), "recall before exit"))
                    .thenWaitUntil(() -> phase(Phase.AWAY))
                    .thenExecute(() -> command("return"))
                    .thenWaitUntil(() -> phase(Phase.MATCHED))
                    .thenExecute(() -> command("dock"))
                    .thenWaitUntil(() -> phase(Phase.OPEN))
                    .thenExecute(this::inspect)
                    .thenExecuteAfter(30, this::blocked)
                    .thenWaitUntil(this::departed)
                    .thenWaitUntil(() -> phase(Phase.AWAY))
                    .thenExecute(() -> command("return"))
                    .thenWaitUntil(() -> phase(Phase.MATCHED))
                    .thenExecute(() -> command("dock"))
                    .thenWaitUntil(() -> phase(Phase.OPEN))
                    .thenExecute(this::returned)
                    .thenWaitUntil(() -> test.assertTrue(!TrainService.occupied(level), feedback.toString()))
                    .thenExecute(this::finish)
                    .thenSucceed();
        }

        SideRun side() { return data.active.side; }
        void phase(Phase phase) {
            test.assertTrue(side() != null && side().phase == phase,
                    "Expected " + phase + " but " + (side() == null ? feedback : side().status()));
        }
        void command(String op) { service.side.command(level, op); }

        // Synthetic carrier tests the admission boundary on a real world deck, without optional binaries.
        // This intentionally does not assert support for any third-party physics implementation.
        void roof() {
            TrainRun run = data.active;
            AirRun a = AirService.plan(run);
            run.air = a;
            a.ship = UUID.randomUUID();
            a.plot = a.berth;
            a.state(AirRun.Phase.HOLD);
            var valid = new VehicleState.Alignment(Vec3.ZERO, Vec3.ZERO, true, true);
            var moving = new VehicleState.Alignment(Vec3.ZERO, new Vec3(.2, 0, 0), true, true);
            var access = new VehicleState.Access(VehicleState.Representation.WORLD, true, true, true);
            BlockPos gate = a.plot.offset(AirHull.HATCH);
            BlockPos plank = a.roof.south();
            level.setBlock(gate, AirHull.GATE.defaultBlockState(), BlockJournal.FLAGS);
            level.setBlock(gate.above(), AirHull.GATE.defaultBlockState(), BlockJournal.FLAGS);
            rejects(test, () -> AirBoarding.connect(level, run, a, moving, access), "in-flight landing");
            rejects(test, () -> AirBoarding.connect(level, run, a, valid, access), "missing cabin floor");
            test.assertTrue(level.isEmptyBlock(plank) && level.getBlockState(gate).is(AirHull.GATE)
                    && a.deck.size() == 0, "interrupted transfer left a bridge");
            level.setBlock(gate.below(), Blocks.OAK_PLANKS.defaultBlockState(), BlockJournal.FLAGS);
            level.setBlock(gate.below().south(), Blocks.OAK_PLANKS.defaultBlockState(), BlockJournal.FLAGS);
            AirBoarding.connect(level, run, a, valid, access);
            var saved = TrainRun.load(run.save());
            test.assertTrue(a.open() && saved.air.open() && saved.air.ship.equals(a.ship)
                    && saved.air.vehicle.id().equals(a.vehicle.id()), "courier identity or gate lost");
            AirBoarding.verify(level, saved, saved.air);
            UUID offline = UUID.randomUUID();
            run.offline.add(offline);
            rejects(test, () -> AirService.requireClear(level, run, a), "offline guest");
            run.offline.remove(offline);
            AirBoarding.close(level, run, a);
            test.assertTrue(level.isEmptyBlock(plank) && level.getBlockState(gate).is(AirHull.GATE), "gate close");
            for (BlockPos pos : List.of(gate, gate.above(), gate.below(), gate.below().south())) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
            }
            run.air = null;
        }

        void pendingMotor(TrainRun run) {
            // Exercise the waiting and cancellation path even on the server without optional mods.
            var far = head.offset(1600000, 1, 0);
            var unloaded = new TrainBox(far, far.east(2));
            var console = level.getServer().createCommandSourceStack().withSuppressedOutput();
            var request = new CreateDrive.Installation(unloaded, console, level.getGameTime() + 10);
            run.pendingDrive = request;
            request.tick(level, run);
            test.assertTrue(run.pendingDrive == request && run.drive == null && !level.hasChunkAt(far),
                    "installation forced an unloaded chunk or claimed its blocks");
            TrainRun restored = TrainRun.load(run.save());
            test.assertTrue(restored.pendingDrive == null && restored.drive == null, "pending motor persisted as a live drive");
            CreateDrive.remove(level, run);
            test.assertTrue(run.pendingDrive == null && run.drive == null, "motor cancellation");
            run.pendingDrive = new CreateDrive.Installation(unloaded, console, level.getGameTime());
            run.pendingDrive.tick(level, run);
            test.assertTrue(run.pendingDrive == null && run.drive == null, "motor request outlived its deadline");
        }

        void power() {
            TrainRun run = data.active;
            service.speed(level, 130);
            PowerService.enable(level, run);
            pendingMotor(run);
            PowerGrid g = run.grid;
            test.assertTrue(g.result.generation() == 100 && g.result.assigned() == 95 && g.result.demand() == 115,
                    "demo power totals " + PowerService.status(run));
            long version = g.revision;
            rejects(test, () -> g.submit(version, PowerDispatch.preset(g.devices, "all")), "overcommit");
            test.assertTrue(g.result.assigned() == 95 && g.revision == version, "rejected proposal mutated grid");
            g.submit(version, PowerDispatch.preset(g.devices, "unload"));
            rejects(test, () -> g.submit(version, PowerDispatch.preset(g.devices, "travel")), "second dispatcher");
            test.assertTrue(g.result.assigned() == 100 && g.result.speed() == 81, "unload preset");
        }

        void powered() {
            TrainRun run = data.active;
            PowerGrid g = run.grid;
            test.assertTrue(run.speed() == 81 && run.distance() > 50 && g.moved > 0, "traction or crane stuck");
            var source = (BarrelBlockEntity) level.getBlockEntity(head.offset(79, 1, -2));
            var target = (BarrelBlockEntity) level.getBlockEntity(head.offset(80, 1, -2));
            test.assertTrue(target.getItem(0).getCount() == g.moved && source.getItem(0).getCount() == 32 - g.moved, "transfer count");
            var one = head.offset(18, 4, 0);
            var two = head.offset(62, 4, 0);
            int[] proposed = PowerDispatch.preset(g.devices, "fast");
            proposed[g.index(2, "lamp")] = 0;
            g.submit(g.revision, proposed);
            var blackout = new com.mike5321.appletrain.state.world.BlackoutState.BlackoutDetails(one, 3, true);
            blackout.init(level);
            blackout.end(level);
            var lit = net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
            test.assertTrue(!level.getBlockState(one).getValue(lit) && level.getBlockState(two).getValue(lit),
                    "blackout restored a disconnected lamp or dimmed both cars");
            g.configure(g.index(1, "alternator_a"), "fail");
            test.assertTrue(g.result.generation() == 50 && g.result.used() <= 50 && g.result.shortage() == 45, "damaged source");
            g.configure(g.index(1, "alternator_a"), "fix");
            PowerGrid saved = TrainRun.load(run.save()).grid;
            test.assertTrue(saved.moved == g.moved && saved.revision == g.revision && saved.result.used() == 95
                    && saved.allocation[saved.index(2, "lamp")] == 0, "power save");
            // Five points above generation: the last, indivisible 20-point load must not
            // feed its idle share back into the battery and pulse the motor every few ticks.
            saved.stored = 15;
            saved.discharge = true;
            int[] overload = PowerDispatch.preset(saved.devices, "unload");
            overload[saved.index(1, "drive")] = 30;
            int crane = saved.index(4, "tail_crane");
            saved.submit(saved.revision, overload);
            for (int tick = 0; tick < 123; tick++) {
                saved.calculate();
                test.assertTrue(saved.result.output()[crane] == (tick < 3 ? 20 : 0)
                        && saved.result.used() == (tick < 3 ? 105 : 85), "motor oscillated at " + tick);
                saved.tickBattery();
                test.assertTrue(saved.stored == Math.max(0, 10 - tick * 5), "phantom battery charge at " + tick);
            }
            saved.submit(saved.revision, PowerDispatch.preset(saved.devices, "travel"));
            saved.tickBattery();
            test.assertTrue(saved.stored == 5, "true surplus did not charge the battery");
            saved.submit(saved.revision, PowerDispatch.preset(saved.devices, "unload"));
            test.assertTrue(saved.result.output()[crane] == 20, "motor did not resume with a balanced budget");
            var shorter = new PowerGrid(new VehicleState(run.id, UUID.randomUUID(), run.cars.subList(0, 3)), 0);
            test.assertTrue(shorter.result.demand() == 90 && shorter.capacity > 0, "removed load still billed");
        }

        void miss() {
            SideRun s = side();
            test.assertTrue(s.grid != null && s.grid != data.active.grid && s.grid.result.supply() == 100
                    && data.active.grid.result.supply() == 100, "paired power budgets merged");
            actor = s.crew;
            vehicle = s.vehicle.id();
            test.assertTrue(s.speed == 130 && s.offset == 72 && level.getEntity(actor) != null, "approach");
            rejects(test, () -> command("dock"), "parallel but misaligned");
            test.assertTrue(!data.active.mayExitAt(s.main.position()) && s.body.size() == 0, "unsafe opening");
            test.assertTrue(s.main.position().equals(head.offset(45, 1, -4))
                    && s.guest.position().equals(head.offset(45, 1, -8)), "door prefix placement");
            windowDrill(s);
            command("align");
        }

        void windowDrill(SideRun s) {
            TrainRun run = data.active;
            TrainCombat.mode(run, "drill");
            Vec3 eye = Vec3.atLowerCornerOf(head).add(53.5, 2.62, -2.5);
            Vec3 north = new Vec3(0, 0, -1);
            Vec3 wall = eye.add(-3, 0, 0);
            var blocked = TrainRay.first(level, run, null, wall, north);
            test.assertTrue(TrainCombat.resolve(level, run, blocked).contains("实墙"), "wall did not occlude actor");
            test.assertTrue(TrainRay.first(level, run, null, eye.add(0, 60, 0), new Vec3(0, -1, 0)) == null, "range");
            var first = TrainRay.first(level, run, null, eye, north);
            test.assertTrue(first != null && first.hull().side() == null
                    && TrainCombat.resolve(level, run, first).contains("破窗"), "near window did not intercept");
            var next = TrainRay.first(level, run, null, eye, north);
            test.assertTrue(next != null && next.hull().side() == s && next.local().equals(new BlockPos(12, 4, 8))
                    && TrainCombat.resolve(level, run, next).contains("破窗"), "relative to local hit");
            s.crewAt = new Vec3(12.5, 3, 4.5);
            var e = level.getEntity(s.crew);
            e.setPos(s.crewPosition());
            var crew = TrainRay.first(level, run, null, eye, north);
            test.assertTrue(crew != null && crew.actor() == e && TrainCombat.resolve(level, run, crew).contains("命中")
                    && s.health == 16, "crew behind glass");
            test.assertTrue(run.damage.holes.size() == 2 && run.damage.sequence == 3
                    && TrainRun.load(run.save()).damage.holes.size() == 2, "lost damage history");
            var guard = TrainDamage.strike(level, TrainDamage.hull(run, false, 3), new BlockPos(5, 3, 0));
            test.assertTrue(guard.contains("保护"), "destroyed airlock");
        }

        void departed() {
            phase(Phase.DEPARTING);
            test.assertTrue(side().body.size() == 0 && side().deck.size() == 0 && !data.active.mayExitAt(side().main.position())
                    && level.isEmptyBlock(side().guest.position()) && level.isEmptyBlock(head.offset(45, 0, -6)), "ghost collision");
        }

        BarrelBlockEntity barrel(int x) { return (BarrelBlockEntity) level.getBlockEntity(head.offset(x, 1, -9)); }
        void inspect() {
            test.assertTrue(level.isEmptyBlock(head.offset(52, 2, -8)) && level.isEmptyBlock(head.offset(51, 2, -8))
                    && level.getBlockState(head.offset(76, 2, -8)).is(Blocks.GLASS) && side().health == 16
                    && level.getBlockState(site.offset(12, 4, 176)).is(Blocks.GLASS), "holes copied, refilled or shared");
            test.assertTrue(barrel(48).getItem(0).getCount() == 3 && barrel(72).getItem(0).getCount() == 3, "initial cargo");
            barrel(48).removeItem(0, 2);
            BlockPos center = head.offset(45, 1, -6);
            test.assertTrue(data.active.contains(center) && data.active.mayExitAt(side().guest.position()), "bridge not part of run");
            SideRun saved = TrainData.read(data.save(new CompoundTag(), level.registryAccess()), world -> world).active.side;
            test.assertTrue(saved.open() && saved.committed && saved.crew.equals(actor) && saved.deck.size() == 15, "lost saved guest");
            item = new ItemEntity(level, center.getX() + .5, center.getY(), center.getZ() + .5, new ItemStack(Items.PAPER));
            item.setDeltaMovement(0, 0, 0);
            test.assertTrue(level.addFreshEntity(item), "item fixture");
            rejects(test, () -> command("leave"), "cargo on deck");
        }

        void blocked() {
            phase(Phase.EVACUATING);
            test.assertTrue(side().deck.size() == 15 && side().warning.contains("暂缓撤桥"), "item lost its support");
            item.discard();
        }

        void returned() {
            test.assertTrue(side().crew.equals(actor) && side().vehicle.id().equals(vehicle) && level.getEntity(actor) != null,
                    "visitor identity changed");
            test.assertTrue(barrel(48).getItem(0).getCount() == 1 && barrel(72).getItem(0).getCount() == 3,
                    "cargo copied or shared between instances");
            var h = TrainDamage.hull(data.active, true, 2);
            test.assertTrue(side().health == 16 && level.isEmptyBlock(head.offset(52, 2, -8)), "redock healed guest");
            TrainDamage.repair(level, h, new BlockPos(12, 4, 8));
            test.assertTrue(level.getBlockState(head.offset(52, 2, -8)).is(Blocks.GLASS)
                    && h.copy().getBlockState(new BlockPos(12, 4, 8)).is(Blocks.GLASS), "repair");
            TrainDamage.strike(level, h, new BlockPos(5, 5, 8));
            phase(Phase.EVACUATING);
            test.assertTrue(side().deck.size() == 15, "critical damage removed occupied deck");
            service.end(level, Journey.Mode.STANDALONE);
        }

        void finish() {
            test.assertTrue(level.getEntity(actor) == null && level.isEmptyBlock(head.offset(45, 1, -8))
                    && level.isEmptyBlock(head.offset(45, 0, -6)) && level.isEmptyBlock(head.offset(45, 1, -4)), "guest leaked");
            restoreFixture();
        }

        void restoreFixture() {
            level.getDataStorage().set(TrainData.STORAGE, previous);
            state.deserializeNBT(level.registryAccess(), game);
            previous.service.publish(level);
            hold.close();
        }

        @Override public void testStructureLoaded(GameTestInfo info) {}
        @Override public void testPassed(GameTestInfo info, GameTestRunner runner) {}
        @Override public void testAddedForRerun(GameTestInfo old, GameTestInfo next, GameTestRunner runner) {}
        @Override public void testFailed(GameTestInfo info, GameTestRunner runner) {
            // A failed encounter must not leave a modular view or game state in the next test batch.
            restoreFixture();
        }
    }
}
