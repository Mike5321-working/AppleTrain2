package com.mike5321.appletrain.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.InventoryMenu;
import org.jetbrains.annotations.NotNull;

/**
 * Restricted 9-slot inventory screen for alive adventure players.
 */
public class LimitedInventoryScreen extends LimitedHandledScreen<InventoryMenu> {
    public LimitedInventoryScreen(@NotNull LocalPlayer player) {
        super(player.inventoryMenu, player.getInventory(), Component.empty());
    }

    @Override
    protected void init() {
        super.init();
        if (JourneyPanel.current() != null) {
            this.leftPos = Math.max(this.leftPos, Math.min(212, width - imageWidth - 6));
        }
    }

    @Override
    protected void renderBg(@NotNull GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        JourneyPanel.render(guiGraphics, leftPos);
    }

    @Override
    public void render(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        this.renderHoveredTooltip(guiGraphics, mouseX, mouseY);
    }
}
