package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class TrimmedBedBlockEntity extends BlockEntity {
    private @Nullable UUID poisonMarker;
    private boolean hasScorpion = false;
    private UUID poisoner;

    public TrimmedBedBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public static TrimmedBedBlockEntity create(BlockPos pos, BlockState state) {
        return new TrimmedBedBlockEntity(ModBlockEntities.TRIMMED_BED.get(), pos, state);
    }

    public boolean hasScorpion() {
        return this.hasScorpion;
    }

    public void setHasScorpion(boolean hasScorpion, @Nullable UUID poisoner) {
        this.hasScorpion = hasScorpion;
        this.poisoner = poisoner;
        this.sync();
    }

    public UUID getPoisoner() {
        return this.poisoner;
    }

    private void sync() {
        if (this.level != null && !this.level.isClientSide) {
            this.setChanged();
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), Block.UPDATE_ALL);
        }
    }

    public static <T extends BlockEntity> void clientTick(Level level, BlockPos pos, BlockState state, T blockEntity) {
        if (blockEntity instanceof TrimmedBedBlockEntity entity) {
            ClientHooks.onTrimmedBedClientTick(level, pos, state, entity.hasScorpion(), entity.poisonMarker);
        }
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = this.saveWithoutMetadata(registries);
        tag.remove("poisoner");
        if (this.poisoner != null && this.level != null && !this.level.isClientSide) {
            tag.putUUID("PoisonMarker", this.level.getData(ModAttachments.GAME_STATE)
                    .poisonMarkerFor(this.poisoner.toString()));
        }
        return tag;
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("hasScorpion", this.hasScorpion);
        if (this.poisoner != null) {
            tag.putUUID("poisoner", this.poisoner);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.poisonMarker = tag.hasUUID("PoisonMarker") ? tag.getUUID("PoisonMarker") : null;
        this.hasScorpion = tag.getBoolean("hasScorpion");
        this.poisoner = tag.hasUUID("poisoner") ? tag.getUUID("poisoner") : null;
    }
}
