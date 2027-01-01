package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.state.ModAttachments;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Vanilla inventory key and menu. Dragging commits a single server-validated swap on release. */
public final class PassengerScreen extends Screen implements MenuAccess<InventoryMenu> {
    private final LocalPlayer player;
    private final BagMotion motion = new BagMotion(Util.getMillis());
    private final PassengerView view = new PassengerView(motion);
    private int pressed = -1;
    private ItemStack source = ItemStack.EMPTY;
    private double startX, startY;
    private boolean dragging;

    public PassengerScreen(LocalPlayer player) {
        super(Component.translatable("boarding.luggage"));
        this.player = player;
    }

    public static void hotbar(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PassengerScreen || mc.screen instanceof PlayerInteractionScreen
                || mc.options.hideGui || mc.player == null) return;
        var inv = mc.player.getInventory();
        int start = (g.guiWidth() - 20 * PassengerInventory.SIZE) / 2;
        int y = g.guiHeight() - 22;
        for (int i = 0; i < PassengerInventory.SIZE; i++) {
            int x = start + i * 20;
            g.fill(x, y, x + 20, y + 21, 0x99000000);
            g.fill(x + 1, y + 19, x + 19, y + 21, inv.selected == i ? 0xffffffff : 0x40ffffff);
            ItemStack item = inv.getItem(i);
            g.renderItem(item, x + 2, y + 1);
            g.renderItemDecorations(mc.font, item, x + 2, y + 1);
        }
    }

    public static void zoom(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov() && Minecraft.getInstance().screen instanceof PassengerScreen screen) {
            long now = Util.getMillis();
            float t = screen.motion.enter(now, 0, 470) * screen.motion.fade(now, 320);
            event.setFOV(event.getFOV() * (1 - .025 * t));
        }
    }

    public int blurRadius() {
        return Math.round(motion.focus(Util.getMillis()) * Math.clamp(minecraft.getWindow().getWidth() * .0074f, 4, 12));
    }

    @Override public InventoryMenu getMenu() { return player.inventoryMenu; }
    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (!PassengerInventory.active(player) || !player.isAlive() || player.isRemoved()
                || player.level().getData(ModAttachments.GAME_STATE).getFade() > 0
                || ClientStateCache.isLocalPlayerDowned() || motion.finished(Util.getMillis())) {
            player.closeContainer();
        }
    }

    @Override public void removed() { view.release(); }

    @Override public void onClose() {
        motion.close(Util.getMillis());
        pressed = -1;
        dragging = false;
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        g.flush();
        renderBlurredBackground(partialTick);
        RenderSystem.enableDepthTest();
        var game = player.level().getData(ModAttachments.GAME_STATE);
        var train = player.level().getData(ModAttachments.TRAIN_STATE);
        var inventory = player.getInventory();
        view.render(g, mouseX, mouseY, now, inventory.items, inventory.selected, game.boarding(),
                train.landscapeDistance(partialTick), train.view() == null ? 0 : train.view().terminus(), train.getSpeed());
        if (dragging && !motion.closing()) g.renderItem(source, mouseX - 8, mouseY - 8);
    }

    private void swap(int a, int b) {
        if (a != b && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryMouseClick(getMenu().containerId, InventoryMenu.USE_ROW_SLOT_START + a,
                    b, ClickType.SWAP, player);
        }
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (motion.closing()) return true;
        if (minecraft.options.keyInventory.matchesMouse(button)) { onClose(); return true; }
        int slot = view.hit(x, y);
        if (slot < 0) return false;
        if (button == 0) {
            pressed = slot;
            startX = x;
            startY = y;
            source = player.getInventory().getItem(slot).copy();
        } else {
            for (int i = 0; i < PassengerInventory.SIZE; i++) {
                if (minecraft.options.keyHotbarSlots[i].matchesMouse(button)) swap(slot, i);
            }
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button != 0 || pressed < 0) return false;
        if (!source.isEmpty() && Math.hypot(x - startX, y - startY) > 2) dragging = true;
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0 || pressed < 0 || motion.closing()) return false;
        int target = view.hit(x, y);
        if (target >= 0 && ItemStack.matches(source, player.getInventory().getItem(pressed))) {
            if (dragging) swap(pressed, target);
            else if (target == pressed) {
                var inventory = player.getInventory();
                inventory.selected = inventory.selected == target && PassengerInventory.free(inventory) < 0
                        ? PassengerInventory.EMPTY_HAND : target;
            }
        }
        pressed = -1;
        dragging = false;
        source = ItemStack.EMPTY;
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (motion.closing()) return true;
        if (minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
        for (int i = 0; i < PassengerInventory.SIZE; i++) {
            if (minecraft.options.keyHotbarSlots[i].matches(key, scan)) {
                player.getInventory().selected = i;
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
