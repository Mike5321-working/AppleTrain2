package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gift.ClientGiftState;
import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.gui.StoryPanel;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.view.ClientViewState;
import com.mike5321.appletrain.game.gift.PlayerGiftService;
import com.mike5321.appletrain.network.GiftActionC2SPayload;
import com.mike5321.appletrain.network.GiftOfferView;
import com.mike5321.appletrain.network.PresentationView;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class PlayerInteractionScreen extends Screen implements ClientViewState.Listener {
    private static final String PREFIX = "appletrain.gui.interaction.";
    private static final Component HEADER_TITLE = Component.translatable(PREFIX + "header");
    private static final Component GIFT_HEADER = Component.translatable(PREFIX + "gift");
    private static final Component DETAIL_HEADER = Component.translatable(PREFIX + "detail_header");
    private static final Component CONTROLS_HINT = Component.translatable(PREFIX + "controls");
    private static final Component SUB_CONTROLS_HINT = Component.translatable(PREFIX + "controls.sub");
    private static final Component HIDDEN_TITLE = Component.translatable(PREFIX + "title", "???");
    private static final int ROOT_VISIBLE = 5;
    private static final int SUB_VISIBLE = 5;

    private enum Page {
        ROOT,
        GIFT
    }

    private enum RootSlot {
        GIFT,
        TRADE,
        TRANSFER,
        COMMISSION,
        VIEW
    }

    record MenuEntry(
            String id,
            Component label,
            @Nullable String tag,
            Component detailTag,
            Component description,
            @Nullable ItemStack icon,
            boolean accent,
            boolean enabled,
            Runnable onSelect
    ) {}

    private final Player target;
    private final boolean fromHold;
    private final InteractionMotion motion;
    private final PlayerInteractionView view;
    private Page page = Page.ROOT;
    private List<MenuEntry> entries = List.of();
    private int scrollOffset;
    private int lastMouseX = Integer.MIN_VALUE;
    private int lastMouseY = Integer.MIN_VALUE;
    private CompoundTag trackedStory = ClientStateCache.story;
    private long trackedGiftRevision = -1;
    private long trackedViewRevision = -1;
    private boolean trackedLit;
    private int trackedInventoryHash;
    private long trackedSecond = -1;

    public PlayerInteractionScreen(Player target) {
        this(target, false);
    }

    public PlayerInteractionScreen(Player target, boolean fromHold) {
        super(Component.translatable(PREFIX + "title", target.getDisplayName()));
        this.target = target;
        this.fromHold = fromHold;
        this.motion = new InteractionMotion(Util.getMillis(), initialSelection(target));
        this.view = new PlayerInteractionView(motion);
        rebuildEntries(false);
    }

    private static int initialSelection(Player target) {
        String targetUuid = target.getStringUUID();
        CompoundTag card = ClientStateCache.story;
        if (card != null && !card.getBoolean("finished") && card.contains("wallet")) {
            CompoundTag wallet = card.getCompound("wallet");
            if (wallet.contains("bill") && targetUuid.equals(wallet.getString("partnerUuid"))) {
                if (wallet.getBoolean("gift")) return RootSlot.TRANSFER.ordinal();
                if (wallet.getBoolean("pureGift")) return RootSlot.GIFT.ordinal();
                return RootSlot.TRADE.ordinal();
            }
            if (ClientGiftState.incomingFrom(target.getUUID()) != null) {
                return RootSlot.GIFT.ordinal();
            }
            if (ClientViewState.incomingFrom(target.getUUID()) != null) {
                return RootSlot.VIEW.ordinal();
            }
            if (PlayerCommissionScreen.hasUrgentForTarget(card, targetUuid)) {
                return RootSlot.COMMISSION.ordinal();
            }
            if (countTradesFor(wallet, "trades", targetUuid) > 0) {
                return RootSlot.TRADE.ordinal();
            }
            return RootSlot.GIFT.ordinal();
        }
        if (ClientGiftState.incomingFrom(target.getUUID()) != null) {
            return RootSlot.GIFT.ordinal();
        }
        if (ClientViewState.incomingFrom(target.getUUID()) != null) {
            return RootSlot.VIEW.ordinal();
        }
        return RootSlot.GIFT.ordinal();
    }

    static int countTradesFor(CompoundTag wallet, String listKey, String targetUuid) {
        if (!wallet.contains(listKey, Tag.TAG_LIST)) return 0;
        int count = 0;
        for (Tag t : wallet.getList(listKey, Tag.TAG_COMPOUND)) {
            if (targetUuid.equals(((CompoundTag) t).getString("peerUuid"))) {
                count++;
            }
        }
        return count;
    }

    public static boolean canInteract(Minecraft client, Player target) {
        Player player = client.player;
        PlayerDownedState local = ClientStateCache.getLocalDowned();
        if (local == null || local.isIncapacitated() || local.isRescuingSomeone() || local.isDraggingSomeone()) {
            return false;
        }
        GameState game = ClientStateCache.getGameState();
        return player != null && player != target && player.isAlive() && !player.isSpectator() && !player.isSleeping()
                && client.level == target.level() && target.isAlive() && !target.isSpectator()
                && !target.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()
                && !target.isInvisibleTo(player) && player.canInteractWithEntity(target, 0) && player.hasLineOfSight(target)
                && (game == null || game.getFade() <= 0);
    }

    public static void zoom(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov() && Minecraft.getInstance().screen instanceof PlayerInteractionScreen screen) {
            long now = Util.getMillis();
            float t = screen.motion.enter(now, 0, 420) * screen.motion.fade(now, 260);
            event.setFOV(event.getFOV() * (1 - .018 * t));
        }
    }

    public static void renderHoldPreview(GuiGraphics graphics, Player target, float progress) {
        Player viewer = ClientStateCache.getLocalPlayer();
        Component targetLabel = viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? Component.translatable(PREFIX + "title", target.getDisplayName())
                : HIDDEN_TITLE;
        Component holdHint = Component.translatable(PREFIX + "hold_hint",
                ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage());
        PlayerInteractionView.renderHoldPreview(graphics, HEADER_TITLE, targetLabel, holdHint, progress);
    }

    public void onGiftStateUpdated(String feedback) {
        rebuildEntries(true);
        if (feedback != null && !feedback.isBlank()) {
            motion.showFeedback(Util.getMillis(), Component.literal(feedback));
        }
    }

    @Override
    public void onViewStateUpdated(String feedback) {
        rebuildEntries(true);
        if (feedback != null && !feedback.isBlank()) {
            motion.showFeedback(Util.getMillis(), Component.literal(feedback));
        }
    }

    public int blurRadius() {
        if (minecraft == null) {
            return 0;
        }
        float focus = motion.focus(Util.getMillis());
        return Math.round(focus * Math.clamp(minecraft.getWindow().getWidth() * .0058f, 3, 9));
    }

    @Override
    public @NotNull Component getTitle() {
        Player viewer = ClientStateCache.getLocalPlayer();
        return viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? super.getTitle() : HIDDEN_TITLE;
    }

    static @Nullable String resolveBadge(Player target) {
        Player viewer = ClientStateCache.getLocalPlayer();
        GameState game = ClientStateCache.getGameState();
        if (viewer == null || !RoleNameRenderer.hasEnoughLight(viewer) || game == null || !game.isRunning()
                || ClientStateCache.story.getBoolean("finished")) {
            return null;
        }
        String badge = ClientStateCache.story.getCompound("badges").getString(target.getStringUUID());
        return badge.isBlank() ? null : badge;
    }

    @Override
    public void tick() {
        if (minecraft == null) {
            return;
        }
        long now = Util.getMillis();
        if (motion.finished(now)) {
            minecraft.setScreen(null);
            return;
        }
        GameState game = ClientStateCache.getGameState();
        Player player = minecraft.player;
        if ((game != null && game.getFade() > 0) || player == null || !player.isAlive()
                || ClientStateCache.isLocalPlayerDowned()) {
            minecraft.setScreen(null);
            return;
        }
        if (!canInteract(minecraft, target)) {
            motion.close(now);
            return;
        }
        long second = minecraft.level != null ? minecraft.level.getGameTime() / 20L : -1L;
        int invHash = computeInventoryHash(player);
        boolean litNow = RoleNameRenderer.hasEnoughLight(player);
        boolean stateChanged = trackedStory != ClientStateCache.story
                || trackedGiftRevision != ClientGiftState.revision()
                || trackedViewRevision != ClientViewState.revision()
                || trackedLit != litNow
                || trackedInventoryHash != invHash
                || (hasActiveTimer() && trackedSecond != second);
        if (stateChanged) {
            trackedSecond = second;
            rebuildEntries(true);
        }
    }

    @Override
    public void removed() {
        view.release();
    }

    @Override
    public void onClose() {
        if (page != Page.ROOT) {
            switchPage(Page.ROOT, RootSlot.GIFT.ordinal());
            return;
        }
        motion.close(Util.getMillis());
    }

    private void closeImmediately() {
        motion.close(Util.getMillis());
    }

    private void switchPage(Page next, int initialSelection) {
        if (motion.closing()) {
            return;
        }
        page = next;
        scrollOffset = 0;
        rebuildEntries(false);
        int clamped = entries.isEmpty() ? 0 : Mth.clamp(initialSelection, 0, entries.size() - 1);
        motion.switchPage(Util.getMillis(), clamped);
        ensureSelectionVisible();
    }

    private void activateSelected() {
        if (minecraft == null || motion.closing() || entries.isEmpty()) {
            return;
        }
        if (!canInteract(minecraft, target)) {
            closeImmediately();
            return;
        }
        MenuEntry entry = entries.get(Mth.clamp(motion.selected, 0, entries.size() - 1));
        entry.onSelect().run();
    }

    private void moveSelection(int delta) {
        if (entries.isEmpty()) {
            return;
        }
        int next = Math.floorMod(motion.selected + delta, entries.size());
        motion.select(Util.getMillis(), next);
        ensureSelectionVisible();
    }

    private int maxVisible() {
        return page == Page.ROOT ? ROOT_VISIBLE : SUB_VISIBLE;
    }

    private void ensureSelectionVisible() {
        int visible = maxVisible();
        if (entries.size() <= visible) {
            scrollOffset = 0;
            return;
        }
        if (motion.selected < scrollOffset) {
            scrollOffset = motion.selected;
        } else if (motion.selected >= scrollOffset + visible) {
            scrollOffset = motion.selected - visible + 1;
        }
        scrollOffset = Mth.clamp(scrollOffset, 0, Math.max(0, entries.size() - visible));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (motion.closing()) {
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            onClose();
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int index = view.hit(mouseX, mouseY, entries.size());
            if (index >= 0) {
                motion.select(Util.getMillis(), index);
                ensureSelectionVisible();
                activateSelected();
                return true;
            }
            if (!view.inPanel(mouseX, mouseY)) {
                closeImmediately();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (motion.closing()) {
            return true;
        }
        if (scrollY > 0) {
            moveSelection(-1);
            return true;
        }
        if (scrollY < 0) {
            moveSelection(1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (motion.closing()) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_W) {
            moveSelection(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_S) {
            moveSelection(1);
            return true;
        }
        if (page != Page.ROOT && (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_A
                || keyCode == GLFW.GLFW_KEY_BACKSPACE)) {
            switchPage(Page.ROOT, RootSlot.GIFT.ordinal());
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE) {
            activateSelected();
            return true;
        }
        int shortcut = shortcutIndex(keyCode);
        if (shortcut >= 0) {
            int targetIndex = page == Page.ROOT ? shortcut : scrollOffset + shortcut;
            if (targetIndex < entries.size()) {
                motion.select(Util.getMillis(), targetIndex);
                ensureSelectionVisible();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int shortcutIndex(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9) {
            return keyCode - GLFW.GLFW_KEY_1;
        }
        if (keyCode >= GLFW.GLFW_KEY_KP_1 && keyCode <= GLFW.GLFW_KEY_KP_9) {
            return keyCode - GLFW.GLFW_KEY_KP_1;
        }
        return -1;
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        if (mouseX != lastMouseX || mouseY != lastMouseY) {
            if (lastMouseX != Integer.MIN_VALUE) {
                int hovered = view.hit(mouseX, mouseY, entries.size());
                if (hovered >= 0) {
                    motion.select(now, hovered);
                }
            }
            lastMouseX = mouseX;
            lastMouseY = mouseY;
        }
        graphics.flush();
        renderBlurredBackground(partialTick);
        RenderSystem.enableDepthTest();
        Component header = page == Page.GIFT ? GIFT_HEADER : HEADER_TITLE;
        Component controls = page == Page.GIFT ? SUB_CONTROLS_HINT : CONTROLS_HINT;
        view.render(graphics, now, fromHold, page != Page.ROOT, header, getTitle(), resolveBadge(target),
                entries, scrollOffset, maxVisible(), DETAIL_HEADER, controls);
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- Dynamic menu construction ----

    private void rebuildEntries(boolean preserveSelection) {
        String previousId = preserveSelection && motion.selected >= 0 && motion.selected < entries.size()
                ? entries.get(motion.selected).id()
                : null;
        Player local = ClientStateCache.getLocalPlayer();
        trackedStory = ClientStateCache.story;
        trackedGiftRevision = ClientGiftState.revision();
        trackedViewRevision = ClientViewState.revision();
        trackedLit = local != null && RoleNameRenderer.hasEnoughLight(local);
        trackedInventoryHash = local != null ? computeInventoryHash(local) : 0;

        entries = page == Page.GIFT ? buildGiftEntries(local) : buildRootEntries(local);

        if (previousId != null) {
            int match = -1;
            for (int i = 0; i < entries.size(); i++) {
                if (Objects.equals(entries.get(i).id(), previousId)) {
                    match = i;
                    break;
                }
            }
            if (match >= 0) {
                if (match != motion.selected) {
                    motion.snapSelection(match);
                }
            } else {
                motion.clampSelection(entries.size());
            }
        } else {
            motion.clampSelection(entries.size());
        }
        ensureSelectionVisible();
    }

    private List<MenuEntry> buildRootEntries(@Nullable Player local) {
        List<MenuEntry> list = new ArrayList<>(5);
        String targetUuid = target.getStringUUID();
        CompoundTag card = trackedStory;
        boolean hasActiveWallet = card != null && !card.getBoolean("finished") && card.contains("wallet");
        CompoundTag wallet = hasActiveWallet ? card.getCompound("wallet") : new CompoundTag();

        String giftTag = resolveRootGiftTag();
        String tradeTag = null;
        String transferTag = null;
        if (hasActiveWallet) {
            if (wallet.contains("bill") && targetUuid.equals(wallet.getString("partnerUuid"))) {
                String tag = wallet.getBoolean("received") ? "待签" : wallet.getBoolean("waiting") ? "待对方" : "待确认";
                if (wallet.getBoolean("gift")) {
                    transferTag = tag;
                } else if (!wallet.getBoolean("pureGift")) {
                    tradeTag = tag;
                }
            } else {
                int unlocked = countTradesFor(wallet, "trades", targetUuid);
                if (unlocked > 0) {
                    tradeTag = "可办 " + unlocked;
                } else if (countTradesFor(wallet, "lockedTrades", targetUuid) > 0) {
                    tradeTag = "待条件";
                }
            }
        }
        String commissionTag = hasActiveWallet ? PlayerCommissionScreen.resolveInteractionBadge(card, targetUuid) : null;

        list.add(new MenuEntry(
                "root.gift",
                Component.translatable(PREFIX + "gift"),
                giftTag,
                Component.translatable(PREFIX + "gift"),
                resolveRootGiftDescription(local),
                null,
                giftTag != null,
                true,
                () -> switchPage(Page.GIFT, 0)
        ));
        list.add(new MenuEntry(
                "root.trade",
                Component.translatable(PREFIX + "trade"),
                tradeTag,
                Component.translatable(PREFIX + "trade"),
                Component.translatable(PREFIX + "trade.desc"),
                null,
                tradeTag != null,
                true,
                () -> openTradeScreen(PlayerTradeScreen.Mode.TRADE)
        ));
        list.add(new MenuEntry(
                "root.transfer",
                Component.translatable(PREFIX + "transfer"),
                transferTag,
                Component.translatable(PREFIX + "transfer"),
                Component.translatable(PREFIX + "transfer.desc"),
                null,
                transferTag != null,
                true,
                () -> openTradeScreen(PlayerTradeScreen.Mode.TRANSFER)
        ));
        list.add(new MenuEntry(
                "root.commission",
                Component.translatable(PREFIX + "commission"),
                commissionTag,
                Component.translatable(PREFIX + "commission"),
                Component.translatable(PREFIX + "commission.desc"),
                null,
                commissionTag != null,
                true,
                this::openCommissionScreen
        ));
        Component viewLabel = Component.translatable(PREFIX + "view");
        String viewTag = resolveRootViewTag(card, targetUuid);
        list.add(new MenuEntry(
                "root.view",
                viewLabel,
                viewTag,
                viewLabel,
                resolveRootViewDescription(local, card, targetUuid),
                null,
                viewTag != null,
                true,
                this::openViewScreen
        ));
        return list;
    }

    private void openViewScreen() {
        if (minecraft == null || motion.closing()) return;
        minecraft.setScreen(new PlayerViewScreen(target));
    }

    private @Nullable String resolveRootViewTag(@Nullable CompoundTag card, String targetUuid) {
        if (ClientViewState.incomingFrom(target.getUUID()) != null) {
            return "正出示";
        }
        if (ClientViewState.outgoingTo(target.getUUID()) != null) {
            return "展示中";
        }
        if (PlayerViewScreen.hasProofForTarget(card, targetUuid)) {
            return "可核验";
        }
        return null;
    }

    private Component resolveRootViewDescription(@Nullable Player local, @Nullable CompoundTag card, String targetUuid) {
        boolean lit = local != null && RoleNameRenderer.hasEnoughLight(local);
        PresentationView incoming = ClientViewState.incomingFrom(target.getUUID());
        if (incoming != null) {
            if (!lit) {
                return Component.literal("对方正在向你出示物件，但当前光线昏暗。移步亮处后进入即可阅览全文。");
            }
            return Component.literal("对方正向你当面出示「" + incoming.title() + "」（" + incoming.categoryTag()
                    + "）。进入即可检视内容或回示证明物。");
        }
        PresentationView outgoing = ClientViewState.outgoingTo(target.getUUID());
        if (outgoing != null) {
            return Component.literal("正在向对方当面展示「" + outgoing.title()
                    + "」（离开 5 格或遮挡视线立即收回）。进入可收回、切换展示或检视对方。");
        }
        if (!lit) {
            return Component.literal("当前周围光线昏暗，对方名牌、手持物与外显神态将被遮蔽；仍可进入向对方出示名片、信件、便条或证明物。");
        }
        int presentable = PlayerViewScreen.countPresentableItems(local, card);
        if (PlayerViewScreen.hasProofForTarget(card, targetUuid)) {
            return Component.literal("你持有可在场核验的剧情证明物，可面对面出示（不交出所有权），并检视对方公开名牌、手持物与生理状态。");
        }
        if (presentable > 1) {
            return Component.literal("检视对方公开职业名牌、手持物与外显生理状态，或从 " + presentable
                    + " 项名片、信笺与剧情物件中选一项当面出示。");
        }
        return Component.translatable(PREFIX + "view.desc");
    }

    private void openTradeScreen(PlayerTradeScreen.Mode mode) {
        if (minecraft == null || motion.closing()) return;
        long now = Util.getMillis();
        CompoundTag card = ClientStateCache.story;
        if (card == null || !card.contains("wallet")) {
            motion.showFeedback(now, Component.translatable(PREFIX + "no_ledger"));
            return;
        }
        if (card.getBoolean("finished")) {
            motion.showFeedback(now, Component.translatable(PREFIX + "finished"));
            return;
        }
        minecraft.setScreen(new PlayerTradeScreen(target, mode));
    }

    private void openCommissionScreen() {
        if (minecraft == null || motion.closing()) return;
        long now = Util.getMillis();
        CompoundTag card = ClientStateCache.story;
        if (card == null || !card.contains("wallet")) {
            motion.showFeedback(now, Component.translatable(PREFIX + "no_ledger"));
            return;
        }
        if (card.getBoolean("finished")) {
            motion.showFeedback(now, Component.translatable(PREFIX + "finished"));
            return;
        }
        minecraft.setScreen(new PlayerCommissionScreen(target));
    }

    private @Nullable String resolveRootGiftTag() {
        CompoundTag bill = activePureGiftBillForTarget();
        if (bill != null) {
            if (bill.getBoolean("received")) return "待签";
            return bill.getBoolean("waiting") ? "等候" : "待发";
        }
        if (ClientGiftState.incomingFrom(target.getUUID()) != null) {
            return "待收";
        }
        if (ClientGiftState.outgoingTo(target.getUUID()) != null) {
            return "等候";
        }
        if (!availableStoryGiftsForTarget().isEmpty()) {
            return "剧情";
        }
        return null;
    }

    private Component resolveRootGiftDescription(@Nullable Player local) {
        CompoundTag bill = activePureGiftBillForTarget();
        if (bill != null) {
            String title = bill.getString("billTitle");
            String itemName = bill.getString("itemName");
            int count = Math.max(bill.getInt("itemIn"), bill.getInt("itemOut"));
            long secs = StoryPanel.leftSeconds(bill.getLong("expires"));
            if (bill.getBoolean("received")) {
                return Component.literal("对方发来剧情交物「" + title + "」（" + itemName + "×" + count
                        + "），剩余 " + secs + " 秒。进入即可面对面签收或婉拒。");
            }
            return Component.literal("已向对方发起「" + title + "」（剩余 " + secs + " 秒）。进入可查看进度或撤回。");
        }
        GiftOfferView incomingItem = ClientGiftState.incomingFrom(target.getUUID());
        if (incomingItem != null) {
            String itemName = incomingItem.item().getHoverName().getString();
            long secs = ClientGiftState.leftSeconds(incomingItem.expiresAt());
            return Component.literal("对方想将随身物品「" + itemName + "」交给你（剩余 " + secs + " 秒）。进入即可收下或婉拒。");
        }
        GiftOfferView outgoingItem = ClientGiftState.outgoingTo(target.getUUID());
        if (outgoingItem != null) {
            String itemName = outgoingItem.item().getHoverName().getString();
            long secs = ClientGiftState.leftSeconds(outgoingItem.expiresAt());
            return Component.literal("已向对方发出随身物品「" + itemName + "」（剩余 " + secs + " 秒），等候对方确认收下。");
        }
        int storyCount = availableStoryGiftsForTarget().size();
        int bagCount = local != null ? collectGiftableSlots(local).size() : 0;
        if (storyCount > 0 && bagCount > 0) {
            return Component.literal("有 " + storyCount + " 项剧情交物与 " + bagCount + " 件随身物品可面对面交付给对方。");
        }
        if (storyCount > 0) {
            return Component.literal("有 " + storyCount + " 项白榆剧情交物（无偿交物 / 借戴 / 归还）可面对面办理。");
        }
        if (bagCount > 0) {
            return Component.literal("可将随身行囊中的 " + bagCount + " 件物品面对面交予对方，需对方确认收下。");
        }
        return Component.translatable(PREFIX + "gift.desc");
    }

    private List<MenuEntry> buildGiftEntries(@Nullable Player local) {
        List<MenuEntry> list = new ArrayList<>();
        UUID targetUuid = target.getUUID();

        // 1. Active Baiyu pure-item story gift bill with this target.
        CompoundTag bill = activePureGiftBillForTarget();
        if (bill != null) {
            String token = bill.getString("bill");
            String title = bill.getString("billTitle");
            String itemName = bill.getString("itemName");
            int itemModel = bill.getInt("itemModel");
            int outCount = bill.getInt("itemOut");
            int inCount = bill.getInt("itemIn");
            String kind = bill.getString("giftKind");
            boolean received = bill.getBoolean("received");
            boolean waiting = bill.getBoolean("waiting");
            long secs = StoryPanel.leftSeconds(bill.getLong("expires"));
            ItemStack propIcon = storyPropIcon(itemModel);

            String directionLine = outCount > 0
                    ? "你将交出「" + itemName + "」×" + outCount + " → 对方"
                    : "你将收入「" + itemName + "」×" + inCount + " ← 对方";

            if (received) {
                String verb = confirmVerb(kind, outCount > 0);
                list.add(new MenuEntry(
                        "story.bill.confirm." + token,
                        Component.literal(verb + " · " + title),
                        "待签",
                        Component.literal("剧情 · 待签"),
                        Component.literal(directionLine + "。无偿交物，双方无需付款 · 剩余 " + secs + " 秒。"),
                        propIcon,
                        true,
                        true,
                        () -> sendGiftAction(GiftActionC2SPayload.STORY_CONFIRM, targetUuid, 0, token)
                ));
                list.add(new MenuEntry(
                        "story.bill.cancel." + token,
                        Component.literal("婉拒 · " + title),
                        "取消",
                        Component.literal("剧情 · 婉拒"),
                        Component.literal("婉拒本次剧情交物，双方道具与进度保持不变。"),
                        null,
                        false,
                        true,
                        () -> sendGiftAction(GiftActionC2SPayload.STORY_CANCEL, targetUuid, 0, token)
                ));
            } else if (!waiting) {
                list.add(new MenuEntry(
                        "story.bill.send." + token,
                        Component.literal("送交确认 · " + title),
                        "待发",
                        Component.literal("剧情 · 待发"),
                        Component.literal(directionLine + "。送交对方签收后生效，双方无需付款 · 剩余 " + secs + " 秒。"),
                        propIcon,
                        true,
                        true,
                        () -> sendGiftAction(GiftActionC2SPayload.STORY_CONFIRM, targetUuid, 0, token)
                ));
                list.add(new MenuEntry(
                        "story.bill.cancel." + token,
                        Component.literal("取消交物 · " + title),
                        "取消",
                        Component.literal("剧情 · 取消"),
                        Component.literal("取消这份尚未发出的交物单据，不推进剧情。"),
                        null,
                        false,
                        true,
                        () -> sendGiftAction(GiftActionC2SPayload.STORY_CANCEL, targetUuid, 0, token)
                ));
            } else {
                list.add(new MenuEntry(
                        "story.bill.wait." + token,
                        Component.literal("等候签收 · " + title),
                        secs + "s",
                        Component.literal("剧情 · 等候"),
                        Component.literal(directionLine + "。请留在五格内，等对方长按 [F] 或按 [G] 签收（剩余 " + secs + " 秒）。"),
                        propIcon,
                        true,
                        false,
                        () -> motion.showFeedback(Util.getMillis(), Component.literal("已送交对方，请等待对方签收，或选择下方撤回。"))
                ));
                list.add(new MenuEntry(
                        "story.bill.withdraw." + token,
                        Component.literal("撤回交物 · " + title),
                        "撤回",
                        Component.literal("剧情 · 撤回"),
                        Component.literal("撤回本次剧情交物请求，双方道具与进度保持不变。"),
                        null,
                        false,
                        true,
                        () -> sendGiftAction(GiftActionC2SPayload.STORY_CANCEL, targetUuid, 0, token)
                ));
            }
        }

        // 2. Active physical non-story item gift offer with this target.
        GiftOfferView incomingItem = ClientGiftState.incomingFrom(targetUuid);
        if (incomingItem != null) {
            String itemName = incomingItem.item().getHoverName().getString();
            long secs = ClientGiftState.leftSeconds(incomingItem.expiresAt());
            boolean gunBlocked = local != null && PlayerGiftService.violatesGunLimit(local, incomingItem.item());
            boolean bagFull = local != null && !PlayerGiftService.hasSpaceFor(local, incomingItem.item());
            StringBuilder desc = new StringBuilder();
            desc.append("来自 ").append(incomingItem.otherName()).append(" · 收入「").append(itemName)
                    .append("」×1 · 剩余 ").append(secs).append(" 秒。");
            if (gunBlocked) {
                desc.append("你已持有枪械，无法再接收。");
            } else if (bagFull) {
                desc.append("随身行囊已满，请先腾出一格。");
            }
            list.add(new MenuEntry(
                    "item.accept." + incomingItem.id(),
                    Component.literal("收下 · " + itemName),
                    "待收",
                    Component.literal("随身 · 待收"),
                    Component.literal(desc.toString()),
                    incomingItem.item(),
                    true,
                    !gunBlocked && !bagFull,
                    () -> sendGiftAction(GiftActionC2SPayload.ACCEPT_ITEM, targetUuid, 0, incomingItem.id().toString())
            ));
            list.add(new MenuEntry(
                    "item.decline." + incomingItem.id(),
                    Component.literal("婉拒 · " + itemName),
                    "取消",
                    Component.literal("随身 · 婉拒"),
                    Component.literal("婉拒这件随身物品，物品仍保留在对方行囊中。"),
                    null,
                    false,
                    true,
                    () -> sendGiftAction(GiftActionC2SPayload.CANCEL_ITEM, targetUuid, 0, incomingItem.id().toString())
            ));
        }

        GiftOfferView outgoingItem = ClientGiftState.outgoingTo(targetUuid);
        if (outgoingItem != null) {
            String itemName = outgoingItem.item().getHoverName().getString();
            long secs = ClientGiftState.leftSeconds(outgoingItem.expiresAt());
            list.add(new MenuEntry(
                    "item.wait." + outgoingItem.id(),
                    Component.literal("等候收下 · " + itemName),
                    secs + "s",
                    Component.literal("随身 · 等候"),
                    Component.literal("已向对方发出「" + itemName + "」（剩余 " + secs + " 秒）。等待对方面对面长按 [F] 确认收下。"),
                    outgoingItem.item(),
                    true,
                    false,
                    () -> motion.showFeedback(Util.getMillis(), Component.literal("正在等候对方确认收下，可选择下方撤回。"))
            ));
            list.add(new MenuEntry(
                    "item.withdraw." + outgoingItem.id(),
                    Component.literal("撤回赠送 · " + itemName),
                    "撤回",
                    Component.literal("随身 · 撤回"),
                    Component.literal("撤回本次赠送，物品仍完好保留在你的行囊中。"),
                    null,
                    false,
                    true,
                    () -> sendGiftAction(GiftActionC2SPayload.CANCEL_ITEM, targetUuid, 0, outgoingItem.id().toString())
            ));
        }

        // 3. Available Baiyu story pure-item handoffs for this target.
        CompoundTag wallet = trackedStory != null && !trackedStory.getBoolean("finished")
                ? trackedStory.getCompound("wallet")
                : new CompoundTag();
        boolean hasAnyStoryBill = wallet.contains("bill");
        boolean hasOtherStoryBill = hasAnyStoryBill && bill == null;
        if (bill == null) {
            String otherParty = wallet.getString("party");
            for (CompoundTag gift : availableStoryGiftsForTarget()) {
                String cmd = gift.getString("cmd");
                String title = gift.getString("title");
                String rawLabel = gift.getString("label");
                String itemName = gift.getString("itemName");
                int itemModel = gift.getInt("itemModel");
                int count = gift.getInt("count");
                boolean outgoing = gift.getBoolean("outgoing");
                String kind = gift.getString("kind");
                boolean offline = gift.getBoolean("offline");
                String kindTag = kindLabel(kind);

                String descText;
                if (hasOtherStoryBill) {
                    descText = "你当前已有与 " + (otherParty.isBlank() ? "其他乘客" : otherParty)
                            + " 的待签单据，请先完成或取消后再办理「" + title + "」。";
                } else if (outgoing) {
                    descText = "将「" + itemName + "」×" + count + " 交予对方（" + rawLabel + "）。无偿交物，双方无需付款。";
                } else if ("borrow".equals(kind)) {
                    descText = "向对方借戴「" + itemName + "」×" + count + "（" + rawLabel + "），需对方确认交出。无偿交物，无需付款。";
                } else if ("return".equals(kind)) {
                    descText = "请对方归还「" + itemName + "」×" + count + "（" + rawLabel + "），需对方确认交出。无偿交物，无需付款。";
                } else {
                    descText = "向对方领取「" + itemName + "」×" + count + "（" + rawLabel + "），需对方确认交出。无偿交物，无需付款。";
                }
                if (!hasOtherStoryBill && offline) {
                    descText += " 对方当前离线。";
                }

                boolean ready = !offline && !hasOtherStoryBill;
                list.add(new MenuEntry(
                        "story.offer." + cmd,
                        Component.literal(title),
                        kindTag,
                        Component.literal("剧情 · " + kindTag),
                        Component.literal(descText),
                        storyPropIcon(itemModel),
                        ready,
                        ready,
                        () -> sendGiftAction(GiftActionC2SPayload.STORY_OFFER, targetUuid, 0, cmd)
                ));
            }
        }

        // 4. Non-story physical items from local player's luggage/inventory (held slot first).
        if (local != null && outgoingItem == null) {
            GiftOfferView otherOutgoing = ClientGiftState.outgoing();
            int selectedSlot = local.getInventory().selected;
            for (int slot : collectGiftableSlots(local)) {
                ItemStack stack = local.getInventory().getItem(slot);
                boolean held = slot == selectedSlot;
                String itemName = stack.getHoverName().getString();
                String rowTitle = stack.getCount() > 1 ? itemName + " ×" + stack.getCount() : itemName;
                String slotTag = held ? "手持" : "随身";
                String descText = otherOutgoing != null
                        ? "你已向 " + otherOutgoing.otherName() + " 发出一件赠送，请先撤回或等对方收下后再赠其他物品。"
                        : "将 1 件「" + itemName + "」面对面交予对方，需对方确认收下（30 秒内有效）。";
                int capturedSlot = slot;
                list.add(new MenuEntry(
                        "bag.slot." + slot,
                        Component.literal(rowTitle),
                        slotTag,
                        Component.literal("随身 · " + slotTag),
                        Component.literal(descText),
                        stack.copyWithCount(1),
                        false,
                        otherOutgoing == null,
                        () -> sendGiftAction(GiftActionC2SPayload.OFFER_ITEM, targetUuid, capturedSlot, "")
                ));
            }
        }

        // 5. Return stop.
        boolean noGiftOptions = list.isEmpty();
        list.add(new MenuEntry(
                "gift.back",
                Component.translatable(PREFIX + "back"),
                "上级",
                Component.translatable(PREFIX + "back"),
                noGiftOptions
                        ? Component.translatable(PREFIX + "gift.empty")
                        : Component.translatable(PREFIX + "back.desc"),
                null,
                false,
                true,
                () -> switchPage(Page.ROOT, RootSlot.GIFT.ordinal())
        ));
        return list;
    }

    private void sendGiftAction(int kind, UUID targetUuid, int slot, String tokenOrKey) {
        PacketDistributor.sendToServer(new GiftActionC2SPayload(kind, targetUuid, slot, tokenOrKey));
    }

    private @Nullable CompoundTag activePureGiftBillForTarget() {
        if (trackedStory == null || trackedStory.isEmpty() || trackedStory.getBoolean("finished")) {
            return null;
        }
        CompoundTag wallet = trackedStory.getCompound("wallet");
        if (!wallet.contains("bill") || !wallet.getBoolean("pureGift")) {
            return null;
        }
        return target.getStringUUID().equals(wallet.getString("partnerUuid")) ? wallet : null;
    }

    private List<CompoundTag> availableStoryGiftsForTarget() {
        if (trackedStory == null || trackedStory.isEmpty() || trackedStory.getBoolean("finished")
                || !trackedStory.contains("storyGifts", Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag list = trackedStory.getList("storyGifts", Tag.TAG_COMPOUND);
        if (list.isEmpty()) {
            return List.of();
        }
        String targetId = target.getStringUUID();
        List<CompoundTag> matches = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag gift = list.getCompound(i);
            if (targetId.equals(gift.getString("peerUuid"))) {
                matches.add(gift);
            }
        }
        return matches;
    }

    private List<Integer> collectGiftableSlots(Player player) {
        Inventory inv = player.getInventory();
        int limit = PlayerGiftService.maxGiftSlot(player);
        List<Integer> slots = new ArrayList<>();
        int selected = inv.selected;
        if (selected >= 0 && selected < limit && PlayerGiftService.isGiftable(inv.getItem(selected))) {
            slots.add(selected);
        }
        for (int i = 0; i < limit; i++) {
            if (i == selected) continue;
            if (PlayerGiftService.isGiftable(inv.getItem(i))) {
                slots.add(i);
            }
        }
        return slots;
    }

    private boolean hasActiveTimer() {
        return activePureGiftBillForTarget() != null
                || ClientGiftState.incomingFrom(target.getUUID()) != null
                || ClientGiftState.outgoingTo(target.getUUID()) != null;
    }

    private static int computeInventoryHash(Player player) {
        Inventory inv = player.getInventory();
        int limit = PlayerGiftService.maxGiftSlot(player);
        int hash = inv.selected * 31 + limit;
        for (int i = 0; i < limit; i++) {
            ItemStack s = inv.getItem(i);
            hash = 31 * hash + (s.isEmpty() ? 0 : ItemStack.hashItemAndComponents(s) * 31 + s.getCount());
        }
        return hash;
    }

    private static ItemStack storyPropIcon(int model) {
        ItemStack stack = new ItemStack(ModItems.STORY_PROP.get());
        if (model > 0) {
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(model));
        }
        return stack;
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "borrow" -> "借戴";
            case "return" -> "归还";
            case "give" -> "赠与";
            case "receive" -> "领取";
            default -> "递交";
        };
    }

    private static String confirmVerb(String kind, boolean givingOut) {
        if (!givingOut) {
            return "签收";
        }
        return switch (kind) {
            case "borrow" -> "同意借出";
            case "return" -> "同意归还";
            default -> "确认交出";
        };
    }
}
