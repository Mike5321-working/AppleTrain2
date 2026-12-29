package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class BeveragePlateBlockEntity extends BlockEntity {
    private final List<ItemStack> storedItems = new ArrayList<>();
    private String poisoner = null;
    private PlateType plate = PlateType.DRINK;

    public BeveragePlateBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.BEVERAGE_PLATE.get(), pos, state);
    }

    private void sync() {
        if (this.level != null && !this.level.isClientSide) {
            this.setChanged();
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), Block.UPDATE_ALL);
        }
    }

    public static <T extends BlockEntity> void clientTick(Level level, BlockPos pos, BlockState state, T blockEntity) {
        if (blockEntity instanceof BeveragePlateBlockEntity tray) {
            ClientHooks.onBeveragePlateClientTick(level, pos, state, tray.getPoisoner());
        }
    }

    public List<ItemStack> getStoredItems() {
        return this.storedItems;
    }

    public void addItem(@NotNull ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        this.storedItems.add(stack.copy());
        this.sync();
    }

    public String getPoisoner() {
        return this.poisoner;
    }

    public void setPoisoner(String poisoner) {
        this.poisoner = poisoner;
        this.sync();
    }

    public boolean isDrink() {
        return this.plate == PlateType.DRINK;
    }

    public void setDrink(boolean drink) {
        this.plate = drink ? PlateType.DRINK : PlateType.FOOD;
        this.sync();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        CompoundTag itemsTag = new CompoundTag();
        for (int i = 0; i < this.storedItems.size(); i++) {
            if (!this.storedItems.get(i).isEmpty()) {
                itemsTag.put("Item" + i, this.storedItems.get(i).save(registries));
            }
        }
        tag.put("Items", itemsTag);
        if (this.poisoner != null) {
            tag.putString("poisoner", this.poisoner);
        }
        tag.putBoolean("Drink", this.plate == PlateType.DRINK);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.storedItems.clear();
        if (tag.contains("Items")) {
            CompoundTag itemsTag = tag.getCompound("Items");
            for (String key : itemsTag.getAllKeys()) {
                Optional<ItemStack> itemStack = ItemStack.parse(registries, itemsTag.get(key));
                itemStack.ifPresent(this.storedItems::add);
            }
        }
        this.poisoner = tag.contains("poisoner") ? tag.getString("poisoner") : null;
        this.plate = tag.getBoolean("Drink") ? PlateType.DRINK : PlateType.FOOD;
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = this.saveWithoutMetadata(registries);
        tag.remove("poisoner");
        if (level != null && !level.isClientSide && poisoner != null) {
            var game = level.getData(com.mike5321.appletrain.state.ModAttachments.GAME_STATE);
            tag.putString("poisoner", game.poisonMarker(poisoner).toString());
        }
        return tag;
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public enum PlateType {
        DRINK,
        FOOD
    }
}
