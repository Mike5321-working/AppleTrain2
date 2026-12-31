package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.datafixers.util.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Minimal container screen exposing only the 9 hotbar slots (indices 36..44) for survival/adventure gameplay.
 */
public abstract class LimitedHandledScreen<T extends AbstractContainerMenu> extends Screen implements MenuAccess<T> {
    public static final int Y_OFFSET = 134;
    private static final int HOTBAR_FIRST_SLOT = 36;
    private static final int HOTBAR_LAST_SLOT = 44;

    protected int imageWidth = 176;
    protected int imageHeight = 32;
    protected int leftPos;
    protected int topPos;

    protected final T menu;
    protected @Nullable Slot hoveredSlot;

    private final Set<Slot> dragSlots = new LinkedHashSet<>();
    private boolean dragging = false;
    private int dragMode = 0;
    private int dragButton = -1;
    private int dragRemainder = 0;
    private boolean skipNextRelease = true;

    private @Nullable Slot lastClickSlot;
    private long lastClickMs = 0L;
    private int lastClickButton = -1;
    private boolean isDoubleClick = false;

    protected LimitedHandledScreen(T menu, Inventory playerInventory, Component title) {
        super(title);
        this.menu = menu;
    }

    public static int getYOffset() {
        return Y_OFFSET;
    }

    public static boolean isHotbarSlot(@Nullable Slot slot) {
        return slot != null && slot.index >= HOTBAR_FIRST_SLOT && slot.index <= HOTBAR_LAST_SLOT;
    }

    @Override
    protected void init() {
        this.leftPos = (this.width - this.imageWidth) / 2;
        this.topPos = (this.height - this.imageHeight) / 2;
    }

    @Override
    public void render(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        int originX = this.leftPos;
        int originY = this.topPos - Y_OFFSET;
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        RenderSystem.disableDepthTest();
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) originX, (float) originY, 0.0F);
        this.hoveredSlot = null;

        for (Slot slot : this.menu.slots) {
            if (!isHotbarSlot(slot)) {
                continue;
            }
            guiGraphics.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, 0x80000000);
            this.renderHotbarSlot(guiGraphics, slot);
            if (this.isMouseOverSlot(slot, mouseX, mouseY)) {
                this.hoveredSlot = slot;
                if (slot.isHighlightable()) {
                    drawSlotHighlight(guiGraphics, slot.x, slot.y, 0);
                }
            }
        }

        ItemStack carried = this.menu.getCarried();
        if (!carried.isEmpty()) {
            String countOverride = null;
            ItemStack preview = carried;
            if (this.dragging && this.dragSlots.size() > 1) {
                preview = carried.copyWithCount(this.dragRemainder);
                if (preview.isEmpty()) {
                    countOverride = ChatFormatting.YELLOW + "0";
                }
            }
            this.renderCarriedItem(guiGraphics, preview, mouseX - originX - 8, mouseY - originY - 8, countOverride);
        }

        guiGraphics.pose().popPose();
        RenderSystem.enableDepthTest();
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderTransparentBackground(guiGraphics);
        this.renderBg(guiGraphics, partialTick, mouseX, mouseY);
    }

    protected abstract void renderBg(@NotNull GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY);

    public static void drawSlotHighlight(@NotNull GuiGraphics guiGraphics, int x, int y, int blitOffset) {
        guiGraphics.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 16, -2130706433, -2130706433, blitOffset);
    }

    protected void renderHoveredTooltip(@NotNull GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (!this.menu.getCarried().isEmpty() || this.hoveredSlot == null || !this.hoveredSlot.hasItem()) {
            return;
        }
        this.renderLimitedInventoryTooltip(guiGraphics, this.hoveredSlot.getItem());
    }

    public void renderLimitedInventoryTooltip(@NotNull GuiGraphics guiGraphics, @NotNull ItemStack itemStack) {
        if (this.minecraft == null) {
            return;
        }
        List<Component> tooltips = new ArrayList<>(Screen.getTooltipFromItem(this.minecraft, itemStack));
        if (tooltips.isEmpty()) {
            return;
        }
        List<Component> titleLine = List.of(tooltips.removeFirst());
        int nameWidth = this.font.width(itemStack.getHoverName().getString());
        int bodyWidth = 0;
        for (Component line : tooltips) {
            bodyWidth = Math.max(bodyWidth, this.font.width(line.getString()));
        }
        guiGraphics.renderTooltip(this.font, titleLine, itemStack.getTooltipImage(), itemStack, this.leftPos + 76 - (nameWidth / 2), this.topPos - 2);
        if (bodyWidth > 0) {
            guiGraphics.renderTooltip(this.font, tooltips, itemStack.getTooltipImage(), itemStack, this.leftPos + 76 - (bodyWidth / 2), this.topPos + 50);
        }
    }

    private void renderCarriedItem(GuiGraphics guiGraphics, ItemStack stack, int x, int y, @Nullable String countText) {
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, 232.0F);
        guiGraphics.renderItem(stack, x, y);
        guiGraphics.renderItemDecorations(this.font, stack, x, y, countText);
        guiGraphics.pose().popPose();
    }

    private void renderHotbarSlot(GuiGraphics guiGraphics, Slot slot) {
        int sx = slot.x;
        int sy = slot.y;
        ItemStack displayStack = slot.getItem();
        ItemStack carried = this.menu.getCarried();
        boolean highlightDrag = false;
        String countOverride = null;

        if (this.dragging && this.dragSlots.contains(slot) && !carried.isEmpty()) {
            if (this.dragSlots.size() == 1) {
                return;
            }
            if (AbstractContainerMenu.canItemQuickReplace(slot, carried, true) && this.menu.canDragTo(slot)) {
                highlightDrag = true;
                int maxCount = Math.min(carried.getMaxStackSize(), slot.getMaxStackSize(carried));
                int existing = slot.getItem().isEmpty() ? 0 : slot.getItem().getCount();
                int placed = AbstractContainerMenu.getQuickCraftPlaceCount(this.dragSlots, this.dragMode, carried) + existing;
                if (placed > maxCount) {
                    placed = maxCount;
                    countOverride = ChatFormatting.YELLOW.toString() + maxCount;
                }
                displayStack = carried.copyWithCount(placed);
            } else {
                this.dragSlots.remove(slot);
                this.recomputeDragRemainder();
            }
        }

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, 100.0F);
        boolean drewBackgroundSprite = false;
        if (displayStack.isEmpty() && this.minecraft != null) {
            Pair<ResourceLocation, ResourceLocation> icon = slot.getNoItemIcon();
            if (icon != null) {
                TextureAtlasSprite sprite = this.minecraft.getTextureAtlas(icon.getFirst()).apply(icon.getSecond());
                guiGraphics.blit(sx, sy, 0, 16, 16, sprite);
                drewBackgroundSprite = true;
            }
        }

        if (!drewBackgroundSprite) {
            if (highlightDrag) {
                guiGraphics.fill(sx, sy, sx + 16, sy + 16, -2130706433);
            }
            int seed = sx + sy * this.imageWidth;
            if (slot.isFake()) {
                guiGraphics.renderFakeItem(displayStack, sx, sy, seed);
            } else {
                guiGraphics.renderItem(displayStack, sx, sy, seed);
            }
            guiGraphics.renderItemDecorations(this.font, displayStack, sx, sy, countOverride);
        }
        guiGraphics.pose().popPose();
    }

    private void recomputeDragRemainder() {
        ItemStack carried = this.menu.getCarried();
        if (carried.isEmpty() || !this.dragging) {
            return;
        }
        if (this.dragMode == 2) {
            this.dragRemainder = carried.getMaxStackSize();
            return;
        }
        int remaining = carried.getCount();
        for (Slot slot : this.dragSlots) {
            ItemStack current = slot.getItem();
            int existing = current.isEmpty() ? 0 : current.getCount();
            int cap = Math.min(carried.getMaxStackSize(), slot.getMaxStackSize(carried));
            int target = Math.min(AbstractContainerMenu.getQuickCraftPlaceCount(this.dragSlots, this.dragMode, carried) + existing, cap);
            remaining -= (target - existing);
        }
        this.dragRemainder = remaining;
    }

    private @Nullable Slot findHotbarSlotAt(double mouseX, double mouseY) {
        for (Slot slot : this.menu.slots) {
            if (isHotbarSlot(slot) && this.isMouseOverSlot(slot, mouseX, mouseY)) {
                return slot;
            }
        }
        return null;
    }

    private boolean isMouseOverSlot(Slot slot, double mouseX, double mouseY) {
        double localX = mouseX - this.leftPos;
        double localY = mouseY + Y_OFFSET - this.topPos;
        return localX >= slot.x - 1 && localX < slot.x + 17 && localY >= slot.y - 1 && localY < slot.y + 17;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return false;
        }
        boolean isClone = this.minecraft.options.keyPickItem.matchesMouse(button) && this.minecraft.gameMode.hasInfiniteItems();
        Slot slot = this.findHotbarSlotAt(mouseX, mouseY);
        long now = Util.getMillis();
        this.isDoubleClick = this.lastClickSlot == slot && (now - this.lastClickMs) < 250L && this.lastClickButton == button;
        this.skipNextRelease = false;

        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT && button != GLFW.GLFW_MOUSE_BUTTON_RIGHT && !isClone) {
            this.handleAuxiliaryMouseSwap(button);
        } else if (slot != null && !this.dragging) {
            if (this.menu.getCarried().isEmpty()) {
                this.dispatchSlotClick(slot, slot.index, button, isClone ? ClickType.CLONE : ClickType.PICKUP);
                this.skipNextRelease = true;
            } else {
                this.dragging = true;
                this.dragButton = button;
                this.dragSlots.clear();
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    this.dragMode = 0;
                } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    this.dragMode = 1;
                } else if (isClone) {
                    this.dragMode = 2;
                }
            }
        }

        this.lastClickSlot = slot;
        this.lastClickMs = now;
        this.lastClickButton = button;
        return true;
    }

    private void handleAuxiliaryMouseSwap(int button) {
        if (this.minecraft == null || this.hoveredSlot == null || !this.menu.getCarried().isEmpty()) {
            return;
        }
        if (this.minecraft.options.keySwapOffhand.matchesMouse(button)) {
            this.dispatchSlotClick(this.hoveredSlot, this.hoveredSlot.index, 40, ClickType.SWAP);
            return;
        }
        for (int i = 0; i < 9; i++) {
            if (this.minecraft.options.keyHotbarSlots[i].matchesMouse(button)) {
                this.dispatchSlotClick(this.hoveredSlot, this.hoveredSlot.index, i, ClickType.SWAP);
            }
        }
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        Slot slot = this.findHotbarSlotAt(mouseX, mouseY);
        ItemStack carried = this.menu.getCarried();
        if (this.dragging
                && slot != null
                && !carried.isEmpty()
                && (carried.getCount() > this.dragSlots.size() || this.dragMode == 2)
                && AbstractContainerMenu.canItemQuickReplace(slot, carried, true)
                && slot.mayPlace(carried)
                && this.menu.canDragTo(slot)) {
            this.dragSlots.add(slot);
            this.recomputeDragRemainder();
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        Slot slot = this.findHotbarSlotAt(mouseX, mouseY);
        int slotId = slot != null ? slot.index : -1;

        if (this.isDoubleClick && slot != null && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.menu.canTakeItemForPickAll(ItemStack.EMPTY, slot)) {
            this.dispatchSlotClick(slot, slotId, button, ClickType.PICKUP_ALL);
            this.isDoubleClick = false;
            this.lastClickMs = 0L;
        } else {
            if (this.dragging && this.dragButton != button) {
                this.dragging = false;
                this.dragSlots.clear();
                this.skipNextRelease = true;
                return true;
            }
            if (this.skipNextRelease) {
                this.skipNextRelease = false;
                return true;
            }
            if (this.dragging && !this.dragSlots.isEmpty()) {
                this.dispatchSlotClick(null, -999, AbstractContainerMenu.getQuickcraftMask(0, this.dragMode), ClickType.QUICK_CRAFT);
                for (Slot targetSlot : this.dragSlots) {
                    this.dispatchSlotClick(targetSlot, targetSlot.index, AbstractContainerMenu.getQuickcraftMask(1, this.dragMode), ClickType.QUICK_CRAFT);
                }
                this.dispatchSlotClick(null, -999, AbstractContainerMenu.getQuickcraftMask(2, this.dragMode), ClickType.QUICK_CRAFT);
            } else if (!this.menu.getCarried().isEmpty() && slotId != -1) {
                boolean isClone = this.minecraft != null && this.minecraft.options.keyPickItem.matchesMouse(button);
                this.dispatchSlotClick(slot, slotId, button, isClone ? ClickType.CLONE : ClickType.PICKUP);
            }
        }

        if (this.menu.getCarried().isEmpty()) {
            this.lastClickMs = 0L;
        }
        this.dragging = false;
        this.dragSlots.clear();
        return true;
    }

    protected void dispatchSlotClick(@Nullable Slot slot, int slotId, int mouseButton, ClickType clickType) {
        if (this.minecraft == null || this.minecraft.gameMode == null || this.minecraft.player == null) {
            return;
        }
        int id = slot != null ? slot.index : slotId;
        this.minecraft.gameMode.handleInventoryMouseClick(this.menu.containerId, id, mouseButton, clickType, this.minecraft.player);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (super.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (this.minecraft == null) {
            return false;
        }
        if (this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            this.onClose();
            return true;
        }
        this.handleHotbarKeySwap(keyCode, scanCode);
        if (this.hoveredSlot != null && this.hoveredSlot.hasItem() && this.minecraft.options.keyPickItem.matches(keyCode, scanCode)) {
            this.dispatchSlotClick(this.hoveredSlot, this.hoveredSlot.index, 0, ClickType.CLONE);
        }
        return true;
    }

    private void handleHotbarKeySwap(int keyCode, int scanCode) {
        if (this.minecraft == null || !this.menu.getCarried().isEmpty() || this.hoveredSlot == null) {
            return;
        }
        if (this.minecraft.options.keySwapOffhand.matches(keyCode, scanCode)) {
            this.dispatchSlotClick(this.hoveredSlot, this.hoveredSlot.index, 40, ClickType.SWAP);
            return;
        }
        for (int i = 0; i < 9; i++) {
            if (this.minecraft.options.keyHotbarSlots[i].matches(keyCode, scanCode)) {
                this.dispatchSlotClick(this.hoveredSlot, this.hoveredSlot.index, i, ClickType.SWAP);
                return;
            }
        }
    }

    @Override
    public void removed() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.menu.removed(this.minecraft.player);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public final void tick() {
        super.tick();
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        GameState game = ClientStateCache.getGameState();
        if (game != null && game.getFade() > 0) {
            this.minecraft.player.closeContainer();
            return;
        }
        if (!this.minecraft.player.isAlive() || this.minecraft.player.isRemoved()) {
            this.minecraft.player.closeContainer();
        }
    }

    @Override
    public @NotNull T getMenu() {
        return this.menu;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.closeContainer();
        }
        super.onClose();
    }
}
