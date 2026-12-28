package com.mike5321.appletrain.item;

import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

public class DerringerItem extends RevolverItem {
    public static final int COOLDOWN_COLOR = 0xC90000;

    public DerringerItem(Properties properties) {
        super(properties);
    }

    @Override
    protected ClientHooks.GunKind getGunKind() {
        return ClientHooks.GunKind.DERRINGER;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        boolean used = stack.getOrDefault(ModDataComponents.USED.get(), false);
        if (used) {
            tooltipComponents.add(Component.translatable("tip.derringer.used").withColor(COOLDOWN_COLOR));
        }
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
    }
}
