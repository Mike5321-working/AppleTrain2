package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lightweight, isolated modular-train fixture for synchronous GameTests.
 * Builds a single 12x7x9 car (< Placement.BUDGET) in loaded chunks so full modular
 * prepare/board/play/finalize/recycle cycles complete deterministically without external dimensions.
 */
public final class ModularTestFixture implements AutoCloseable {
    private final ServerLevel level;
    private final TrainData previous;
    private final TrainData data;
    private final ChunkLease lease;
    private final CompoundTag savedMap;
    private final CompoundTag savedGame;
    private final BlockPos site;
    private final BlockPos head;
    private final BlockPos lobby;
    private final BlockPos readyBlock;
    private final TrainBox templateBox;
    private final TrainBox assembledBox;
    private final BlockPos lampPos;
    private final List<BlockPos> lobbyFloor = new ArrayList<>();

    public ModularTestFixture(ServerLevel level, BlockPos anchor) {
        this(level, anchor, true, false);
    }

    public ModularTestFixture(ServerLevel level, BlockPos anchor, boolean withLamp, boolean withRoomDoor) {
        this.level = level;
        this.previous = TrainData.get(level);
        this.data = new TrainData(world -> world);
        this.savedMap = level.getData(ModAttachments.MAP_VARIABLES).serializeNBT(level.registryAccess());
        this.savedGame = level.getData(ModAttachments.GAME_STATE).serializeNBT(level.registryAccess());
        this.lease = new ChunkLease(level);

        int baseX = anchor.getX() & ~15;
        int baseZ = anchor.getZ() & ~15;
        int y = Math.clamp(anchor.getY() + 100, level.getMinBuildHeight() + 16, level.getMaxBuildHeight() - 24);
        this.head = new BlockPos(baseX + 32, y, baseZ + 32);
        this.site = new BlockPos(baseX + 80, y, baseZ + 80);
        this.lobby = new BlockPos(baseX + 4, y, baseZ + 32);
        this.readyBlock = lobby.east(6);

        this.templateBox = new TrainBox(site, site.offset(11, 6, 8));
        this.assembledBox = templateBox.at(head, 2, 4);
        this.lampPos = assembledBox.world(new BlockPos(2, 4, 1));

        preload(new TrainBox(lobby.offset(-6, -3, -6), head.offset(24, 12, 16)));
        preload(new TrainBox(site.offset(-2, -2, -2), site.offset(14, 10, 12)));

        level.getDataStorage().set(TrainData.STORAGE, data);
        GameState game = level.getData(ModAttachments.GAME_STATE);
        game.clearRoleMap();
        game.setGameStatus(GameState.GameStatus.INACTIVE);

        for (int dx = -4; dx <= 12; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos floor = lobby.offset(dx, -1, dz);
                level.setBlock(floor, Blocks.SMOOTH_STONE.defaultBlockState(), BlockJournal.FLAGS);
                lobbyFloor.add(floor);
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlock(lobby.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                }
            }
        }
        for (BlockPos p : assembledBox.positions()) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        }

        buildTemplate(withLamp, withRoomDoor);

        MapVariablesState map = level.getData(ModAttachments.MAP_VARIABLES);
        map.setSpawnPos(new MapVariablesState.PosWithOrientation(Vec3.atBottomCenterOf(lobby), 0f, 0f));
        map.setSpectatorSpawnPos(new MapVariablesState.PosWithOrientation(Vec3.atBottomCenterOf(lobby.west(2)), 0f, 0f));
        map.setReadyArea(AABB.encapsulatingFullBlocks(readyBlock.offset(-2, -1, -2), readyBlock.offset(2, 3, 2)));
        map.setPlayArea(AABB.encapsulatingFullBlocks(lobby.offset(-4, -4, -6), head.offset(20, 10, 10)));
    }

    private void preload(TrainBox box) {
        lease.include(box, "modular test fixture");
        for (int cx = (box.min().getX() >> 4) - 1; cx <= (box.max().getX() >> 4) + 1; cx++) {
            for (int cz = (box.min().getZ() >> 4) - 1; cz <= (box.max().getZ() >> 4) + 1; cz++) {
                level.getChunk(cx, cz);
            }
        }
    }

    private void buildTemplate(boolean withLamp, boolean withRoomDoor) {
        for (BlockPos p : templateBox.positions()) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        }
        BlockState plank = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState roof = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        for (int x = 0; x < 12; x++) {
            for (int z = 0; z < 9; z++) {
                level.setBlock(site.offset(x, 2, z), plank, BlockJournal.FLAGS);
                level.setBlock(site.offset(x, 6, z), roof, BlockJournal.FLAGS);
                if (z == 0 || z == 8) {
                    for (int y = 3; y <= 5; y++) {
                        level.setBlock(site.offset(x, y, z), plank, BlockJournal.FLAGS);
                    }
                }
            }
        }
        if (withLamp) {
            level.setBlock(site.offset(2, 4, 1), ModBlocks.WALL_LAMP.get().defaultBlockState()
                    .setValue(BlockStateProperties.LIT, true), BlockJournal.FLAGS);
        }
        if (withRoomDoor) {
            BlockPos doorPos = site.offset(1, 3, 1);
            BlockState door = ModBlocks.SMALL_WOOD_DOOR.get().defaultBlockState().setValue(SmallDoorBlock.FACING, Direction.SOUTH);
            level.setBlock(doorPos, door.setValue(SmallDoorBlock.HALF, DoubleBlockHalf.LOWER), BlockJournal.FLAGS);
            level.setBlock(doorPos.above(), door.setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER), BlockJournal.FLAGS);
            if (level.getBlockEntity(doorPos) instanceof SmallDoorBlockEntity be) {
                be.setKeyName("A");
                be.setChanged();
            }
        }

        List<TrainTemplate.Spawn> spawns = new ArrayList<>();
        for (int x = 1; x <= 10; x++) {
            for (int z = 2; z <= 6; z++) {
                spawns.add(new TrainTemplate.Spawn(new BlockPos(x, 3, z), 0f));
            }
        }
        TrainTemplate template = new TrainTemplate("mini", 1, templateBox, new BlockPos(1, 2, 4), spawns, List.of(), null);
        data.templates.put(template.name(), template);
        TrainPlan plan = new TrainPlan("mini", 1, head, List.of(new TrainPlan.Slot(List.of("mini"))), "");
        data.plans.put(plan.name(), plan);
        data.selected = plan.name();
        data.setDirty();
    }

    public Vec3 lobbyPos() { return Vec3.atBottomCenterOf(lobby); }
    public Vec3 readyPos() { return Vec3.atBottomCenterOf(readyBlock); }
    public Vec3 outsideReadyPos() { return Vec3.atBottomCenterOf(lobby.east(1)); }
    public BlockPos headPos() { return head; }
    public BlockPos lampPos() { return lampPos; }
    public BlockPos interiorPos() { return assembledBox.world(new BlockPos(5, 3, 4)); }
    public TrainData data() { return data; }

    /** Callers skip the selection clock, but must still wait for the physical train. */
    public void waitStarting() {
        if (level.getData(ModAttachments.GAME_STATE).getGameStatus() != GameState.GameStatus.STARTING) {
            throw new AssertionError("Luggage should open before the first train tick");
        }
        for (int i = 0; i < 64; i++) {
            if (data.active != null && data.active.phase() == Journey.Phase.READY) return;
            TrainService.tick(level);
        }
        throw new AssertionError("Modular train did not reach READY state");
    }

    /** Advances modular recycling synchronously until the track is idle again. */
    public void waitIdle() {
        for (int i = 0; i < 64; i++) {
            if (!TrainService.occupied(level)) return;
            TrainService.tick(level);
        }
        throw new AssertionError("Modular train did not finish recycling");
    }

    /**
     * Mounts an active modular TrainRun immediately for unit-style tests (e.g. speed changes or blackout)
     * without running the multi-tick assembly/scenery pipeline.
     */
    public TrainRun mountActiveRun(int speed, List<UUID> participants) {
        return mountActiveRun(speed, participants, Map.of());
    }

    public TrainRun mountActiveRun(int speed, List<UUID> participants, Map<BlockPos, BlockState> bodyBlocks) {
        TrainPlan plan = data.plan("mini");
        CarInstance car = new CarInstance(UUID.randomUUID(), 1, "mini", 1, assembledBox, List.of(), List.of(), List.of());
        TrainRun run = new TrainRun(Journey.Mode.GAME, plan, 42L, List.of(car), Itinerary.EMPTY, Map.of());
        run.players.addAll(participants);
        bodyBlocks.forEach((pos, state) -> run.body.write(level, pos, state, null, 0));
        run.journey.ready();
        data.active = run;
        data.service.publish(level);
        data.service.speed(level, speed);
        return run;
    }

    @Override
    public void close() {
        if (data.active != null) {
            data.active = null;
        }
        data.service.publish(level);
        for (BlockPos p : assembledBox.positions()) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        }
        for (BlockPos p : templateBox.positions()) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        }
        for (BlockPos p : lobbyFloor) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
        }
        level.getDataStorage().set(TrainData.STORAGE, previous);
        level.getData(ModAttachments.MAP_VARIABLES).deserializeNBT(level.registryAccess(), savedMap);
        level.getData(ModAttachments.GAME_STATE).deserializeNBT(level.registryAccess(), savedGame);
        previous.service.publish(level);
        lease.close();
    }
}
