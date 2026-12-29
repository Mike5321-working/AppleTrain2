package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.mike5321.appletrain.train.ModularTrainGameTests.rejects;

/** The flat GameTest preset has no datapack dimensions. Use an isolated bay in its disposable level. */
@PrefixGameTestTemplate(false)
public final class YardGameTests {
    private YardGameTests() {}

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "player_yard", timeoutTicks = 300)
    public static void windowTestsRunWithoutPublishedTemplates(GameTestHelper test) {
        var level = test.getLevel();
        var original = TrainData.get(level);
        var before = Map.copyOf(original.templates);
        var plans = Map.copyOf(original.plans);
        var routes = Map.copyOf(original.routes);
        rejects(test, () -> SampleRide.catalogue("unknown"), "unsupported sample");
        var steps = test.startSequence();
        for (String scene : List.of("snow", "cherry")) {
            var scope = SampleRide.catalogue(scene);
            var plan = SampleRide.plan(scope);
            var assembly = new Assembly(level, level, scope, plan, Journey.Mode.PREVIEW, 42);
            steps.thenWaitUntil(() -> test.assertTrue(assembly.prepare(ignored -> {}), "waiting for sample chunks"))
                    .thenExecute(() -> {
                        try (assembly) {
                            var run = assembly.begin();
                            test.assertTrue(assembly.place(run), "sample coach exceeded single placement budget");
                            var car = run.cars.getFirst();
                            var spawn = car.spawns().getFirst();
                            test.assertTrue(TemplateSnapshot.safe(level, car.box().world(spawn.feet())) && spawn.yaw() == 180,
                                    "no safe window seat");
                            for (int z : new int[]{0, 8}) {
                                var window = car.box().world(new BlockPos(7, 4, z));
                                test.assertTrue(level.getBlockState(window).is(Blocks.BARRIER)
                                        && level.getBlockState(window.above()).is(Blocks.BARRIER), "unsafe panoramic bay");
                            }
                            test.assertTrue(run.route.loops() && run.scenes.containsKey(scene), "missing live scenery");
                            var snapshot = run.scenes.get(scene);
                            test.assertTrue(java.util.Arrays.stream(snapshot.states).anyMatch(state -> state.is(
                                    scene.equals("snow") ? Blocks.SPRUCE_LEAVES : Blocks.CHERRY_LEAVES)), "wrong trees");
                            test.assertTrue(java.util.Arrays.stream(snapshot.states).anyMatch(state -> state.is(
                                    scene.equals("snow") ? Blocks.BLUE_CONCRETE : Blocks.MAGENTA_CONCRETE)), "missing number board");
                            run.journey.ready();
                            run.journey.setSpeed(36);
                            for (int i = 0; i < 160; i++) run.journey.advance(run.route.terminus());
                            var loaded = TrainRun.load(run.save());
                            test.assertTrue(SampleRide.active(loaded) && loaded.route.lap((long) loaded.distance()) == 1
                                    && loaded.scenes.get(scene).version == snapshot.version, "lost running sample");
                            test.assertTrue(run.body.remove(level, Placement.BUDGET), "failed to clear sample");
                            for (var pos : car.box().positions()) test.assertTrue(level.isEmptyBlock(pos), "left sample blocks");
                        }
                    });
        }
        steps.thenExecute(() -> test.assertTrue(original.templates.equals(before) && original.plans.equals(plans)
                && original.routes.equals(routes), "sample edited the public catalogue")).thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = AppleTrainMod.MOD_ID, batch = "player_yard", timeoutTicks = 300)
    public static void editedOriginalCannotChangePublicCopy(GameTestHelper test) {
        var level = test.getLevel();
        var data = new TrainData(l -> l);
        var b = data.yard;
        var a = new YardBook.Author(1024, UUID.randomUUID(), "Ada");
        var car = new YardCar(a.number, 1, 16);
        var other = new YardCar(1023, 1, 12);
        a.bays.put(1, car);
        b.authors.put(a.owner, a);
        test.assertTrue(!other.envelope.bounds().intersects(car.envelope.bounds()), "shared work area");
        rejects(test, () -> other.change(level, car.envelope.min(), YardCar.Material.IVORY, false, false), "foreign edit");
        rejects(test, () -> car.select(new Workshop.Selection(other.envelope.min(), car.envelope.max(),
                Workshop.ToolMode.SELECT, "", 0, null)), "cross-site multi selection");
        car.construct(level, true);
        var p = car.envelope.min();
        var f = p.offset(5, 3, 1);
        var sample = p.offset(8, 3, 0);
        var outside = p.offset(18, 4, 4);
        car.change(level, outside, YardCar.Material.BLUE, false, false);
        rejects(test, () -> b.submit(level, a), "trim outside selection");
        car.change(level, outside, YardCar.Material.BLUE, true, false);
        level.setBlock(f, Blocks.CHEST.defaultBlockState(), BlockJournal.FLAGS);
        rejects(test, () -> b.submit(level, a), "container");
        level.setBlock(f, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        var e1 = b.submit(level, a);
        test.assertTrue(e1.number() == 1 && !data.templates.containsKey(e1.id()), "unreviewed edition published");
        test.assertTrue(e1.snapshot.entities.values().stream().allMatch(CompoundTag::isEmpty), "BE data escaped");
        var plan = new TrainPlan("public", 1, BlockPos.ZERO, List.of(new TrainPlan.Slot(List.of("coach"))), "");
        data.plans.put(plan.name(), plan);
        rejects(test, () -> b.approve("a", e1.id(), "public", 1, 1, false, Map.of()), "no review");
        b.review("a", e1.id(), "public", 1);
        rejects(test, () -> b.approve("b", e1.id(), "public", 1, 1, false, Map.of()), "other reviewer");
        data.plans.put(plan.name(), plan.toggleLock(1));
        rejects(test, () -> b.approve("a", e1.id(), "public", 1, 1, false, Map.of()), "stale plan review");
        data.plans.put(plan.name(), plan);
        b.review("a", e1.id(), "public", 1);
        var approved = b.approve("a", e1.id(), "public", 1, 1, false, Map.of());
        rejects(test, () -> b.validate(new TrainPlan("other", 1, BlockPos.ZERO, approved.slots(), "")), "wrong map");
        rejects(test, () -> b.validate(approved.set(2, List.of(e1.id()))), "wrong slot");
        rejects(test, () -> b.editable(e1.id()), "workshop edit");
        car.change(level, f, YardCar.Material.IVORY, false, false);
        try {
            b.submit(level, a);
            test.fail("obstructed door passed");
        } catch (YardCar.Fault failure) {
            test.assertTrue(failure.position.equals(f) && failure.getMessage().contains("通道"), "wrong fault location");
        }
        test.assertTrue(e1.snapshot.getBlockState(car.envelope.local(f)).isAir(), "door overwritten by live draft");
        car.change(level, f, YardCar.Material.IVORY, true, false);
        car.change(level, sample, YardCar.Material.RED, false, true);
        var e2 = b.submit(level, a);
        test.assertTrue(e2.number() == 2 && e1.snapshot.getBlockState(car.envelope.local(sample)).is(Blocks.CYAN_CONCRETE),
                "broken submission or mutable snapshot");
        b.review("a", e2.id(), "public", 1);
        b.approve("a", e2.id(), "public", 1, 2, false, Map.of());
        var after = TrainData.read(data.save(new CompoundTag(), level.registryAccess()), l -> l);
        test.assertTrue(after.available() && after.yard.require(a.owner).car().lastEdition == 2, "yard load");
        var restored = after.yard.editions.get(e1.id());
        test.assertTrue(restored.snapshot.endWindows.size() == 2 && restored.snapshot.version == e1.snapshot.version, "window metadata");
        after.yard.review("a", e1.id(), "public", 1);
        var rollback = after.yard.approve("a", e1.id(), "public", 1, 3, true, Map.of());
        test.assertTrue(rollback.slots().getFirst().candidates().equals(List.of("coach", e1.id()))
                && level.getBlockState(sample).is(Blocks.RED_TERRACOTTA), "rollback changed source or other candidates");
        rejects(test, () -> after.yard.withdraw("a", e1.id(), false), "no impact preview");
        after.yard.impact("a", e1.id());
        after.yard.withdraw("a", e1.id(), false);
        rejects(test, () -> after.yard.validate(rollback), "withdrawn candidate");
        var draft = PlanDraft.open(after, "public");
        rejects(test, () -> draft.edit(after, "pick", List.of("1", e1.id())), "preview withdrawn");
        draft.edit(after, "removeCandidate", List.of("1", e1.id()));
        test.assertTrue(draft.plan.slots().getFirst().candidates().equals(List.of("coach"))
                && after.plan("public").equals(rollback), "repair withdrawn pool without changing the running map");
        after.yard.impact("a", e1.id());
        rejects(test, () -> after.yard.withdraw("a", e1.id(), true), "delete referenced edition");
        after.plans.put("public", rollback.set(1, List.of("coach")));
        after.yard.impact("a", e1.id());
        after.yard.withdraw("a", e1.id(), true);
        rejects(test, () -> after.yard.editable(e1.id()), "reuse retired name");
        for (var at : car.envelope.positions()) level.setBlock(at, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        test.succeed();
    }
}
