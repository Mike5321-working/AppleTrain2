package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.gui.StoreRenderer;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.network.StoreBuyPayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.util.ShopEntry;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Restricted 9-slot inventory screen that also displays the killer shop bar above the hotbar.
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
        if (!this.player.level().getData(ModAttachments.GAME_STATE).canUseKillerFeatures(this.player)) {
            return;
        }
        List<ShopEntry> entries = GameConstants.SHOP_ENTRIES;
        int spacing = 38;
        int startX = this.width / 2 - entries.size() * spacing / 2 + 9;
        int y = this.topPos - 46;
        for (int i = 0; i < entries.size(); i++) {
            this.addRenderableWidget(new StoreItemWidget(this, startX + spacing * i, y, entries.get(i), i));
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
    }

    @Override
    public void render(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        this.renderHoveredTooltip(guiGraphics, mouseX, mouseY);
        StoreRenderer.renderHud(this.font, this.player, guiGraphics, partialTick);
    }

    public static class StoreItemWidget extends Button {
        public final LimitedInventoryScreen screen;
        public final ShopEntry entry;

        public StoreItemWidget(LimitedInventoryScreen screen, int x, int y, @NotNull ShopEntry entry, int index) {
            super(x, y, 16, 16, entry.stack().getHoverName(), btn -> PacketDistributor.sendToServer(new StoreBuyPayload(index)), DEFAULT_NARRATION);
            this.screen = screen;
            this.entry = entry;
        }

        @Override
        protected void renderWidget(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(guiGraphics, mouseX, mouseY, partialTick);
            guiGraphics.blitSprite(this.entry.type().getTexture(), this.getX() - 7, this.getY() - 7, 30, 30);
            guiGraphics.renderItem(this.entry.stack(), this.getX(), this.getY());
            if (this.isHovered()) {
                this.screen.renderLimitedInventoryTooltip(guiGraphics, this.entry.stack());
                drawShopSlotHighlight(guiGraphics, this.getX(), this.getY(), 0);
            }
            MutableComponent price = Component.literal(this.entry.price() + "\uE781");
            guiGraphics.renderTooltip(this.screen.font, price, this.getX() - 4 - this.screen.font.width(price) / 2, this.getY() - 9);
        }

        private static void drawShopSlotHighlight(GuiGraphics guiGraphics, int x, int y, int z) {
            int color = 0x90FFBF49;
            guiGraphics.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 14, color, color, z);
            guiGraphics.fillGradient(RenderType.guiOverlay(), x, y + 14, x + 15, y + 15, color, color, z);
            guiGraphics.fillGradient(RenderType.guiOverlay(), x, y + 15, x + 14, y + 16, color, color, z);
        }

        @Override
        public void renderString(@NotNull GuiGraphics guiGraphics, @NotNull Font font, int color) {
        }
    }
}
