package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class HornBlockEntity extends BlockEntity {
    public double prevPull;
    public double pull;
    public int cooldown;

    public HornBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.HORN.get(), pos, state);
    }

    public static void tick(Level level, BlockPos pos, BlockState state, @NotNull HornBlockEntity horn) {
        horn.prevPull = horn.pull;
        if (horn.pull > 0) {
            horn.pull -= 0.05f;
            if (horn.pull < 0.01f) {
                horn.pull = 0;
                if (level != null) {
                    level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
                }
            }
        }
        horn.cooldown--;
    }

    public void pull(int pull) {
        if (this.cooldown <= 0) {
            this.cooldown = 600; // 30s
        }
        this.pull = pull;
        if (this.level != null) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), Block.UPDATE_CLIENTS);
        }
        this.setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("pull", this.pull);
        tag.putInt("cooldown", this.cooldown);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.pull = tag.getDouble("pull");
        this.cooldown = tag.getInt("cooldown");
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveWithoutMetadata(registries);
    }
}
