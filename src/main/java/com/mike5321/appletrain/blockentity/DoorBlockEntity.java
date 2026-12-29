package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.block.DoorPartBlock;
import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public abstract class DoorBlockEntity extends SyncingBlockEntity {
    public AnimationState state = new AnimationState();
    protected long lastUpdate = 0L;
    protected boolean open;
    protected int age = 0;

    private String keyName = "";
    private int closeCountdown = 0;
    private int jammedTime = 0;
    private boolean blasted = false;

    public DoorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        this.open = state.getValue(BlockStateProperties.OPEN);
        this.state.start(this.age);
        this.state.fastForward(10, 1);
    }

    public static <T extends DoorBlockEntity> void clientTick(Level level, BlockPos pos, BlockState state, T entity) {
        entity.age++;
    }

    public static <T extends DoorBlockEntity> void serverTick(Level level, BlockPos pos, BlockState state, T entity) {
        if (state.getBlock() instanceof TrainDoorBlock
                && TrainService.controlled(level, pos)) return;
        if (state.getValue(DoorPartBlock.OPEN) && !entity.isBlasted()) {
            entity.setCloseCountdown(entity.getCloseCountdown() - 1);
            if (entity.getCloseCountdown() <= 0 && entity instanceof SmallDoorBlockEntity smallDoor) {
                SmallDoorBlock.toggleDoor(state, level, smallDoor, pos);
            }
        } else {
            entity.setCloseCountdown(0);
        }

        if (entity.isJammed()) {
            entity.setJammed(entity.getJammedTime() - 1);
        }
    }

    public void toggle(boolean silent) {
        if (this.level == null || this.level.getGameTime() == this.lastUpdate || this.isBlasted() || stationControlled()) {
            return;
        }
        this.toggleOpen();
        if (!silent) {
            this.playToggleSound();
        }
        this.toggleBlocks();
    }

    /** Called by the station interlock only. Bypass automatic pairing and the generic one-toggle-per-tick guard. */
    public void setPlatformOpen(boolean desired) {
        if (level == null || level.isClientSide || !stationControlled() || isBlasted() || open == desired) return;
        lastUpdate = level.getGameTime();
        open = desired;
        closeCountdown = 0;
        level.blockEvent(worldPosition, getBlockState().getBlock(), 1, desired ? 1 : 0);
        toggleBlocks();
        playToggleSound();
        setChanged();
    }

    protected void toggleOpen() {
        if (this.level != null) {
            this.lastUpdate = this.level.getGameTime();
            this.open = !this.open;
            this.level.blockEvent(this.worldPosition, this.getBlockState().getBlock(), 1, this.open ? 1 : 0);
            this.closeCountdown = this.open ? GameplayHooks.getDoorAutoCloseTicks() : 0;
        }
    }

    protected void playToggleSound() {
        if (this.level == null) {
            return;
        }
        this.level.playSound(null, this.worldPosition, ModSounds.BLOCK_DOOR_TOGGLE.get(), SoundSource.BLOCKS, 1f, 1f);
    }

    protected abstract void toggleBlocks();

    public boolean isOpen() {
        return this.open;
    }

    public void setOpen(boolean open) {
        this.open = open;
    }

    public float getYaw() {
        return 180 - this.getFacing().toYRot();
    }

    public Direction getFacing() {
        return this.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
    }

    public int getAge() {
        return this.age;
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (this.level != null && id == 1) {
            this.state.start(this.age);
            this.open = param != 0;
            return true;
        }
        return super.triggerEvent(id, param);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("open", this.isOpen());
        tag.putBoolean("blasted", this.isBlasted());
        tag.putInt("closeCountdown", this.getCloseCountdown());
        tag.putInt("jammedTime", this.getJammedTime());
        tag.putString("keyName", this.getKeyName());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.setOpen(tag.getBoolean("open"));
        this.setBlasted(tag.getBoolean("blasted"));
        this.setCloseCountdown(tag.getInt("closeCountdown"));
        this.setJammed(tag.getInt("jammedTime"));
        this.setKeyName(tag.getString("keyName"));
    }

    public String getKeyName() {
        return this.keyName;
    }

    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public int getCloseCountdown() {
        return this.closeCountdown;
    }

    public void setCloseCountdown(int closeCountdown) {
        this.closeCountdown = closeCountdown;
    }

    public void setJammed(int time) {
        this.jammedTime = time;
    }

    private boolean stationControlled() {
        return this.level != null && getBlockState().getBlock() instanceof TrainDoorBlock
                && TrainService.controlled(this.level, getBlockPos());
    }

    public void jam() {
        if (stationControlled()) return;
        this.setJammed(GameplayHooks.getJammedDoorTicks());
        if (this.open) {
            this.toggle(false);
        }
    }

    public void blast() {
        if (stationControlled()) return;
        if (!this.open) {
            this.toggle(false);
        }
        this.setBlasted(true);
    }

    public boolean isJammed() {
        return this.jammedTime > 0;
    }

    public int getJammedTime() {
        return this.jammedTime;
    }

    public boolean isBlasted() {
        return this.blasted;
    }

    public void setBlasted(boolean blasted) {
        this.blasted = blasted;
    }
}
