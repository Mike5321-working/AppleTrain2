package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.registry.ModProperties;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Workshop;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Replaces Wathe's WorldBlackoutComponent.
 * Manages train-wide light blackouts and flickers on the server and syncs active blackout ticks to clients.
 */
public class BlackoutState implements INBTSerializable<CompoundTag> {
    private final Level level;
    private final List<BlackoutDetails> blackouts = new ArrayList<>();
    private int ticks = 0;

    public BlackoutState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.BLACKOUT);
    }

    public void reset() {
        for (BlackoutDetails detail : this.blackouts) {
            detail.end(this.level);
        }
        this.blackouts.clear();
        if (this.ticks != 0) {
            this.ticks = 0;
            this.sync();
        }
    }

    public void clientTick() {
        if (this.ticks > 0) {
            this.ticks--;
        }
    }

    public void serverTick() {
        for (int i = 0; i < this.blackouts.size(); i++) {
            BlackoutDetails detail = this.blackouts.get(i);
            detail.tick(this.level);
            if (detail.time <= 0) {
                detail.end(this.level);
                this.blackouts.remove(i);
                i--;
            }
        }
        if (this.ticks > 0) {
            this.ticks--;
            if (this.ticks == 0) {
                this.sync();
            }
        }
    }

    public boolean isBlackoutActive() {
        return this.ticks > 0;
    }

    public int getTicks() {
        return this.ticks;
    }

    public boolean triggerBlackout() {
        return triggerBlackout(GameConstants.BLACKOUT_MIN_DURATION, GameConstants.BLACKOUT_MAX_DURATION);
    }

    public boolean triggerBlackout(int minTicks, int maxTicks) {
        if (Workshop.is(level) || this.ticks > 0) return false;
        int range = Math.max(1, maxTicks - minTicks);
        TrainRun run = level instanceof ServerLevel world ? TrainService.active(world) : null;
        if (run != null) {
            if (run.game() == null || !level.getData(ModAttachments.GAME_STATE).isRunning()) return false;
            run.forEachBodyBlock(pos -> blackout(pos, minTicks, range));
        } else {
            AABB area = this.level.getData(ModAttachments.MAP_VARIABLES).getPlayArea();
            for (BlockPos pos : BlockPos.betweenClosed((int) area.minX, (int) area.minY, (int) area.minZ,
                    (int) area.maxX, (int) area.maxY, (int) area.maxZ)) {
                blackout(pos, minTicks, range);
            }
        }
        if (this.level instanceof ServerLevel serverLevel) {
            for (ServerPlayer player : serverLevel.players()) {
                if (run != null && !run.participant(player.getUUID())) continue;
                player.connection.send(new ClientboundSoundPacket(
                        ModSounds.AMBIENT_BLACKOUT,
                        SoundSource.PLAYERS,
                        player.getX(), player.getY(), player.getZ(),
                        100f, 1f,
                        player.getRandom().nextLong()
                ));
            }
        }
        this.sync();
        return true;
    }

    private void blackout(BlockPos pos, int minTicks, int range) {
        BlockState state = this.level.getBlockState(pos);
        if (!state.hasProperty(BlockStateProperties.LIT) || !state.hasProperty(ModProperties.ACTIVE)) return;
        int duration = minTicks + this.level.random.nextInt(range);
        this.ticks = Math.max(this.ticks, duration);
        BlackoutDetails detail = new BlackoutDetails(pos.immutable(), duration, state.getValue(BlockStateProperties.LIT));
        detail.init(this.level);
        this.blackouts.add(detail);
    }

    public CompoundTag writeSyncTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("ticks", this.ticks);
        return tag;
    }

    public void readSyncTag(@NotNull CompoundTag tag) {
        this.ticks = tag.getInt("ticks");
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (BlackoutDetails detail : this.blackouts) {
            list.add(detail.writeToNbt());
        }
        tag.put("blackouts", list);
        tag.putInt("ticks", this.ticks);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.blackouts.clear();
        this.ticks = tag.getInt("ticks");
        ListTag list = tag.getList("blackouts", Tag.TAG_COMPOUND);
        for (Tag element : list) {
            if (element instanceof CompoundTag compound) {
                BlackoutDetails detail = new BlackoutDetails(compound);
                if (detail.time > this.ticks) {
                    this.ticks = detail.time;
                }
                this.blackouts.add(detail);
            }
        }
    }

    public static class BlackoutDetails {
        private final BlockPos pos;
        private final boolean original;
        private int time;

        public BlackoutDetails(BlockPos pos, int time, boolean original) {
            this.pos = pos;
            this.time = time;
            this.original = original;
        }

        public BlackoutDetails(@NotNull CompoundTag tag) {
            this.pos = new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
            this.time = tag.getInt("time");
            this.original = tag.getBoolean("original");
        }

        public void init(@NotNull Level level) {
            BlockState state = level.getBlockState(this.pos);
            if (!state.hasProperty(BlockStateProperties.LIT) || !state.hasProperty(ModProperties.ACTIVE)) {
                return;
            }
            level.setBlock(this.pos, state.setValue(BlockStateProperties.LIT, false).setValue(ModProperties.ACTIVE, false), Block.UPDATE_ALL);
            level.playSound(null, this.pos, ModSounds.BLOCK_LIGHT_TOGGLE.get(), SoundSource.BLOCKS, 0.5f, 1f);
        }

        public void end(@NotNull Level level) {
            BlockState state = level.getBlockState(this.pos);
            if (!state.hasProperty(BlockStateProperties.LIT) || !state.hasProperty(ModProperties.ACTIVE)) {
                return;
            }
            level.setBlock(this.pos, state.setValue(BlockStateProperties.LIT, this.original && TrainService.mayIlluminate(level, this.pos)).setValue(ModProperties.ACTIVE, true), Block.UPDATE_ALL);
            level.playSound(null, this.pos, ModSounds.BLOCK_LIGHT_TOGGLE.get(), SoundSource.BLOCKS, 0.5f, 0.5f);
        }

        public void tick(@NotNull Level level) {
            if (this.time > 0) {
                this.time--;
            }
            if (this.time > 5) {
                return;
            }
            BlockState state = level.getBlockState(this.pos);
            if (!state.hasProperty(BlockStateProperties.LIT) || !state.hasProperty(ModProperties.ACTIVE)) {
                return;
            }
            switch (this.time) {
                case 0 -> this.end(level);
                case 1, 3 -> {
                    level.setBlock(this.pos, state.setValue(BlockStateProperties.LIT, false), Block.UPDATE_ALL);
                    level.playSound(null, this.pos, ModSounds.BLOCK_BUTTON_TOGGLE_NO_POWER.get(), SoundSource.BLOCKS, 0.1f, 1f);
                }
                case 2, 5 -> {
                    if (!TrainService.mayIlluminate(level, this.pos)) return;
                    level.setBlock(this.pos, state.setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
                    level.playSound(null, this.pos, ModSounds.BLOCK_BUTTON_TOGGLE_NO_POWER.get(), SoundSource.BLOCKS, 0.1f, 1f);
                }
                default -> {
                }
            }
        }

        public CompoundTag writeToNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("x", this.pos.getX());
            tag.putInt("y", this.pos.getY());
            tag.putInt("z", this.pos.getZ());
            tag.putInt("time", this.time);
            tag.putBoolean("original", this.original);
            return tag;
        }
    }
}
