package com.mike5321.appletrain.client.util;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.item.SkinnedItem;
import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.util.TooltipTextUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Appends cooldown timers, item descriptions, and weapon skin information to item tooltips.
 */
public final class ModItemTooltips {
    public static final int COOLDOWN_COLOR = 0xC90000;
    public static final int LETTER_COLOR = 0xC5AE8B;
    public static final int REGULAR_TOOLTIP_COLOR = 0x808080;

    private ModItemTooltips() {
    }

    public static void appendTooltips(@NotNull ItemStack itemStack, @NotNull List<Component> tooltipList) {
        addCooldownText(ModItems.KNIFE.get(), tooltipList, itemStack);
        addCooldownText(ModItems.REVOLVER.get(), tooltipList, itemStack);
        addCooldownText(ModItems.DERRINGER.get(), tooltipList, itemStack);
        addCooldownText(ModItems.GRENADE.get(), tooltipList, itemStack);
        addCooldownText(ModItems.LOCKPICK.get(), tooltipList, itemStack);
        addCooldownText(ModItems.CROWBAR.get(), tooltipList, itemStack);
        addCooldownText(ModItems.BODY_BAG.get(), tooltipList, itemStack);
        addCooldownText(ModItems.PSYCHO_MODE.get(), tooltipList, itemStack);
        addCooldownText(ModItems.BLACKOUT.get(), tooltipList, itemStack);

        addTooltipForItem(ModItems.KNIFE.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.REVOLVER.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.DERRINGER.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.GRENADE.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.PSYCHO_MODE.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.POISON_VIAL.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.SCORPION.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.FIRECRACKER.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.LOCKPICK.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.CROWBAR.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.BODY_BAG.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.BLACKOUT.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.NOTE.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.WORKSHOP_PASS.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.TRAIN_CONTROLLER.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.COMPONENT_MARKER.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.TRAIN_BLUEPRINT.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.ROUTE_PLANNER.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.TRAIN_REMOTE.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.POWER_TABLET.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.EVENT_DIRECTOR.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.MATCH_FLAG.get(), itemStack, tooltipList);
        addTooltipForItem(ModItems.YARD_PASS.get(), itemStack, tooltipList);
    }

    private static void addTooltipForItem(Item item, @NotNull ItemStack itemStack, List<Component> tooltipList) {
        if (!itemStack.is(item)) {
            return;
        }
        tooltipList.addAll(TooltipTextUtil.getTooltipForItem(item, Style.EMPTY.withColor(REGULAR_TOOLTIP_COLOR)));

        if (item instanceof SkinnedItem itemWithSkin) {
            ModCosmetics.ItemSkinsManager.Skin skin = ModCosmetics.getSkin(itemWithSkin.getSkinManager(), itemStack);
            if (skin != null) {
                MutableComponent skinLine = Component.translatable("tip.skin")
                        .withStyle(style -> style.withColor(0xFF404040))
                        .append(Component.literal(TooltipTextUtil.formatValueString(skin.tooltipName))
                                .withStyle(style -> style.withColor(skin.getColor())));
                if (ClientStateCache.isAllowFreeWeaponSkins()) {
                    skinLine.append(Component.translatable("tip.change_skin")
                            .withStyle(style -> style.withColor(0xFF404040)));
                }
                tooltipList.add(skinLine);
            }
        }
    }

    private static void addCooldownText(Item item, List<Component> tooltipList, @NotNull ItemStack itemStack) {
        if (!itemStack.is(item)) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemCooldowns cooldowns = player.getCooldowns();
        if (cooldowns.isOnCooldown(item)) {
            ItemCooldowns.CooldownInstance entry = cooldowns.cooldowns.get(item);
            if (entry != null) {
                int timeLeft = entry.endTime - cooldowns.tickCount;
                if (timeLeft > 0) {
                    int minutes = (int) Math.floor((double) timeLeft / 1200.0);
                    int seconds = (timeLeft - (minutes * 1200)) / 20;
                    String countdown = (minutes > 0 ? minutes + "m" : "") + (seconds > 0 ? seconds + "s" : "");
                    if (countdown.isEmpty()) {
                        countdown = "0s";
                    }
                    tooltipList.add(Component.translatable("tip.cooldown", countdown).withColor(COOLDOWN_COLOR));
                }
            }
        }
    }
}
