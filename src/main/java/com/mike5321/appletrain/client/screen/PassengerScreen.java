package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gui.StoryPanel;
import com.mike5321.appletrain.client.gui.WalletPanel;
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
import org.lwjgl.glfw.GLFW;

/**
 * Vanilla inventory key and menu with integrated top-level switching between
 * luggage ({@link #PAGE_LUGGAGE}), the Baiyu character card ({@link #PAGE_STORY}),
 * and the coin &amp; ledger page ({@link #PAGE_WALLET}).
 * Dragging commits a single server-validated swap on release.
 */
public final class PassengerScreen extends Screen implements MenuAccess<InventoryMenu> {
    public static final int PAGE_LUGGAGE = 0;
    public static final int PAGE_STORY = 1;
    public static final int PAGE_WALLET = 2;
    private static final int PAGE_COUNT = 3;

    private final LocalPlayer player;
    private final BagMotion motion = new BagMotion(Util.getMillis());
    private final PassengerView view = new PassengerView(motion);
    private final StoryPanel storyPanel;
    private final WalletPanel walletPanel = new WalletPanel();
    private int page;
    private boolean storyInitialized;
    private boolean trackedHasBill;
    private boolean trackedBillGift;
    private int pressed = -1;
    private ItemStack source = ItemStack.EMPTY;
    private double startX, startY;
    private boolean dragging;

    public PassengerScreen(LocalPlayer player) {
        this(player, PAGE_LUGGAGE, new StoryPanel(), false);
    }

    public static PassengerScreen openWallet(LocalPlayer player) {
        return new PassengerScreen(player, PAGE_WALLET, new StoryPanel(), false);
    }

    public static PassengerScreen openStory(LocalPlayer player) {
        if (hasActiveBill()) {
            return openWallet(player);
        }
        return new PassengerScreen(player, PAGE_STORY, new StoryPanel(), true);
    }

    public static PassengerScreen openStory(LocalPlayer player, boolean purse) {
        if (purse || hasActiveBill()) {
            return openWallet(player);
        }
        return new PassengerScreen(player, PAGE_STORY, new StoryPanel(false), true);
    }

    private static boolean hasActiveBill() {
        var card = ClientStateCache.story;
        return card != null && !card.getBoolean("finished") && card.getCompound("wallet").contains("bill");
    }

    private PassengerScreen(LocalPlayer player, int initialPage, StoryPanel storyPanel, boolean storyInitialized) {
        super(Component.translatable("boarding.luggage"));
        this.player = player;
        this.page = initialPage;
        this.storyPanel = storyPanel;
        this.storyPanel.setOpenWalletCallback(() -> switchPage(PAGE_WALLET));
        this.storyInitialized = storyInitialized;
        var wallet = ClientStateCache.story.getCompound("wallet");
        this.trackedHasBill = wallet.contains("bill");
        this.trackedBillGift = wallet.getBoolean("gift");
        if (initialPage != PAGE_LUGGAGE) {
            motion.switchPage(Util.getMillis(), initialPage);
        }
    }

    public static void hotbar(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PassengerScreen || mc.screen instanceof PlayerInteractionScreen
                || mc.screen instanceof PlayerTradeScreen || mc.screen instanceof PlayerCommissionScreen
                || mc.screen instanceof PlayerViewScreen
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

    public static int[] storyBounds(int guiWidth, int guiHeight) {
        return PassengerView.storyBounds(guiWidth, guiHeight);
    }

    @Override
    protected void init() {
        storyPanel.clearWidgetsState();
        walletPanel.clearWidgetsState();
        if (page == PAGE_STORY) {
            int[] bounds = PassengerView.storyBounds(width, height);
            storyPanel.init(minecraft, font, bounds[0], bounds[1], bounds[2], bounds[3],
                    this::addRenderableWidget, this::rebuildWidgets, this::onClose, true);
        } else if (page == PAGE_WALLET) {
            int[] bounds = PassengerView.storyBounds(width, height);
            walletPanel.init(minecraft, font, bounds[0], bounds[1], bounds[2], bounds[3],
                    this::addRenderableWidget, this::rebuildWidgets);
        }
    }

    private void switchPage(int next) {
        if (next == page || motion.closing()) return;
        page = next;
        pressed = -1;
        dragging = false;
        source = ItemStack.EMPTY;
        motion.switchPage(Util.getMillis(), page);
        if (page == PAGE_STORY && !storyInitialized) {
            storyPanel.selectDefaultTab(false, false);
            storyInitialized = true;
        }
        rebuildWidgets();
    }

    @Override public InventoryMenu getMenu() { return player.inventoryMenu; }
    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (!PassengerInventory.active(player) || !player.isAlive() || player.isRemoved()
                || player.level().getData(ModAttachments.GAME_STATE).getFade() > 0
                || ClientStateCache.isLocalPlayerDowned() || motion.finished(Util.getMillis())) {
            player.closeContainer();
            return;
        }
        if (motion.closing()) return;

        var card = ClientStateCache.story;
        var wallet = card.getCompound("wallet");
        boolean hasBill = wallet.contains("bill");
        boolean billGift = wallet.getBoolean("gift");

        if (page == PAGE_STORY) {
            storyPanel.tick(null);
        } else if (page == PAGE_WALLET) {
            if (trackedHasBill && !hasBill && !trackedBillGift && !card.getBoolean("finished") && card.contains("case")) {
                storyPanel.selectActionTab();
                storyInitialized = true;
                trackedHasBill = false;
                trackedBillGift = false;
                switchPage(PAGE_STORY);
                return;
            }
            walletPanel.tick();
        }
        trackedHasBill = hasBill;
        trackedBillGift = billGift;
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
        view.render(g, mouseX, mouseY, now, page, inventory.items, inventory.selected, game.boarding(),
                train.landscapeDistance(partialTick), train.view() == null ? 0 : train.view().terminus(), train.getSpeed());
        if (page == PAGE_LUGGAGE) {
            if (dragging && !motion.closing()) g.renderItem(source, mouseX - 8, mouseY - 8);
        } else {
            float panelAlpha = motion.enter(now, 40, 320) * motion.pageEnter(now) * motion.fade(now, 180);
            if (page == PAGE_STORY) {
                storyPanel.render(g, panelAlpha);
            } else {
                walletPanel.render(g, panelAlpha);
            }
            if (panelAlpha > .05f) {
                for (var widget : renderables) {
                    widget.render(g, mouseX, mouseY, partialTick);
                }
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    private void swap(int a, int b) {
        if (a != b && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryMouseClick(getMenu().containerId, InventoryMenu.USE_ROW_SLOT_START + a,
                    b, ClickType.SWAP, player);
        }
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (motion.closing()) return true;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int nav = view.hitNav(x, y);
            if (nav >= 0) {
                switchPage(nav);
                return true;
            }
        }
        if (minecraft.options.keyInventory.matchesMouse(button)) { onClose(); return true; }
        if (ClientStateCache.STORY_KEY.matchesMouse(button)) {
            if (page == PAGE_LUGGAGE) switchPage(hasActiveBill() ? PAGE_WALLET : PAGE_STORY);
            else onClose();
            return true;
        }
        if (page != PAGE_LUGGAGE) {
            return super.mouseClicked(x, y, button);
        }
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
        if (page != PAGE_LUGGAGE) return super.mouseDragged(x, y, button, dx, dy);
        if (button != 0 || pressed < 0) return false;
        if (!source.isEmpty() && Math.hypot(x - startX, y - startY) > 2) dragging = true;
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (page != PAGE_LUGGAGE) return super.mouseReleased(x, y, button);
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
        boolean typing = (page == PAGE_STORY && storyPanel.isTyping())
                || (page == PAGE_WALLET && walletPanel.isTyping());
        if (typing && key != GLFW.GLFW_KEY_ESCAPE) {
            if (page == PAGE_WALLET && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
                if (walletPanel.submitCustomTransfer()) return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
        if (ClientStateCache.STORY_KEY.matches(key, scan)) {
            if (page == PAGE_LUGGAGE) switchPage(hasActiveBill() ? PAGE_WALLET : PAGE_STORY);
            else onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            switchPage((page + (hasShiftDown() ? PAGE_COUNT - 1 : 1)) % PAGE_COUNT);
            return true;
        }
        if (page == PAGE_LUGGAGE) {
            for (int i = 0; i < PassengerInventory.SIZE; i++) {
                if (minecraft.options.keyHotbarSlots[i].matches(key, scan)) {
                    player.getInventory().selected = i;
                    return true;
                }
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
