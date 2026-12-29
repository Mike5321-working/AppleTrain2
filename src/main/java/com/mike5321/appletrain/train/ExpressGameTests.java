package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

import static com.mike5321.appletrain.train.ModularTrainGameTests.rejects;

@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExpressGameTests {
    private ExpressGameTests() {}

    @GameTest(template = "empty", batch = "phase18_frames")
    public static void movingCarrierUsesExactlyOneReferenceFrame(GameTestHelper test) {
        Journey train = new Journey();
        train.ready();
        train.setSpeed(144);
        Vec3 roof = new Vec3(48.5, 104.5, 67.5);
        var straight = new Quaterniond();
        for (int i = 0; i < 200; i++) {
            train.advance(Long.MAX_VALUE);
            var matched = FlightFrame.route(train, roof, i * 2 + 2, 144, 0, 7, straight);
            var world = FlightFrame.world(roof.add(0, 0, 7), straight, Vec3.ZERO);
            test.assertTrue(matched.aligned(world.keel()) && world.aligned(matched.keel()), "double scroll while matching");
        }
        var ahead = FlightFrame.route(train, roof, 403, 180, 4, 7, straight);
        var behind = FlightFrame.route(train, roof, 388, 72, 8, 7, new Quaterniond().rotateY(.4));
        test.assertTrue(ahead.keel().equals(roof.add(-3, 4, 7)) && ahead.velocity().x == -.5
                && behind.keel().equals(roof.add(12, 8, 7)) && behind.velocity().x == 1, "relative position/velocity");
        Vec3 port = new Vec3(0, 1, -3);
        test.assertTrue(behind.local(behind.world(port)).distanceToSqr(port) < 1.e-12
                && !behind.aligned(behind.keel()), "rotated port or boarding while moving");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase17_changes")
    public static void onlyNaturalOxidationPreservesOwnership(GameTestHelper test) {
        var level = test.getLevel();
        var journal = new BlockJournal();
        BlockPos lamp = test.absolutePos(new BlockPos(3, 90, 3));
        var fresh = Blocks.COPPER_BULB.defaultBlockState();
        var old = Blocks.OXIDIZED_COPPER_BULB.defaultBlockState();
        journal.write(level, lamp, fresh, null, 0);
        level.setBlock(lamp, Blocks.EXPOSED_COPPER_BULB.defaultBlockState(), BlockJournal.FLAGS);
        journal.verify(level, false);
        level.setBlock(lamp, Blocks.WEATHERED_COPPER.defaultBlockState(), BlockJournal.FLAGS);
        rejects(test, () -> journal.verify(level, true), "copper block replacing a light");
        test.assertTrue(!BlockJournal.sameBlock(old, fresh) && !BlockJournal.sameBlock(fresh, Blocks.WAXED_COPPER_BULB.defaultBlockState()),
                "wax or reverse weathering cannot count as natural ageing");
        level.setBlock(lamp, old, BlockJournal.FLAGS);
        BlockJournal restored = BlockJournal.load(journal.save());
        restored.verify(level, false);
        test.assertTrue(restored.remove(level, 1) && level.isEmptyBlock(lamp), "oxidized copy was orphaned");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase14_editor")
    public static void privateDraftsCheckPublicationAndDependencies(GameTestHelper test) {
        TrainData data = new TrainData();
        var box = new TrainBox(BlockPos.ZERO, new BlockPos(9, 6, 8));
        data.templates.put("coach", TrainTemplate.car("coach", box));
        data.templates.put("dining", TrainTemplate.car("dining", box));
        TrainPlan original = new TrainPlan("blue", 4, new BlockPos(0, 100, 64),
                List.of(new TrainPlan.Slot(List.of("coach")), new TrainPlan.Slot(List.of("dining"))), "");
        data.plans.put(original.name(), original);
        PlanDraft first = PlanDraft.open(data, "blue");
        PlanDraft second = PlanDraft.open(data, "blue");
        first.edit(data, "candidate", List.of("1", "dining"));
        first.edit(data, "pick", List.of("1", "coach"));
        first.edit(data, "lock", List.of("2"));
        first.edit(data, "line", List.of("snow"));
        rejects(test, () -> first.edit(data, "move", List.of("1", "2")), "dragging through a lock");
        rejects(test, () -> first.edit(data, "move", List.of("1", "0")), "renumbering a lock");
        rejects(test, () -> first.edit(data, "slot", List.of("2", "coach")), "changing a lock");
        test.assertTrue(data.plan("blue").equals(original) && data.routes.isEmpty(), "working copy leaked into dispatch");
        PlanDraft reloaded = PlanDraft.load(first.save());
        test.assertTrue(reloaded.picks.equals(Map.of(1, "coach")) && reloaded.plan.slots().get(1).locked(), "lost pin/lock");
        first.edit(data, "route", List.of(""));
        data.editor.publish(first, Map.of("coach", 1234L));
        test.assertTrue(data.plan("blue").revision() == 5, "private edit count became the release number");
        rejects(test, () -> data.editor.publish(second, Map.of()), "stale editor");
        PlanDraft other = second.fork("backup");
        other.validate(data);
        test.assertTrue(other.plan.slots().equals(original.slots()), "lost conflicted draft");
        TrainTemplate old = data.template("coach", true);
        data.templates.put("coach", old.reselect(box));
        rejects(test, () -> other.validate(data), "template modified while editing");
        other.edit(data, "refreshSources", List.of());
        other.validate(data);
        TrainData saved = TrainData.load(data.save(new CompoundTag(), test.getLevel().registryAccess()), test.getLevel().registryAccess());
        test.assertTrue(saved.available() && saved.plan("blue").equals(data.plan("blue"))
                && saved.editor.save().equals(data.editor.save()), "release history did not round-trip");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "phase14_editor")
    public static void editableRouteRespectsOtherAuthors(GameTestHelper test) {
        TrainData data = new TrainData();
        var box = new TrainBox(BlockPos.ZERO, new BlockPos(11, 5, 4));
        data.templates.put("field", new TrainTemplate("field", 1, box, null, List.of(), List.of(),
                new TrainTemplate.Scenery(TrainTemplate.Layer.LEFT, 1, -12, "open", "open", 0, null)));
        data.templates.put("track", new TrainTemplate("track", 1, box, null, List.of(), List.of(),
                new TrainTemplate.Scenery(TrainTemplate.Layer.TRACK, 1, 2, "open", "open", 0, null)));
        var route = new RoutePlan("road", RoutePlan.Mode.FIXED, List.of("track"));
        data.routes.put("road", route);
        PlanDraft d = PlanDraft.create("a", BlockPos.ZERO);
        d.edit(data, "route", List.of("road"));
        d.edit(data, "step", List.of("0", "layer", "field"));
        rejects(test, () -> d.edit(data, "step", List.of("0", "layer", "field")), "duplicate layers");
        d.edit(data, "step", List.of("1", "insert", "track"));
        d.edit(data, "stepMove", List.of("1", "0"));
        test.assertTrue(d.line.resolve(data.templates, 42).length() == 24 && d.line.steps().get(0).equals("track"), "timeline reordered incorrectly");
        data.routes.put("road", new RoutePlan("road", RoutePlan.Mode.INFINITE, route.steps()));
        rejects(test, () -> d.validate(data), "overwrote a shared route");
        d.edit(data, "lineCopy", List.of("backup"));
        d.validate(data);
        test.assertTrue(d.line.steps().size() == 2 && d.baseLine == null, "timeline lost on route fork");
        test.succeed();
    }
}
