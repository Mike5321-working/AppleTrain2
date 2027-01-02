package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.network.PlayerTradeActionPayload;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Left-anchored monochrome railway face-to-face trade &amp; voluntary transfer screen
 * launched from the hold-F {@link PlayerInteractionScreen}.
 */
public final class PlayerTradeScreen extends Screen {
    public enum Mode {
        TRADE,
        TRANSFER
    }

    private static final int ALERT_RGB = 0xF5DEC0;
    private static final int OK_RGB = 0xCBE8C6;
    private static final int BASE_COINS = 12;

    private final class RailButton extends Button {
        private final boolean primary;
        private final boolean tab;
        private final boolean selected;
        private final boolean accent;

        private RailButton(Button.Builder builder, boolean primary, boolean tab, boolean selected, boolean accent) {
            super(builder);
            this.primary = primary;
            this.tab = tab;
            this.selected = selected;
            this.accent = accent;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float dt) {
            float a = panelAlpha;
            if (a <= .02f) return;
            Font f = Minecraft.getInstance().font;
            int x1 = getX(), y1 = getY(), x2 = getRight(), y2 = getBottom();
            if (tab) {
                boolean hover = active && isHoveredOrFocused();
                if (selected) {
                    g.fill(x1, y1, x2, y2, white(.16f * a));
                    g.fill(x1, y2 - 2, x2, y2, white(a));
                } else if (hover) {
                    g.fill(x1, y1, x2, y2, white(.08f * a));
                    g.fill(x1, y2 - 1, x2, y2, white(.72f * a));
                } else {
                    g.fill(x1, y2 - 1, x2, y2, white(.24f * a));
                }
                if (accent && !selected) {
                    g.fill(x2 - 5, y1 + 3, x2 - 2, y1 + 6, tint(ALERT_RGB, .95f * a));
                }
                int textColor = selected ? white(a) : hover ? white(.96f * a) : white(.68f * a);
                drawLabel(g, f, textColor);
                return;
            }
            boolean focus = active && isHoveredOrFocused();
            int fill = !active ? black(.26f * a)
                    : selected ? black(.62f * a)
                    : focus ? black(.70f * a)
                    : primary ? black(.56f * a)
                    : black(.42f * a);
            int border = !active ? white(.18f * a)
                    : selected ? tint(ALERT_RGB, .88f * a)
                    : focus ? white(.92f * a)
                    : primary ? white(.76f * a)
                    : white(.38f * a);
            g.fill(x1, y1, x2, y2, fill);
            if (focus) {
                g.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, white(.08f * a));
            }
            outline(g, x1, y1, x2, y2, border);
            if (selected) {
                g.fill(x1, y1, x1 + 2, y2, tint(ALERT_RGB, a));
            } else if (focus || (primary && active)) {
                g.fill(x1, y1, x1 + 2, y2, white((focus ? 1f : .86f) * a));
            }
            int textColor = !active ? white(.38f * a)
                    : selected ? tint(ALERT_RGB, a)
                    : (focus || primary) ? white(a)
                    : white(.88f * a);
            drawLabel(g, f, textColor);
        }

        private void drawLabel(GuiGraphics g, Font f, int color) {
            if (f.width(getMessage()) <= getWidth() - 6) {
                g.drawString(f, getMessage(),
                        getX() + (getWidth() - f.width(getMessage())) / 2,
                        getY() + (getHeight() - f.lineHeight) / 2, color, false);
            } else {
                renderString(g, f, color);
            }
        }
    }

    private final Player target;
    private final String targetUuid;
    private final InteractionMotion motion = new InteractionMotion(Util.getMillis(), 0);

    private Mode mode;
    private CompoundTag data = new CompoundTag();
    private final List<CompoundTag> unlockedTrades = new ArrayList<>();
    private final List<CompoundTag> lockedTrades = new ArrayList<>();

    private String selectedTradeKey = "";
    private boolean customCoinMode;
    private String coinInput = "1";
    private @Nullable EditBox coinBox;
    private @Nullable Button submitButton;
    private float panelAlpha = 1f;
    private boolean trackedHadBill;
    private String localNotice = "";
    private long localNoticeUntil;

    private int panelX, panelY, panelW, panelH;

    public PlayerTradeScreen(Player target, Mode initialMode) {
        super(Component.literal(initialMode == Mode.TRANSFER ? "面对面转账" : "面对面交易"));
        this.target = target;
        this.targetUuid = target.getStringUUID();
        this.mode = initialMode;
        this.data = ClientStateCache.story == null ? new CompoundTag() : ClientStateCache.story;
        this.trackedHadBill = hasBillForTarget(this.data);
        refreshTradeLists(true);
    }

    public static void zoom(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov() && Minecraft.getInstance().screen instanceof PlayerTradeScreen screen) {
            long now = Util.getMillis();
            float t = screen.motion.enter(now, 0, 380) * screen.motion.fade(now, 240);
            event.setFOV(event.getFOV() * (1 - .018 * t));
        }
    }

    public int blurRadius() {
        if (minecraft == null) {
            return 0;
        }
        float focus = motion.focus(Util.getMillis());
        return Math.round(focus * Math.clamp(minecraft.getWindow().getWidth() * .0058f, 3, 9));
    }

    private boolean hasBillForTarget(CompoundTag card) {
        if (card == null || !card.contains("wallet")) return false;
        CompoundTag wallet = card.getCompound("wallet");
        return wallet.contains("bill") && targetUuid.equals(wallet.getString("partnerUuid"));
    }

    private void refreshTradeLists(boolean autoSelect) {
        unlockedTrades.clear();
        lockedTrades.clear();
        if (data == null || !data.contains("wallet")) {
            selectedTradeKey = "";
            return;
        }
        CompoundTag wallet = data.getCompound("wallet");
        if (wallet.contains("trades", Tag.TAG_LIST)) {
            for (Tag t : wallet.getList("trades", Tag.TAG_COMPOUND)) {
                CompoundTag trade = (CompoundTag) t;
                if (targetUuid.equals(trade.getString("peerUuid"))) {
                    unlockedTrades.add(trade);
                }
            }
        }
        if (wallet.contains("lockedTrades", Tag.TAG_LIST)) {
            for (Tag t : wallet.getList("lockedTrades", Tag.TAG_COMPOUND)) {
                CompoundTag trade = (CompoundTag) t;
                if (targetUuid.equals(trade.getString("peerUuid"))) {
                    lockedTrades.add(trade);
                }
            }
        }
        if (!selectedTradeKey.isEmpty() && findUnlockedTrade(selectedTradeKey) == null) {
            selectedTradeKey = "";
        }
        if (autoSelect && selectedTradeKey.isEmpty() && !unlockedTrades.isEmpty()) {
            selectTradePreset(unlockedTrades.getFirst());
        } else if (unlockedTrades.isEmpty() && mode == Mode.TRADE) {
            customCoinMode = true;
        }
    }

    private @Nullable CompoundTag findUnlockedTrade(String key) {
        if (key == null || key.isEmpty()) return null;
        for (CompoundTag trade : unlockedTrades) {
            if (key.equals(trade.getString("key"))) {
                return trade;
            }
        }
        return null;
    }

    private @Nullable CompoundTag matchingCashOnlyTrade(int coins) {
        if (coins <= 0) return null;
        for (CompoundTag trade : unlockedTrades) {
            if (trade.getInt("items") == 0
                    && trade.getInt("fee") == 0
                    && trade.getInt("share") == 0
                    && trade.getInt("cash") == coins) {
                return trade;
            }
        }
        return null;
    }

    private void selectTradePreset(CompoundTag trade) {
        selectedTradeKey = trade.getString("key");
        customCoinMode = false;
        int displayCoins = Math.abs(trade.getInt("cost"));
        if (displayCoins == 0) {
            displayCoins = Math.abs(trade.getInt("cash"));
        }
        coinInput = Integer.toString(Math.max(1, displayCoins));
    }

    private int spendableCoins() {
        CompoundTag wallet = data.getCompound("wallet");
        return Math.max(0, wallet.getInt("coins") - wallet.getInt("reserve"));
    }

    private int parsedCoins() {
        if (coinInput.isBlank()) return 0;
        try {
            return Integer.parseInt(coinInput);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void adjustCoins(int delta) {
        int current = parsedCoins();
        int max = Math.max(1, Math.min(99, Math.max(spendableCoins(), current)));
        int next = Mth.clamp((current <= 0 ? 0 : current) + delta, 1, max);
        applyManualCoinInput(Integer.toString(next));
        if (coinBox != null) {
            coinBox.setValue(coinInput);
        }
        rebuildWidgets();
    }

    private void applyManualCoinInput(String value) {
        coinInput = value;
        if (mode == Mode.TRADE) {
            int amount = parsedCoins();
            CompoundTag matched = matchingCashOnlyTrade(amount);
            if (matched != null) {
                selectedTradeKey = matched.getString("key");
                customCoinMode = false;
            } else {
                CompoundTag current = findUnlockedTrade(selectedTradeKey);
                if (current != null && (current.getInt("items") != 0 || current.getInt("cost") != amount)) {
                    customCoinMode = true;
                } else if (current == null) {
                    customCoinMode = true;
                }
            }
        }
    }

    private void computeLayout() {
        panelW = Math.min(324, Math.max(246, Math.round(width * 0.48f)));
        panelH = Math.min(316, Math.max(214, height - 20));
        panelX = Math.max(12, Math.round(width * 0.04f));
        panelY = Math.max(10, (height - panelH) / 2);
    }

    @Override
    protected void init() {
        computeLayout();
        coinBox = null;
        submitButton = null;

        int left = panelX + 12;
        int span = panelW - 24;
        int bottom = panelY + panelH - 12;

        // Footer navigation buttons (always available)
        int backW = 78;
        int closeW = 54;
        addRenderableWidget(railButton(left, bottom - 20, backW, 20, "← 返回", true, false, false, false, false, () -> {
            if (minecraft != null) {
                minecraft.setScreen(new PlayerInteractionScreen(target, false));
            }
        }));
        addRenderableWidget(railButton(left + span - closeW, bottom - 20, closeW, 20, "关闭", true, false, false, false, false, this::onClose));

        if (data == null || !data.contains("wallet") || data.getBoolean("finished")) {
            return;
        }
        CompoundTag wallet = data.getCompound("wallet");
        String billToken = wallet.getString("bill");

        if (!billToken.isEmpty()) {
            boolean sameTarget = targetUuid.equals(wallet.getString("partnerUuid"));
            int btnY = bottom - 46;
            if (sameTarget) {
                int half = (span - 6) / 2;
                boolean canConfirm = !wallet.getBoolean("waiting")
                        && (!wallet.contains("after") || wallet.getInt("after") >= 0);
                String confirmLabel = wallet.getBoolean("received")
                        ? (wallet.getBoolean("gift") ? "确认收款" : "确认收付")
                        : wallet.getString("confirm");
                String cancelLabel = wallet.getBoolean("received") ? "拒绝" : wallet.getBoolean("waiting") ? "撤回请求" : "取消单据";
                addRenderableWidget(railButton(left, btnY, half, 20, confirmLabel, canConfirm, true, false, false, false,
                        () -> sendPayload(PlayerTradeActionPayload.confirmBill(billToken))));
                addRenderableWidget(railButton(left + span - half, btnY, half, 20, cancelLabel, true, false, false, false, false,
                        () -> sendPayload(PlayerTradeActionPayload.cancelBill(billToken))));
            } else {
                addRenderableWidget(railButton(left, btnY, span, 20, "取消原有待签单据", true, false, false, false, false,
                        () -> sendPayload(PlayerTradeActionPayload.cancelBill(billToken))));
            }
            return;
        }

        // Mode tabs (01 任务交易 | 02 自愿转账)
        int tabY = panelY + 46;
        int tabW = (span - 4) / 2;
        String tradeTabLabel = unlockedTrades.isEmpty() ? "01 任务交易" : "01 任务交易 (" + unlockedTrades.size() + ")";
        addRenderableWidget(railButton(left, tabY, tabW, 18, tradeTabLabel, mode != Mode.TRADE, false, true,
                mode == Mode.TRADE, !unlockedTrades.isEmpty(), () -> {
                    mode = Mode.TRADE;
                    if (selectedTradeKey.isEmpty() && !unlockedTrades.isEmpty()) {
                        selectTradePreset(unlockedTrades.getFirst());
                    }
                    rebuildWidgets();
                }));
        addRenderableWidget(railButton(left + span - tabW, tabY, tabW, 18, "02 自愿转账", mode != Mode.TRANSFER, false, true,
                mode == Mode.TRANSFER, false, () -> {
                    mode = Mode.TRANSFER;
                    if (parsedCoins() <= 0) {
                        coinInput = "1";
                    }
                    rebuildWidgets();
                }));

        if (mode == Mode.TRADE) {
            initTradeModeWidgets(left, span, bottom);
        } else {
            initTransferModeWidgets(left, span, bottom);
        }
    }

    private void initTradeModeWidgets(int left, int span, int bottom) {
        int y = panelY + 72;
        // Unlocked story trade preset buttons (max 2 in all 9 rules for any single pair)
        int presetLimit = Math.min(unlockedTrades.size(), 2);
        for (int i = 0; i < presetLimit; i++) {
            CompoundTag trade = unlockedTrades.get(i);
            String key = trade.getString("key");
            boolean isSelected = !customCoinMode && key.equals(selectedTradeKey);
            String title = trade.getString("title");
            int cost = trade.getInt("cost");
            String tag = cost > 0 ? "付 " + cost + " 枚" : cost < 0 ? "收 " + (-cost) + " 枚" : "互换";
            String label = "◇ " + title + " · " + tag;
            addRenderableWidget(railButton(left, y, span, 20, label, true, false, false, isSelected, false, () -> {
                selectTradePreset(trade);
                rebuildWidgets();
            }));
            y += 23;
        }

        // Coin adjustment row above the primary CTA
        int stepperY = bottom - 72;
        int stepW = 26;
        int gap = 3;
        int boxW = Math.max(40, span - (stepW * 4 + gap * 4));
        int x = left;
        addRenderableWidget(railButton(x, stepperY, stepW, 18, "-5", true, false, false, false, false, () -> adjustCoins(-5)));
        x += stepW + gap;
        addRenderableWidget(railButton(x, stepperY, stepW, 18, "-1", true, false, false, false, false, () -> adjustCoins(-1)));
        x += stepW + gap;

        coinBox = new EditBox(font, x, stepperY, boxW, 18, Component.literal("铜币数量"));
        coinBox.setMaxLength(2);
        coinBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        coinBox.setHint(Component.literal("1-99 枚"));
        coinBox.setValue(coinInput);
        coinBox.setResponder(value -> {
            applyManualCoinInput(value);
            refreshSubmitButton();
        });
        addRenderableWidget(coinBox);
        x += boxW + gap;

        addRenderableWidget(railButton(x, stepperY, stepW, 18, "+1", true, false, false, false, false, () -> adjustCoins(1)));
        x += stepW + gap;
        addRenderableWidget(railButton(x, stepperY, left + span - x, 18, "+5", true, false, false, false, false, () -> adjustCoins(5)));

        // Submit row
        int submitY = bottom - 46;
        CompoundTag activePreset = customCoinMode ? null : findUnlockedTrade(selectedTradeKey);
        boolean showRestore = customCoinMode && !unlockedTrades.isEmpty();
        if (showRestore) {
            int restoreW = 76;
            addRenderableWidget(railButton(left, submitY, restoreW, 20, "载入任务项", true, false, false, false, false, () -> {
                selectTradePreset(unlockedTrades.getFirst());
                rebuildWidgets();
            }));
            submitButton = railButton(left + restoreW + 4, submitY, span - restoreW - 4, 20,
                    submitLabel(activePreset), canSubmit(activePreset), true, false, false, false, this::performSubmit);
            addRenderableWidget(submitButton);
        } else {
            submitButton = railButton(left, submitY, span, 20,
                    submitLabel(activePreset), canSubmit(activePreset), true, false, false, false, this::performSubmit);
            addRenderableWidget(submitButton);
        }
    }

    private void initTransferModeWidgets(int left, int span, int bottom) {
        int spendable = spendableCoins();
        // Quick amount chips: 1 / 3 / 6
        int quickY = bottom - 98;
        int gap = 4;
        int chipW = (span - gap * 2) / 3;
        int[] presets = {1, 3, 6};
        for (int i = 0; i < presets.length; i++) {
            int price = presets[i];
            int cx = left + i * (chipW + gap);
            int cw = i == presets.length - 1 ? (left + span - cx) : chipW;
            boolean sel = parsedCoins() == price;
            addRenderableWidget(railButton(cx, quickY, cw, 20, price + " 枚", price <= spendable, false, false, sel, false, () -> {
                coinInput = Integer.toString(price);
                if (coinBox != null) coinBox.setValue(coinInput);
                rebuildWidgets();
            }));
        }

        // Fine stepper + custom input box
        int stepperY = bottom - 72;
        int stepW = 26;
        int sGap = 3;
        int boxW = Math.max(40, span - (stepW * 4 + sGap * 4));
        int x = left;
        addRenderableWidget(railButton(x, stepperY, stepW, 18, "-5", true, false, false, false, false, () -> adjustCoins(-5)));
        x += stepW + sGap;
        addRenderableWidget(railButton(x, stepperY, stepW, 18, "-1", true, false, false, false, false, () -> adjustCoins(-1)));
        x += stepW + sGap;

        coinBox = new EditBox(font, x, stepperY, boxW, 18, Component.literal("转账金额"));
        coinBox.setMaxLength(2);
        coinBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        coinBox.setHint(Component.literal("1-99 枚"));
        coinBox.setValue(coinInput);
        coinBox.setResponder(value -> {
            coinInput = value;
            refreshSubmitButton();
        });
        addRenderableWidget(coinBox);
        x += boxW + sGap;

        addRenderableWidget(railButton(x, stepperY, stepW, 18, "+1", true, false, false, false, false, () -> adjustCoins(1)));
        x += stepW + sGap;
        addRenderableWidget(railButton(x, stepperY, left + span - x, 18, "+5", true, false, false, false, false, () -> adjustCoins(5)));

        // Submit button
        int submitY = bottom - 46;
        submitButton = railButton(left, submitY, span, 20, submitLabel(null), canSubmit(null), true, false, false, false,
                this::performSubmit);
        addRenderableWidget(submitButton);
    }

    private String submitLabel(@Nullable CompoundTag activePreset) {
        if (mode == Mode.TRADE && activePreset != null) {
            return "发起「" + activePreset.getString("title") + "」";
        }
        int amount = parsedCoins();
        if (mode == Mode.TRANSFER) {
            return amount > 0 ? "发起转账 " + amount + " 枚（送交对方确认）" : "请输入转账金额";
        }
        return amount > 0 ? "发起自由转账 " + amount + " 枚" : "选择任务项或输入铜币";
    }

    private boolean canSubmit(@Nullable CompoundTag activePreset) {
        if (data == null || !data.contains("wallet") || data.getBoolean("finished")) {
            return false;
        }
        if (mode == Mode.TRADE && activePreset != null) {
            return !activePreset.getBoolean("offline")
                    && activePreset.getInt("after") >= 0
                    && activePreset.getBoolean("hasProof")
                    && activePreset.getBoolean("hasProp");
        }
        int amount = parsedCoins();
        return amount >= 1 && amount <= 99 && amount <= spendableCoins();
    }

    private void refreshSubmitButton() {
        if (submitButton == null) return;
        CompoundTag activePreset = (mode == Mode.TRADE && !customCoinMode) ? findUnlockedTrade(selectedTradeKey) : null;
        submitButton.setMessage(Component.literal(submitLabel(activePreset)));
        submitButton.active = canSubmit(activePreset);
    }

    private void performSubmit() {
        if (minecraft == null || !PlayerInteractionScreen.canInteract(minecraft, target)) {
            onClose();
            return;
        }
        CompoundTag activePreset = (mode == Mode.TRADE && !customCoinMode) ? findUnlockedTrade(selectedTradeKey) : null;
        if (!canSubmit(activePreset)) {
            return;
        }
        if (activePreset != null) {
            sendPayload(PlayerTradeActionPayload.proposeTrade(target.getUUID(), activePreset.getString("key")));
        } else {
            sendPayload(PlayerTradeActionPayload.proposeTransfer(target.getUUID(), parsedCoins()));
        }
    }

    private void sendPayload(PlayerTradeActionPayload payload) {
        if (minecraft != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(payload);
        }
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
        if (!PlayerInteractionScreen.canInteract(minecraft, target)) {
            motion.close(now);
            return;
        }
        CompoundTag latest = ClientStateCache.story == null ? new CompoundTag() : ClientStateCache.story;
        if (latest != data) {
            boolean typing = coinBox != null && coinBox.isFocused();
            int cursor = typing ? coinBox.getCursorPosition() : 0;
            boolean nowHasBill = hasBillForTarget(latest);
            CompoundTag latestWallet = latest.getCompound("wallet");
            if (trackedHadBill && !nowHasBill && !latestWallet.contains("warning")) {
                localNotice = "✓ 单据已处理完毕，余额与物品已同步。";
                localNoticeUntil = now + 3500L;
            }
            trackedHadBill = nowHasBill;
            data = latest;
            refreshTradeLists(false);
            rebuildWidgets();
            if (typing && coinBox != null) {
                setFocused(coinBox);
                coinBox.setCursorPosition(cursor);
                coinBox.setHighlightPos(cursor);
            }
        }
    }

    @Override
    public void onClose() {
        motion.close(Util.getMillis());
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
        boolean inside = mouseX >= panelX - 6 && mouseX <= panelX + panelW + 6
                && mouseY >= panelY - 6 && mouseY <= panelY + panelH + 6;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && !inside) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (motion.closing()) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && coinBox != null && coinBox.isFocused()) {
            performSubmit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float enter = motion.enter(now, 0, 320);
        float fade = motion.fade(now, 190);
        panelAlpha = Mth.clamp(enter * fade, 0f, 1f);

        g.flush();
        renderBlurredBackground(partialTick);
        RenderSystem.enableDepthTest();
        renderLeftBackdrop(g, motion.focus(now));

        if (panelAlpha > .02f) {
            renderPanelFrame(g, now);
            super.render(g, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void renderPanelFrame(GuiGraphics g, long now) {
        float a = panelAlpha;
        int left = panelX + 12;
        int span = panelW - 24;
        int bottom = panelY + panelH - 12;

        // Main panel surface
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, black(.76f * a));
        outline(g, panelX, panelY, panelX + panelW, panelY + panelH, white(.24f * a));
        g.fill(panelX, panelY, panelX + panelW, panelY + 2, white(.86f * a));

        // Header
        CompoundTag wallet = data.getCompound("wallet");
        int coins = wallet.getInt("coins");
        int reserve = wallet.getInt("reserve");
        int spendable = Math.max(0, coins - reserve);
        String heading = wallet.contains("bill")
                ? "待签单据"
                : mode == Mode.TRANSFER ? "面对面转账" : "面对面交易";
        g.drawString(font, Component.literal(heading).withStyle(ChatFormatting.BOLD), left, panelY + 10, white(a), false);

        String coinMeta = reserve > 0 ? "余 " + coins + " 枚（可转 " + spendable + "）" : "余额 " + coins + " 枚";
        g.drawString(font, coinMeta, left + span - font.width(coinMeta), panelY + 10,
                reserve > 0 ? tint(ALERT_RGB, .94f * a) : white(.84f * a), false);

        // Target line + role badge
        Player viewer = ClientStateCache.getLocalPlayer();
        String targetName = viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? target.getDisplayName().getString() : "???";
        String badge = PlayerInteractionScreen.resolveBadge(target);
        String targetLine = "对象：" + targetName;
        if (badge != null && !badge.isBlank()) {
            int maxBadgeW = Math.min(112, span / 2);
            String clippedBadge = font.plainSubstrByWidth(badge, maxBadgeW);
            g.drawString(font, clippedBadge, left + span - font.width(clippedBadge), panelY + 26, white(.66f * a), false);
            g.drawString(font, font.plainSubstrByWidth(targetLine, span - font.width(clippedBadge) - 8),
                    left, panelY + 26, white(.86f * a), false);
        } else {
            g.drawString(font, font.plainSubstrByWidth(targetLine, span), left, panelY + 26, white(.86f * a), false);
        }
        g.fill(left, panelY + 39, left + span, panelY + 40, white(.24f * a));

        if (!data.contains("wallet") || data.getBoolean("finished")) {
            wrapped(g, left, panelY + 56, span, "当前对局不可办理钱物交割或转账。", white(.78f * a));
            return;
        }

        if (wallet.contains("bill")) {
            renderPendingBillBody(g, wallet, left, span, bottom, a);
        } else if (mode == Mode.TRADE) {
            renderTradeBody(g, wallet, left, span, bottom, a);
        } else {
            renderTransferBody(g, wallet, left, span, bottom, a);
        }

        // Inline server warning or local completion notice above footer buttons
        renderNoticeBar(g, wallet, left, span, bottom, now, a);
    }

    private void renderPendingBillBody(GuiGraphics g, CompoundTag w, int left, int span, int bottom, float a) {
        int y = panelY + 48;
        boolean sameTarget = targetUuid.equals(w.getString("partnerUuid"));
        long leftTicks = minecraft == null || minecraft.level == null ? 600 : w.getLong("expires") - minecraft.level.getGameTime();
        long seconds = Math.max(0, (leftTicks + 19) / 20);
        float progress = Mth.clamp(leftTicks / 600f, 0f, 1f);

        String stateTag = !sameTarget ? "另一笔待签"
                : w.getBoolean("received") ? "待你签收"
                : w.getBoolean("waiting") ? "已送交 · 等待对方确认"
                : "待送交确认";
        g.drawString(font, Component.literal(stateTag).withStyle(ChatFormatting.BOLD), left, y, tint(ALERT_RGB, a), false);
        String timer = "剩余 " + seconds + " 秒";
        g.drawString(font, timer, left + span - font.width(timer), y, tint(ALERT_RGB, .92f * a), false);
        y += 13;

        // Countdown bar
        g.fill(left, y, left + span, y + 2, white(.20f * a));
        g.fill(left, y, left + Math.round(span * progress), y + 2, tint(ALERT_RGB, a));
        y += 9;

        int cardBottom = bottom - 54;
        boolean deficit = w.contains("after") && w.getInt("after") < 0;
        g.fill(left, y, left + span, cardBottom, black(.42f * a));
        outline(g, left, y, left + span, cardBottom, white(.20f * a));
        g.fill(left, y, left + 2, cardBottom, deficit ? tint(ALERT_RGB, a) : white(.90f * a));

        int tx = left + 10;
        int tw = span - 20;
        int ty = y + 8;
        if (!sameTarget) {
            ty = wrapped(g, tx, ty, tw, "你有一笔与「" + w.getString("party") + "」的待签单据尚未处理：", white(.88f * a)) + 4;
            ty = wrapped(g, tx, ty, tw, w.getString("summary"), tint(ALERT_RGB, a)) + 4;
            wrapped(g, tx, ty, tw, "请先取消或处理原有单据，再与当前乘客办理交易或转账。", white(.68f * a));
            return;
        }

        String title = w.getString("title");
        if (title.isBlank()) title = w.getBoolean("gift") ? "自愿转账" : "钱物交割";
        ty = wrapped(g, tx, ty, tw, Component.literal((w.getBoolean("gift") ? "⇄ " : "◇ ") + title).withStyle(ChatFormatting.BOLD),
                white(a)) + 4;

        int items = w.getInt("items");
        String itemLine = items == 0 ? "物品交割：无"
                : (items > 0 ? "你交出：" : "对方交出：") + w.getString("itemName") + " × " + Math.abs(items);
        ty = wrapped(g, tx, ty, tw, itemLine, white(.86f * a)) + 3;
        ty = wrapped(g, tx, ty, tw, "铜币条款：" + w.getString("terms"), white(.86f * a)) + 3;

        if (w.contains("proof") && ty + 12 < cardBottom - 20) {
            ty = wrapped(g, tx, ty, tw, "所需凭据：快捷栏保留「" + w.getString("proof") + "」", white(.80f * a)) + 3;
        }
        if (w.contains("after") && ty + 12 < cardBottom - 10) {
            int after = w.getInt("after");
            String balLine = after < 0
                    ? "余额不足，还差 " + (-after) + " 枚。请拒绝后请人资助。"
                    : "签收后余额：" + w.getInt("coins") + " → " + after + " 枚";
            ty = wrapped(g, tx, ty, tw, balLine, after < 0 ? tint(ALERT_RGB, a) : tint(OK_RGB, a)) + 4;
        }
        if (ty + 12 < cardBottom - 4) {
            String note = w.getBoolean("waiting")
                    ? "请保持在五格内无遮挡，等待对方长按 F 确认。"
                    : "确认后立即入账并同步任务进度；拒绝不扣款。";
            wrapped(g, tx, ty, tw, note, white(.64f * a));
        }
    }

    private void renderTradeBody(GuiGraphics g, CompoundTag w, int left, int span, int bottom, float a) {
        int y = panelY + 72;
        int presetLimit = Math.min(unlockedTrades.size(), 2);
        if (presetLimit > 0) {
            y += presetLimit * 23 + 3;
        } else {
            // No unlocked task trades for this target; show locked hints or neutral guidance
            int infoBottom = Math.min(y + 54, bottom - 84);
            g.fill(left, y, left + span, infoBottom, black(.32f * a));
            g.fill(left, y, left + 2, infoBottom, white(.45f * a));
            if (!lockedTrades.isEmpty()) {
                CompoundTag lt = lockedTrades.getFirst();
                int ty = y + 6;
                ty = wrapped(g, left + 8, ty, span - 14,
                        "◇ " + lt.getString("title") + "（暂未解锁）", tint(ALERT_RGB, .94f * a)) + 2;
                if (ty + 10 <= infoBottom - 2) {
                    wrapped(g, left + 8, ty, span - 14, lt.getString("reason"), white(.74f * a));
                }
            } else {
                int ty = y + 8;
                ty = wrapped(g, left + 8, ty, span - 14, "与当前乘客暂无待办的任务交易项。", white(.86f * a)) + 3;
                if (ty + 10 <= infoBottom - 2) {
                    wrapped(g, left + 8, ty, span - 14, "可在下方自由调整铜币发起转账，或切至「02 自愿转账」。", white(.64f * a));
                }
            }
            y = infoBottom + 6;
        }

        // Workbench card between presets and coin stepper
        int cardBottom = bottom - 78;
        if (cardBottom - y >= 32) {
            CompoundTag activePreset = customCoinMode ? null : findUnlockedTrade(selectedTradeKey);
            g.fill(left, y, left + span, cardBottom, black(.36f * a));
            outline(g, left, y, left + span, cardBottom, white(.18f * a));
            g.fill(left, y, left + 2, cardBottom, activePreset != null ? tint(OK_RGB, .92f * a) : white(.64f * a));

            int tx = left + 9;
            int tw = span - 18;
            int ty = y + 6;
            if (activePreset != null) {
                String badge = "✓ 任务交易 · 将推进「" + activePreset.getString("label") + "」";
                ty = wrapped(g, tx, ty, tw, font.plainSubstrByWidth(badge, tw), tint(OK_RGB, a)) + 2;
                int items = activePreset.getInt("items");
                if (items != 0 && ty + 10 < cardBottom) {
                    String itemLine = (items > 0 ? "你交出：" : "对方交出：")
                            + activePreset.getString("itemName") + " × " + Math.abs(items);
                    ty = wrapped(g, tx, ty, tw, itemLine, white(.88f * a)) + 1;
                }
                if (ty + 10 < cardBottom) {
                    ty = wrapped(g, tx, ty, tw, activePreset.getString("terms"), white(.86f * a)) + 1;
                }
                if (activePreset.contains("proof") && ty + 10 < cardBottom) {
                    boolean hasProof = activePreset.getBoolean("hasProof");
                    String proofLine = (hasProof ? "✓ 凭据就绪：" : "⚠ 缺少凭据：") + activePreset.getString("proof");
                    ty = wrapped(g, tx, ty, tw, proofLine, hasProof ? white(.76f * a) : tint(ALERT_RGB, a)) + 1;
                }
                if (ty + 10 < cardBottom) {
                    int after = activePreset.getInt("after");
                    String statusLine;
                    int statusColor;
                    if (activePreset.getBoolean("offline")) {
                        statusLine = "⚠ 对方暂不在线，无法发起。";
                        statusColor = tint(ALERT_RGB, a);
                    } else if (!activePreset.getBoolean("hasProp")) {
                        statusLine = "⚠ 职业道具不在手或未完成首步。";
                        statusColor = tint(ALERT_RGB, a);
                    } else if (after < 0) {
                        statusLine = "⚠ 余额不足，还差 " + (-after) + " 枚（可请他人转账资助）";
                        statusColor = tint(ALERT_RGB, a);
                    } else {
                        statusLine = "成交后余额：" + w.getInt("coins") + " → " + after + " 枚";
                        statusColor = white(.92f * a);
                    }
                    wrapped(g, tx, ty, tw, statusLine, statusColor);
                }
            } else {
                int amount = parsedCoins();
                int spendable = spendableCoins();
                ty = wrapped(g, tx, ty, tw, "自由铜币模式（自愿转账 · 不推进剧情任务）", white(.88f * a)) + 3;
                if (ty + 10 < cardBottom) {
                    String preview;
                    int color;
                    if (amount <= 0) {
                        preview = "使用下方 -/+ 或输入 1–99 枚铜币。";
                        color = white(.66f * a);
                    } else if (amount > spendable) {
                        preview = "⚠ 超出可自由转账额度（最多 " + spendable + " 枚）。";
                        color = tint(ALERT_RGB, a);
                    } else {
                        preview = "转出后余额：" + w.getInt("coins") + " → " + (w.getInt("coins") - amount) + " 枚";
                        color = tint(OK_RGB, a);
                    }
                    wrapped(g, tx, ty, tw, preview, color);
                }
            }
        }
    }

    private void renderTransferBody(GuiGraphics g, CompoundTag w, int left, int span, int bottom, float a) {
        int coins = w.getInt("coins");
        int reserve = w.getInt("reserve");
        int spendable = Math.max(0, coins - reserve);

        int cardTop = panelY + 72;
        int cardBottom = bottom - 106;
        g.fill(left, cardTop, left + span, cardBottom, black(.38f * a));
        outline(g, left, cardTop, left + span, cardBottom, white(.20f * a));
        g.fill(left, cardTop, left + 2, cardBottom, white(.92f * a));

        int tx = left + 10;
        int tw = span - 20;
        g.drawString(font, "可自由转账", tx, cardTop + 7, white(.66f * a), false);
        String big = spendable + " 枚";
        g.drawString(font, Component.literal(big).withStyle(ChatFormatting.BOLD), tx + 62, cardTop + 7, white(a), false);

        // 12-segment railway coin meter
        int railY = cardTop + 23;
        int gap = 3;
        int segW = Math.max(4, (tw - gap * (BASE_COINS - 1)) / BASE_COINS);
        int lit = Math.min(BASE_COINS, Math.max(0, coins));
        int reservedSegs = Math.min(lit, Math.max(0, reserve));
        for (int i = 0; i < BASE_COINS; i++) {
            int sx = tx + i * (segW + gap);
            int color = i < reservedSegs ? tint(ALERT_RGB, .95f * a)
                    : i < lit ? white(.95f * a)
                    : white(.22f * a);
            g.fill(sx, railY, sx + segW, railY + 3, color);
        }

        int ty = cardTop + 34;
        int amount = parsedCoins();
        if (ty + 11 < cardBottom) {
            String preview;
            int color;
            if (amount <= 0) {
                preview = "选择快捷档位或输入 1–99 枚铜币。";
                color = white(.76f * a);
            } else if (amount > spendable) {
                preview = reserve > 0
                        ? "⚠ 须留退款金 " + reserve + " 枚，最多可转 " + spendable + " 枚。"
                        : "⚠ 余额不足，当前最多可转 " + spendable + " 枚。";
                color = tint(ALERT_RGB, a);
            } else {
                preview = "转出后余额：" + coins + " → " + (coins - amount) + " 枚";
                color = tint(OK_RGB, a);
            }
            ty = wrapped(g, tx, ty, tw, preview, color) + 3;
        }
        if (ty + 11 < cardBottom) {
            wrapped(g, tx, ty, tw, "自愿转账须对方确认 · 可跨案资助凑余额 · 不抵任务款。", white(.62f * a));
        }
    }

    private void renderNoticeBar(GuiGraphics g, CompoundTag w, int left, int span, int bottom, long now, float a) {
        String text = "";
        int accent = ALERT_RGB;
        if (!data.getBoolean("finished") && w.contains("warning") && minecraft != null && minecraft.level != null
                && minecraft.level.getGameTime() < w.getLong("warnUntil")) {
            text = w.getString("warning");
            accent = ALERT_RGB;
        } else if (!localNotice.isEmpty() && now < localNoticeUntil) {
            text = localNotice;
            accent = OK_RGB;
        }
        if (text.isEmpty()) return;

        int barY = panelY + panelH + 4;
        if (barY + 18 > height) {
            barY = Math.max(4, panelY - 20);
        }
        List<FormattedCharSequence> lines = font.split(Component.literal(text), Math.max(60, span));
        int h = Math.min(2, lines.size()) * 11 + 6;
        g.fill(panelX, barY, panelX + panelW, barY + h, black(.86f * a));
        g.fill(panelX, barY, panelX + 2, barY + h, tint(accent, a));
        int ly = barY + 3;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.drawString(font, lines.get(i), panelX + 8, ly, tint(accent, a), false);
            ly += 11;
        }
    }

    private void renderLeftBackdrop(GuiGraphics g, float focus) {
        if (focus <= .01f) return;
        var matrix = g.pose().last().pose();
        var out = g.bufferSource().getBuffer(RenderType.gui());
        int cols = 24, rows = 14;
        float w = g.guiWidth() / (float) cols, h = g.guiHeight() / (float) rows;
        for (int y = 0; y < rows; y++) {
            float ny0 = y / (float) rows;
            float ny1 = (y + 1f) / rows;
            int top = backdropShade(0f, ny0, focus);
            int bot = backdropShade(0f, ny1, focus);
            for (int x = 0; x < cols; x++) {
                out.addVertex(matrix, x * w, y * h, 0).setColor(top);
                out.addVertex(matrix, x * w, (y + 1) * h, 0).setColor(bot);
                float nx1 = (x + 1f) / cols;
                top = backdropShade(nx1, ny0, focus);
                bot = backdropShade(nx1, ny1, focus);
                out.addVertex(matrix, (x + 1) * w, (y + 1) * h, 0).setColor(bot);
                out.addVertex(matrix, (x + 1) * w, y * h, 0).setColor(top);
            }
        }
        g.flush();
    }

    private static int backdropShade(float nx, float ny, float focus) {
        float leftVeil = 1f - InteractionMotion.smooth(Mth.clampedMap(nx, .40f, .78f, 0f, 1f));
        float verticalEdge = (float) Math.pow(Math.abs(ny - .5f) * 2f, 2.0);
        float alpha = focus * (24f + 168f * leftVeil + 32f * verticalEdge);
        return Mth.clamp(Math.round(alpha), 0, 224) << 24;
    }

    private Button railButton(int x, int y, int w, int h, String label, boolean enabled,
                              boolean primary, boolean tab, boolean selected, boolean accent, Runnable run) {
        Button b = Button.builder(Component.literal(label), v -> run.run())
                .bounds(x, y, w, h)
                .build(builder -> new RailButton(builder, primary, tab, selected, accent));
        b.active = enabled;
        return b;
    }

    private int wrapped(GuiGraphics g, int x, int y, int width, String text, int color) {
        return wrapped(g, x, y, width, Component.literal(text), color);
    }

    private int wrapped(GuiGraphics g, int x, int y, int width, Component text, int color) {
        for (var part : font.split(text, Math.max(40, width))) {
            g.drawString(font, part, x, y, color, false);
            y += 11;
        }
        return y;
    }

    private static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1, y1, x2, y1 + 1, color);
        g.fill(x1, y2 - 1, x2, y2, color);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, color);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, color);
    }

    private static int white(float a) {
        return 0xFFFFFF | (Math.round(Mth.clamp(a, 0f, 1f) * 255) << 24);
    }

    private static int black(float a) {
        return Math.round(Mth.clamp(a, 0f, 1f) * 255) << 24;
    }

    private static int tint(int rgb, float a) {
        return (rgb & 0xFFFFFF) | (Math.round(Mth.clamp(a, 0f, 1f) * 255) << 24);
    }
}
