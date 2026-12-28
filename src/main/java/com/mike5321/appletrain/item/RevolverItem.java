package com.mike5321.appletrain.item;

import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class RevolverItem extends PistolItem implements SkinnedItem {
    public static final Vec3 DEFAULT_FLASH_OFFSET = new Vec3(0.1f, 0.275f, -0.25f);

    public RevolverItem(Properties properties) {
        super(properties);
    }

    @Override
    protected ClientHooks.GunKind getGunKind() {
        return ClientHooks.GunKind.REVOLVER;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        this.ensureOwnerComponent(stack, entity);
        super.inventoryTick(stack, level, entity, slotId, isSelected);
    }

    @Override
    public ModCosmetics.ItemSkinsManager getSkinManager() {
        return ModCosmetics.REVOLVER_SKINS_MANAGER;
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack stack, ItemStack other, Slot slot, ClickAction action, Player player, SlotAccess access) {
        if (action == ClickAction.SECONDARY && other.isEmpty()) {
            ModCosmetics.cycleSkin(player, stack, this.getSkinManager());
            return true;
        }
        return false;
    }
}
