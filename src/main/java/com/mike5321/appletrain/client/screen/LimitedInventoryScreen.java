package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import org.jetbrains.annotations.NotNull;

/**
 * Restricted 9-slot inventory screen for alive adventure players.
 */
public class LimitedInventoryScreen extends LimitedHandledScreen<InventoryMenu> {
    public static final ResourceLocation BACKGROUND_TEXTURE = AppleTrainMod.id("textures/gui/container/limited_inventory.png");
    public static final ResourceLocation LOGO_TEXTURE = AppleTrainMod.id("textures/gui/game.png");

    public final LocalPlayer player;

    public LimitedInventoryScreen(@NotNull LocalPlayer player) {
        super(player.inventoryMenu, player.getInventory(), Component.empty());
        this.player = player;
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
        guiGraphics.blit(BACKGROUND_TEXTURE, this.leftPos, this.topPos, 0, 0, this.imageWidth, this.imageHeight);

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, guiGraphics.guiHeight(), 0f);
        float scale = 0.28f;
        guiGraphics.pose().scale(scale, scale, 1f);
        int logoHeight = 254;
        int logoWidth = 497;
        guiGraphics.pose().translate(0f, -230f, 0f);
        guiGraphics.innerBlit(
                LOGO_TEXTURE,
                (int) (-logoWidth / 2f),
                (int) (logoWidth / 2f),
                (int) (-logoHeight / 2f),
                (int) (logoHeight / 2f),
                0,
                0f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f
        );
        guiGraphics.pose().popPose();
        JourneyPanel.render(guiGraphics, leftPos);
    }

    @Override
    public void render(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        this.renderHoveredTooltip(guiGraphics, mouseX, mouseY);
    }
}
