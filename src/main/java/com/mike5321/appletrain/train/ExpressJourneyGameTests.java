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
                    .thenExecute(() -> {
                        service.speed(level, 130);
                        test.assertTrue(data.active.speed() == 130, "did not set rated speed");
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
                    .thenExecute(() -> command("cancel"))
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

        void miss() {
            SideRun s = side();
            actor = s.crew;
            vehicle = s.vehicle.id();
            test.assertTrue(s.speed == 130 && s.offset == 72 && level.getEntity(actor) != null, "approach");
            rejects(test, () -> command("dock"), "parallel but misaligned");
            test.assertTrue(!data.active.mayExitAt(s.main.position()) && s.body.size() == 0, "unsafe opening");
            test.assertTrue(s.main.position().equals(head.offset(45, 1, -4))
                    && s.guest.position().equals(head.offset(45, 1, -8)), "door prefix placement");
            command("align");
        }

        void departed() {
            phase(Phase.DEPARTING);
            test.assertTrue(side().body.size() == 0 && side().deck.size() == 0 && !data.active.mayExitAt(side().main.position())
                    && level.isEmptyBlock(side().guest.position()) && level.isEmptyBlock(head.offset(45, 0, -6)), "ghost collision");
        }

        BarrelBlockEntity barrel(int x) { return (BarrelBlockEntity) level.getBlockEntity(head.offset(x, 1, -9)); }
        void inspect() {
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
