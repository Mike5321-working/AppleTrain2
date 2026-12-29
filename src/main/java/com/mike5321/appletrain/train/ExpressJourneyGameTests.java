package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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

    private static final class Trip {
        final GameTestHelper test;
        final ServerLevel level;
        final TrainData previous, data = new TrainData(world -> world);
        final TrainService service = data.service;
        final ChunkLease hold;
        final BlockPos site, head;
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
            hold = new ChunkLease(level);
        }

        private void preload(TrainBox box) {
            hold.include(box, "express test");
            for (int x = box.min().getX() >> 4; x <= box.max().getX() >> 4; x++) {
                for (int z = box.min().getZ() >> 4; z <= box.max().getZ() >> 4; z++) level.getChunk(x, z);
            }
        }

        void start() {
            level.getDataStorage().set(TrainData.STORAGE, data);
            state.setGameStatus(GameState.GameStatus.INACTIVE);
            state.cancelPendingMapReset();
            preload(new TrainBox(site, site.offset(136, 20, 230)));
            preload(new TrainBox(head.offset(-144, -4, -18), head.offset(144, 8, 8)));
            service.createDemo(level, site, head, feedback::add);
            test.startSequence()
                    .thenWaitUntil(() -> test.assertTrue(hold.ready() && data.plans.containsKey("demo"), feedback.toString()))
                    .thenExecute(() -> service.createDemo(level, site.south(168), head, feedback::add, true))
                    .thenWaitUntil(() -> test.assertTrue(data.plans.containsKey("express"), feedback.toString()))
                    .thenExecute(() -> service.prepare(level, "express", Journey.Mode.STANDALONE, false, 42, feedback::add))
                    .thenWaitUntil(() -> test.assertTrue(data.active != null && data.active.journey.accessible(), feedback.toString()))
                    .thenExecute(() -> {
                        service.speed(level, 130);
                        service.side.prepare(level, "freight", 3, "right", 2, "left", 1);
                    })
                    .thenWaitUntil(() -> phase(Phase.APPROACH))
                    .thenExecute(() -> test.assertTrue(side().speed == 160, "relative speed counted twice"))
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
            level.getDataStorage().set(TrainData.STORAGE, previous);
            state.deserializeNBT(level.registryAccess(), game);
            hold.close();
        }
    }
}
