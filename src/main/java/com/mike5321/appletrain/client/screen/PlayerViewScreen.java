package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.view.ClientViewState;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.gift.PlayerGiftService;
import com.mike5321.appletrain.game.view.PlayerViewService;
import com.mike5321.appletrain.network.PlayerInspectionView;
import com.mike5321.appletrain.network.PlayerInspectionView.Cue;
import com.mike5321.appletrain.network.PresentationView;
import com.mike5321.appletrain.network.ViewActionC2SPayload;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Left-anchored monochrome railway face-to-face inspection &amp; presentation screen
 * launched from Hold-F {@link PlayerInteractionScreen} ({@code RootSlot.VIEW}).
 */
public final class PlayerViewScreen extends Screen implements ClientViewState.Listener {
    public enum Mode {
        INSPECT,
        PRESENT,
        INCOMING
    }

    private static final int ALERT_RGB = 0xF5DEC0;
    private static final int OK_RGB = 0xCBE8C6;
    private static final int VISIBLE_CANDIDATES = 3;

    private record Candidate(
            String key,
            int kind,
            int slot,
            int sortPriority,
            String title,
            String categoryTag,
            String previewSummary,
            ItemStack icon,
            boolean accent,
            boolean enabled
    ) {}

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
            if (accent && !selected && active) {
                g.fill(x2 - 5, y1 + 3, x2 - 2, y1 + 6, tint(ALERT_RGB, .95f * a));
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
    private final UUID targetUuid;
    private final String targetUuidStr;
    private final InteractionMotion motion = new InteractionMotion(Util.getMillis(), 0);

    private Mode mode;
    private CompoundTag story = new CompoundTag();
    private final List<Candidate> candidates = new ArrayList<>();
    private String selectedCandidateKey = "";
    private int candidateScroll = 0;

    private float panelAlpha = 1f;
    private boolean sentOpenWatch;
    private long trackedViewRevision = -1;
    private int trackedInventoryHash;
    private boolean trackedLit;
    private boolean hadIncomingFromTarget;

    private String localNotice = "";
    private int localNoticeColor = OK_RGB;
    private long localNoticeUntil;

    private int panelX, panelY, panelW, panelH;

    public PlayerViewScreen(Player target) {
        super(Component.translatable("appletrain.gui.interaction.view.header"));
        this.target = target;
        this.targetUuid = target.getUUID();
        this.targetUuidStr = target.getStringUUID();
        this.story = ClientStateCache.story == null ? new CompoundTag() : ClientStateCache.story;
        PresentationView incoming = ClientViewState.incomingFrom(targetUuid);
        PresentationView outgoing = ClientViewState.outgoingTo(targetUuid);
        this.hadIncomingFromTarget = incoming != null;
        if (incoming != null) {
            this.mode = Mode.INCOMING;
        } else if (outgoing != null) {
            this.mode = Mode.PRESENT;
        } else {
            this.mode = Mode.INSPECT;
        }
        rebuildCandidates();
    }

    public static boolean hasProofForTarget(@Nullable CompoundTag card, String targetUuid) {
        if (card == null || card.isEmpty() || card.getBoolean("finished")
                || !card.contains("presentableProps", Tag.TAG_LIST)) {
            return false;
        }
        ListTag props = card.getList("presentableProps", Tag.TAG_COMPOUND);
        for (int i = 0; i < props.size(); i++) {
            CompoundTag p = props.getCompound(i);
            if (containsString(p, "proofPeers", targetUuid)) {
                return true;
            }
        }
        return false;
    }

    public static int countPresentableItems(@Nullable Player local, @Nullable CompoundTag card) {
        if (local == null) {
            return 1;
        }
        int count = 1; // Passenger calling card is always available
        Inventory inv = local.getInventory();
        int limit = PlayerGiftService.maxGiftSlot(local);
        boolean countedNote = false;
        for (int i = 0; i < limit; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (s.is(ModItems.STORY_PROP.get()) || s.is(ModItems.LETTER.get())) {
                count++;
            } else if (s.is(ModItems.NOTE.get()) && !countedNote) {
                countedNote = true;
                if (local.getData(ModAttachments.PLAYER_NOTE).isWritten()) {
                    count++;
                }
            }
        }
        return count;
    }

    public static void zoom(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov() && Minecraft.getInstance().screen instanceof PlayerViewScreen screen) {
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

    @Override
    public void onViewStateUpdated(String feedback) {
        if (feedback != null && !feedback.isBlank()) {
            boolean alert = feedback.contains("收回") || feedback.contains("受阻") || feedback.contains("无法")
                    || feedback.contains("失效") || feedback.contains("仅支持") || feedback.contains("尚无");
            postNotice(feedback, alert ? ALERT_RGB : OK_RGB);
        }
        PresentationView incomingNow = ClientViewState.incomingFrom(targetUuid);
        if (!hadIncomingFromTarget && incomingNow != null && mode != Mode.INCOMING) {
            mode = Mode.INCOMING;
        }
        hadIncomingFromTarget = incomingNow != null;
        rebuildCandidates();
        rebuildWidgets();
    }

    private void postNotice(String message, int rgb) {
        localNotice = message;
        localNoticeColor = rgb;
        localNoticeUntil = Util.getMillis() + 4200L;
    }

    private void computeLayout() {
        panelW = Math.min(328, Math.max(250, Math.round(width * 0.48f)));
        panelH = Math.min(320, Math.max(224, height - 20));
        panelX = Math.max(12, Math.round(width * 0.04f));
        panelY = Math.max(10, (height - panelH) / 2);
    }

    @Override
    protected void init() {
        computeLayout();
        if (!sentOpenWatch) {
            sentOpenWatch = true;
            PacketDistributor.sendToServer(new ViewActionC2SPayload(ViewActionC2SPayload.INSPECT_OPEN, targetUuid, -1));
        }
        Player local = ClientStateCache.getLocalPlayer();
        trackedViewRevision = ClientViewState.revision();
        trackedInventoryHash = local != null ? computeInventoryHash(local) : 0;
        trackedLit = local != null && RoleNameRenderer.hasEnoughLight(local);

        int left = panelX + 12;
        int span = panelW - 24;
        int bottom = panelY + panelH - 12;

        // Footer navigation buttons (identical positioning to PlayerTradeScreen & PlayerCommissionScreen)
        int backW = 78;
        int closeW = 54;
        addRenderableWidget(railButton(left, bottom - 20, backW, 20, "← 返回", true, false, false, false, false, () -> {
            if (minecraft != null) {
                minecraft.setScreen(new PlayerInteractionScreen(target, false));
            }
        }));
        addRenderableWidget(railButton(left + span - closeW, bottom - 20, closeW, 20, "关闭", true, false, false, false, false, this::onClose));

        // 3 Railway mode tabs: 01 检视对方 | 02 主动出示 | 03 对方出示
        PresentationView incoming = ClientViewState.incomingFrom(targetUuid);
        PresentationView outgoing = ClientViewState.outgoingTo(targetUuid);
        int tabY = panelY + 46;
        int gap = 3;
        int tabW = (span - gap * 2) / 3;
        int lastTabW = span - (tabW + gap) * 2;

        addRenderableWidget(railButton(left, tabY, tabW, 18, "01 检视对方", mode != Mode.INSPECT,
                false, true, mode == Mode.INSPECT, false, () -> {
                    mode = Mode.INSPECT;
                    rebuildWidgets();
                }));
        String presentTabLabel = outgoing != null ? "02 出示中" : "02 主动出示";
        addRenderableWidget(railButton(left + tabW + gap, tabY, tabW, 18, presentTabLabel, mode != Mode.PRESENT,
                false, true, mode == Mode.PRESENT, outgoing != null || hasProofForTarget(story, targetUuidStr), () -> {
                    mode = Mode.PRESENT;
                    rebuildCandidates();
                    rebuildWidgets();
                }));
        String incomingTabLabel = incoming != null ? "03 对方出示 ●" : "03 对方出示";
        addRenderableWidget(railButton(left + (tabW + gap) * 2, tabY, lastTabW, 18, incomingTabLabel, mode != Mode.INCOMING,
                false, true, mode == Mode.INCOMING, incoming != null, () -> {
                    mode = Mode.INCOMING;
                    rebuildWidgets();
                }));

        if (mode == Mode.INSPECT) {
            initInspectControls(left, span, bottom, incoming, outgoing);
        } else if (mode == Mode.PRESENT) {
            initPresentControls(left, span, bottom, outgoing);
        } else {
            initIncomingControls(left, span, bottom, outgoing);
        }
    }

    private void initInspectControls(int left, int span, int bottom,
                                     @Nullable PresentationView incoming, @Nullable PresentationView outgoing) {
        int btnY = bottom - 44;
        if (incoming != null) {
            boolean lit = isViewerLit();
            String label = lit
                    ? "查阅对方出示：「" + font.plainSubstrByWidth(incoming.title(), Math.max(48, span - 110)) + "」"
                    : "查阅对方出示（当前暗处受限）";
            addRenderableWidget(railButton(left, btnY, span, 19, label, true, true, false, false, true, () -> {
                mode = Mode.INCOMING;
                rebuildWidgets();
            }));
        } else if (outgoing != null) {
            int retractW = 84;
            addRenderableWidget(railButton(left, btnY, span - retractW - 4, 19,
                    "管理出示：「" + font.plainSubstrByWidth(outgoing.title(), Math.max(40, span - retractW - 84)) + "」",
                    true, false, false, false, true, () -> {
                        mode = Mode.PRESENT;
                        rebuildWidgets();
                    }));
            addRenderableWidget(railButton(left + span - retractW, btnY, retractW, 19, "收回出示",
                    true, true, false, false, false, this::sendRetract));
        } else {
            addRenderableWidget(railButton(left, btnY, span, 19, "主动出示名片 / 信件 / 便条 / 证明物 →",
                    true, false, false, false, hasProofForTarget(story, targetUuidStr), () -> {
                        mode = Mode.PRESENT;
                        rebuildCandidates();
                        rebuildWidgets();
                    }));
        }
    }

    private void initPresentControls(int left, int span, int bottom, @Nullable PresentationView outgoing) {
        int listTop = panelY + 70;
        int rowStep = 21;
        boolean needPager = candidates.size() > VISIBLE_CANDIDATES;
        int rowW = needPager ? span - 22 : span;

        int visible = Math.min(VISIBLE_CANDIDATES, Math.max(0, candidates.size() - candidateScroll));
        for (int i = 0; i < visible; i++) {
            Candidate c = candidates.get(candidateScroll + i);
            boolean isSelected = c.key().equals(selectedCandidateKey);
            boolean isLive = isCandidateCurrentlyPresented(c, outgoing);
            String prefix = isLive ? "● " : "";
            String tagSuffix = " [" + c.categoryTag() + "]";
            int maxTitleW = Math.max(48, rowW - font.width(prefix + tagSuffix) - 16);
            String rowText = prefix + font.plainSubstrByWidth(c.title(), maxTitleW) + tagSuffix;
            addRenderableWidget(railButton(left, listTop + i * rowStep, rowW, 19, rowText,
                    true, false, false, isSelected, c.accent() || isLive, () -> {
                        selectedCandidateKey = c.key();
                        rebuildWidgets();
                    }));
        }
        if (needPager) {
            int pagerX = left + span - 18;
            addRenderableWidget(railButton(pagerX, listTop, 18, 29, "▲",
                    candidateScroll > 0, false, false, false, false, () -> {
                        candidateScroll = Math.max(0, candidateScroll - 1);
                        rebuildWidgets();
                    }));
            addRenderableWidget(railButton(pagerX, listTop + 32, 18, 29, "▼",
                    candidateScroll + VISIBLE_CANDIDATES < candidates.size(), false, false, false, false, () -> {
                        candidateScroll = Math.min(Math.max(0, candidates.size() - VISIBLE_CANDIDATES), candidateScroll + 1);
                        rebuildWidgets();
                    }));
        }

        Candidate selected = findSelectedCandidate();
        int btnY = bottom - 44;
        boolean selectedIsLive = selected != null && isCandidateCurrentlyPresented(selected, outgoing);
        if (outgoing != null && !selectedIsLive) {
            int retractW = 76;
            boolean canSend = selected != null && selected.enabled();
            addRenderableWidget(railButton(left, btnY, span - retractW - 4, 19, "切换当面出示",
                    canSend, true, false, false, false, () -> presentCandidate(selected)));
            addRenderableWidget(railButton(left + span - retractW, btnY, retractW, 19, "收回出示",
                    true, false, false, false, false, this::sendRetract));
        } else if (selectedIsLive) {
            addRenderableWidget(railButton(left, btnY, span, 19, "收回当前出示",
                    true, true, false, false, false, this::sendRetract));
        } else {
            boolean canSend = selected != null && selected.enabled();
            String label = selected == null ? "暂无可出示项"
                    : !selected.enabled() ? "请先在便条上写字后再出示"
                    : "当面出示（不移交所有权）";
            addRenderableWidget(railButton(left, btnY, span, 19, label,
                    canSend, true, false, false, false, () -> presentCandidate(selected)));
        }
    }

    private void initIncomingControls(int left, int span, int bottom, @Nullable PresentationView outgoing) {
        int btnY = bottom - 44;
        if (outgoing != null) {
            int retractW = 82;
            addRenderableWidget(railButton(left, btnY, span - retractW - 4, 19, "回礼 / 更换我方出示 →",
                    true, false, false, false, false, () -> {
                        mode = Mode.PRESENT;
                        rebuildWidgets();
                    }));
            addRenderableWidget(railButton(left + span - retractW, btnY, retractW, 19, "收回我方",
                    true, false, false, false, false, this::sendRetract));
        } else {
            addRenderableWidget(railButton(left, btnY, span, 19, "向对方回示名片或证明物 →",
                    true, false, false, false, hasProofForTarget(story, targetUuidStr), () -> {
                        mode = Mode.PRESENT;
                        rebuildCandidates();
                        rebuildWidgets();
                    }));
        }
    }

    private boolean isCandidateCurrentlyPresented(Candidate c, @Nullable PresentationView outgoing) {
        if (outgoing == null || outgoing.kind() != c.kind()) {
            return false;
        }
        if (c.kind() == PresentationView.KIND_CARD) {
            return true;
        }
        return outgoing.sourceSlot() == c.slot();
    }

    private void presentCandidate(@Nullable Candidate candidate) {
        if (candidate == null || !candidate.enabled()) {
            return;
        }
        if (candidate.kind() == PresentationView.KIND_CARD) {
            PacketDistributor.sendToServer(new ViewActionC2SPayload(ViewActionC2SPayload.PRESENT_CARD, targetUuid, -1));
        } else {
            PacketDistributor.sendToServer(new ViewActionC2SPayload(ViewActionC2SPayload.PRESENT_SLOT, targetUuid, candidate.slot()));
        }
    }

    private void sendRetract() {
        PacketDistributor.sendToServer(new ViewActionC2SPayload(ViewActionC2SPayload.RETRACT, targetUuid, -1));
    }

    private void rebuildCandidates() {
        candidates.clear();
        Player local = ClientStateCache.getLocalPlayer();
        story = ClientStateCache.story == null ? new CompoundTag() : ClientStateCache.story;

        // 1. Passenger calling card (always available; uses Baiyu card metadata when dealt)
        if (!story.getBoolean("finished") && story.contains("cardPreview", Tag.TAG_COMPOUND)) {
            CompoundTag cp = story.getCompound("cardPreview");
            String job = cp.getString("job");
            String name = cp.getString("name");
            int room = cp.getInt("room");
            String action = cp.getString("action");
            String opening = cp.getString("opening");
            candidates.add(new Candidate(
                    "card.baiyu",
                    PresentationView.KIND_CARD,
                    -1,
                    10,
                    job + " · " + name + " 的名片",
                    "乘客名片",
                    "展示 " + room + " 号房 · " + job + " " + name + "（#" + action + "）与开场自述：“" + opening + "”。不公开私密心愿。",
                    ItemStack.EMPTY,
                    false,
                    true
            ));
        } else {
            String selfName = local != null ? local.getDisplayName().getString() : "旅客";
            candidates.add(new Candidate(
                    "card.general",
                    PresentationView.KIND_CARD,
                    -1,
                    10,
                    selfName + " 的随车名片",
                    "随车名片",
                    "向对方当面展示你的旅客署名与同行问候，离开 5 格或遮挡视线自动收回。",
                    ItemStack.EMPTY,
                    false,
                    true
            ));
        }

        if (local == null) {
            clampCandidateSelection();
            return;
        }

        Inventory inv = local.getInventory();
        int maxSlot = PlayerGiftService.maxGiftSlot(local);
        ListTag propMetaList = !story.getBoolean("finished") && story.contains("presentableProps", Tag.TAG_LIST)
                ? story.getList("presentableProps", Tag.TAG_COMPOUND)
                : new ListTag();

        List<Candidate> itemCandidates = new ArrayList<>();
        boolean addedNote = false;
        for (int slot = 0; slot < maxSlot; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty()) continue;

            if (stack.is(ModItems.STORY_PROP.get())) {
                int source = extractPropSource(stack);
                CompoundTag meta = findPropMeta(propMetaList, source);
                String propName = meta != null && !meta.getString("name").isBlank()
                        ? meta.getString("name")
                        : stack.getHoverName().getString();
                int count = meta != null && meta.getInt("count") > 0 ? meta.getInt("count") : stack.getCount();
                String title = count > 1 ? propName + " ×" + count : propName;
                boolean isProofForPeer = meta != null && containsString(meta, "proofPeers", targetUuidStr);
                String proofTitles = meta != null ? meta.getString("proofTitles") : "";
                boolean transferred = meta != null && !meta.getBoolean("ownProp");
                boolean sameScene = meta != null && containsString(meta, "sameScenePeers", targetUuidStr);

                String categoryTag;
                int priority;
                boolean accent;
                StringBuilder summary = new StringBuilder();
                if (isProofForPeer || !proofTitles.isBlank()) {
                    categoryTag = "核验凭据";
                    priority = 0;
                    accent = true;
                    summary.append("✓ 白榆账本在场核验凭据（可用于「").append(proofTitles).append("」）。当面出示即可核验，无需交出所有权。");
                } else if (transferred) {
                    categoryTag = "流转凭证";
                    priority = 1;
                    accent = true;
                    summary.append("已登记在册的流转物件（原属 ").append(meta.getString("originRole"))
                            .append("）。当面展示核验，不移交归属。");
                } else if (sameScene) {
                    categoryTag = "同案证物";
                    priority = 2;
                    accent = true;
                    summary.append("与《").append(meta.getString("sceneTitle"))
                            .append("》相关的随身物件。当面出示供对方核对，物件仍留在你手中。");
                } else {
                    categoryTag = "职业道具";
                    priority = 4;
                    accent = false;
                    summary.append("当面出示随身剧情物件「").append(propName).append("」，不发生交割，离开 5 格或遮挡视线立即收回。");
                }

                ItemStack cleanIcon = stack.copyWithCount(Math.min(count, 64));
                cleanIcon.remove(DataComponents.CUSTOM_DATA);
                cleanIcon.remove(DataComponents.LORE);
                itemCandidates.add(new Candidate(
                        "prop.slot." + slot,
                        PresentationView.KIND_STORY_PROP,
                        slot,
                        priority,
                        title,
                        categoryTag,
                        summary.toString(),
                        cleanIcon,
                        accent,
                        true
                ));
            } else if (stack.is(ModItems.LETTER.get())) {
                String title = stack.getHoverName().getString();
                String firstLine = extractFirstLoreLine(stack);
                String summary = firstLine.isBlank()
                        ? "当面展开这封随身信件供对方阅览，信件仍保留在你的行囊中。"
                        : "信文摘录：“" + firstLine + "” · 当面展开阅览，不移交信件。";
                ItemStack cleanIcon = stack.copyWithCount(1);
                cleanIcon.remove(DataComponents.LORE);
                itemCandidates.add(new Candidate(
                        "letter.slot." + slot,
                        PresentationView.KIND_LETTER,
                        slot,
                        12,
                        title,
                        "随身信件",
                        summary,
                        cleanIcon,
                        false,
                        true
                ));
            } else if (stack.is(ModItems.NOTE.get()) && !addedNote) {
                addedNote = true;
                PlayerNoteState note = local.getData(ModAttachments.PLAYER_NOTE);
                boolean written = note.isWritten();
                String summary;
                if (written) {
                    String preview = firstWrittenNoteLine(note.getLines());
                    summary = "手写内容：“" + preview + "” · 当面递看原稿（无需钉上墙，也不移交便条）。";
                } else {
                    summary = "便条当前空白。请先手持便条潜行右键写下字句，再向对方当面出示。";
                }
                itemCandidates.add(new Candidate(
                        "note.slot." + slot,
                        PresentationView.KIND_NOTE,
                        slot,
                        written ? 11 : 20,
                        written ? "手写便条" : "空白便条",
                        written ? "手写便条" : "未书写",
                        summary,
                        new ItemStack(ModItems.NOTE.get()),
                        false,
                        written
                ));
            }
        }

        itemCandidates.sort(Comparator.comparingInt(Candidate::sortPriority).thenComparingInt(Candidate::slot));
        // Put high-priority story proofs before calling card so proof verification is one click away
        List<Candidate> urgentProofs = itemCandidates.stream().filter(c -> c.sortPriority() <= 2).toList();
        List<Candidate> others = itemCandidates.stream().filter(c -> c.sortPriority() > 2).toList();
        Candidate cardCandidate = candidates.getFirst();
        candidates.clear();
        candidates.addAll(urgentProofs);
        candidates.add(cardCandidate);
        candidates.addAll(others);

        clampCandidateSelection();
    }

    private void clampCandidateSelection() {
        if (candidates.isEmpty()) {
            selectedCandidateKey = "";
            candidateScroll = 0;
            return;
        }
        PresentationView outgoing = ClientViewState.outgoingTo(targetUuid);
        if (selectedCandidateKey.isEmpty() || findSelectedCandidate() == null) {
            Candidate liveMatch = null;
            if (outgoing != null) {
                for (Candidate c : candidates) {
                    if (isCandidateCurrentlyPresented(c, outgoing)) {
                        liveMatch = c;
                        break;
                    }
                }
            }
            selectedCandidateKey = (liveMatch != null ? liveMatch : candidates.getFirst()).key();
        }
        int idx = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (candidates.get(i).key().equals(selectedCandidateKey)) {
                idx = i;
                break;
            }
        }
        if (candidates.size() <= VISIBLE_CANDIDATES) {
            candidateScroll = 0;
        } else {
            if (idx < candidateScroll) {
                candidateScroll = idx;
            } else if (idx >= candidateScroll + VISIBLE_CANDIDATES) {
                candidateScroll = idx - VISIBLE_CANDIDATES + 1;
            }
            candidateScroll = Mth.clamp(candidateScroll, 0, candidates.size() - VISIBLE_CANDIDATES);
        }
    }

    private @Nullable Candidate findSelectedCandidate() {
        for (Candidate c : candidates) {
            if (c.key().equals(selectedCandidateKey)) {
                return c;
            }
        }
        return candidates.isEmpty() ? null : candidates.getFirst();
    }

    private static int extractPropSource(ItemStack stack) {
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) return 0;
        return custom.copyTag().getInt("source");
    }

    private static @Nullable CompoundTag findPropMeta(ListTag list, int source) {
        if (source <= 0) return null;
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            if (t.getInt("source") == source) {
                return t;
            }
        }
        return null;
    }

    private static boolean containsString(CompoundTag tag, String key, String needle) {
        if (!tag.contains(key, Tag.TAG_LIST)) return false;
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            if (needle.equals(list.getString(i))) {
                return true;
            }
        }
        return false;
    }

    private static String extractFirstLoreLine(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return "";
        for (Component c : lore.lines()) {
            String s = c.getString().strip();
            if (!s.isEmpty()) return s;
        }
        return "";
    }

    private static String firstWrittenNoteLine(String[] lines) {
        for (String line : lines) {
            if (line != null && !line.isBlank()) {
                return line.strip();
            }
        }
        return "";
    }

    private boolean isViewerLit() {
        Player viewer = ClientStateCache.getLocalPlayer();
        return viewer != null && RoleNameRenderer.hasEnoughLight(viewer);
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
        int invHash = computeInventoryHash(player);
        boolean litNow = RoleNameRenderer.hasEnoughLight(player);
        boolean changed = story != ClientStateCache.story
                || trackedViewRevision != ClientViewState.revision()
                || trackedInventoryHash != invHash
                || trackedLit != litNow;
        if (changed) {
            trackedViewRevision = ClientViewState.revision();
            trackedInventoryHash = invHash;
            trackedLit = litNow;
            rebuildCandidates();
            rebuildWidgets();
        }
    }

    @Override
    public void removed() {
        if (sentOpenWatch && minecraft != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(new ViewActionC2SPayload(ViewActionC2SPayload.INSPECT_CLOSE, targetUuid, -1));
        }
        ClientViewState.clearInspection();
    }

    @Override
    public void onClose() {
        motion.close(Util.getMillis());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (motion.closing()) {
            return true;
        }
        if (mode == Mode.PRESENT && candidates.size() > VISIBLE_CANDIDATES) {
            if (scrollY > 0 && candidateScroll > 0) {
                candidateScroll--;
                rebuildWidgets();
                return true;
            }
            if (scrollY < 0 && candidateScroll + VISIBLE_CANDIDATES < candidates.size()) {
                candidateScroll++;
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (motion.closing()) {
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (minecraft != null) {
                minecraft.setScreen(new PlayerInteractionScreen(target, false));
            }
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
            if (minecraft != null) {
                minecraft.setScreen(new PlayerInteractionScreen(target, false));
            } else {
                onClose();
            }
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

        // Main monochrome railway panel surface
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, black(.76f * a));
        outline(g, panelX, panelY, panelX + panelW, panelY + panelH, white(.24f * a));
        g.fill(panelX, panelY, panelX + panelW, panelY + 2, white(.86f * a));

        boolean lit = isViewerLit();
        String heading = switch (mode) {
            case INSPECT -> "面对面检视";
            case PRESENT -> "当面出示";
            case INCOMING -> "对方出示";
        };
        g.drawString(font, Component.literal(heading).withStyle(ChatFormatting.BOLD), left, panelY + 10, white(a), false);

        String lightMeta = lit ? "视线清晰 · 5 格内" : "暗处遮蔽";
        g.drawString(font, lightMeta, left + span - font.width(lightMeta), panelY + 10,
                lit ? white(.78f * a) : tint(ALERT_RGB, .96f * a), false);

        // Target line + public role badge (strictly masked in darkness)
        String targetName = lit ? target.getDisplayName().getString() : "???";
        String badge = PlayerInteractionScreen.resolveBadge(target);
        String targetLine = "对象：" + targetName;
        if (badge != null && !badge.isBlank()) {
            int maxBadgeW = Math.min(120, span / 2);
            String clippedBadge = font.plainSubstrByWidth(badge, maxBadgeW);
            g.drawString(font, clippedBadge, left + span - font.width(clippedBadge), panelY + 26, white(.66f * a), false);
            g.drawString(font, font.plainSubstrByWidth(targetLine, span - font.width(clippedBadge) - 8),
                    left, panelY + 26, white(.86f * a), false);
        } else {
            g.drawString(font, font.plainSubstrByWidth(targetLine, span), left, panelY + 26, white(.86f * a), false);
        }
        g.fill(left, panelY + 39, left + span, panelY + 40, white(.24f * a));

        if (mode == Mode.INSPECT) {
            renderInspectBody(g, left, span, bottom, lit, a);
        } else if (mode == Mode.PRESENT) {
            renderPresentBody(g, left, span, bottom, a);
        } else {
            renderIncomingBody(g, left, span, bottom, lit, a);
        }

        renderNoticeBar(g, left, span, now, a);
    }

    private void renderInspectBody(GuiGraphics g, int left, int span, int bottom, boolean clientLit, float a) {
        PlayerInspectionView snap = resolveInspectionSnapshot(clientLit);
        boolean lit = clientLit && snap.lit();
        int y = panelY + 70;
        int bodyBottom = bottom - 50;

        if (!lit) {
            g.fill(left, y, left + span, bodyBottom, black(.42f * a));
            outline(g, left, y, left + span, bodyBottom, white(.20f * a));
            g.fill(left, y, left + 2, bodyBottom, tint(ALERT_RGB, a));

            int tx = left + 10;
            int tw = span - 20;
            int ty = y + 10;
            ty = wrapped(g, tx, ty, tw, Component.literal("光线昏暗 · 外显信息已遮蔽").withStyle(ChatFormatting.BOLD),
                    tint(ALERT_RGB, a)) + 6;
            ty = wrapped(g, tx, ty, tw, "公开名牌：???（暗处无法辨认）", white(.74f * a)) + 3;
            ty = wrapped(g, tx, ty, tw, "手持物件：???（暗处无法看清）", white(.74f * a)) + 3;
            ty = wrapped(g, tx, ty, tw, "外显神态：???（暗处无法观察）", white(.74f * a)) + 6;
            if (ty + 11 < bodyBottom - 4) {
                wrapped(g, tx, ty, tw, "当前位置照明不足或正值停电，移步有灯光处即可看清对方名牌、手持物与生理状态。", white(.60f * a));
            }
            return;
        }

        // Card 1: Public nameplate & held items
        int idCardH = snap.offHand().isEmpty() ? 52 : 66;
        int idBottom = Math.min(y + idCardH, bodyBottom - 46);
        g.fill(left, y, left + span, idBottom, black(.38f * a));
        outline(g, left, y, left + span, idBottom, white(.20f * a));
        g.fill(left, y, left + 2, idBottom, white(.90f * a));

        int tx = left + 9;
        int tw = span - 18;
        String badgeText = snap.roleBadge().isBlank() ? "未佩戴职业名牌" : snap.roleBadge();
        g.drawString(font, "公开名牌", tx, y + 7, white(.64f * a), false);
        g.drawString(font, font.plainSubstrByWidth(badgeText, Math.max(40, tw - 54)), tx + 54, y + 7,
                snap.roleBadge().isBlank() ? white(.74f * a) : tint(ALERT_RGB, .96f * a), false);

        g.drawString(font, "主手所持", tx, y + 23, white(.64f * a), false);
        if (snap.mainHand().isEmpty()) {
            g.drawString(font, "空手（无外显手持物）", tx + 54, y + 23, white(.82f * a), false);
        } else {
            renderInlineItem(g, snap.mainHand(), tx + 52, y + 19);
            String handText = formatHeldStack(snap.mainHand());
            g.drawString(font, font.plainSubstrByWidth(handText, Math.max(36, tw - 70)), tx + 69, y + 23, white(.96f * a), false);
        }

        if (!snap.offHand().isEmpty() && idBottom - y >= 62) {
            g.drawString(font, "副手所持", tx, y + 38, white(.64f * a), false);
            renderInlineItem(g, snap.offHand(), tx + 52, y + 34);
            String offText = formatHeldStack(snap.offHand());
            g.drawString(font, font.plainSubstrByWidth(offText, Math.max(36, tw - 70)), tx + 69, y + 38, white(.90f * a), false);
        }

        // Card 2: Observable physiological cues
        int stateTop = idBottom + 6;
        if (bodyBottom - stateTop < 30) {
            return;
        }
        List<Cue> cues = snap.cues();
        int maxSeverity = cues.stream().mapToInt(Cue::severity).max().orElse(PlayerInspectionView.SEVERITY_CALM);
        int barColor = maxSeverity >= PlayerInspectionView.SEVERITY_ALERT ? tint(ALERT_RGB, a)
                : maxSeverity == PlayerInspectionView.SEVERITY_NOTICE ? white(.92f * a)
                : tint(OK_RGB, .94f * a);

        g.fill(left, stateTop, left + span, bodyBottom, black(.38f * a));
        outline(g, left, stateTop, left + span, bodyBottom, white(.20f * a));
        g.fill(left, stateTop, left + 2, bodyBottom, barColor);

        int sy = stateTop + 6;
        g.drawString(font, "外显生理与神态", tx, sy, white(.66f * a), false);
        sy += 13;
        for (Cue cue : cues) {
            if (sy + 11 > bodyBottom - 3) break;
            int cueColor = cue.severity() >= PlayerInspectionView.SEVERITY_ALERT ? tint(ALERT_RGB, a)
                    : cue.severity() == PlayerInspectionView.SEVERITY_NOTICE ? white(.96f * a)
                    : tint(OK_RGB, .96f * a);
            String line = "【" + cue.tag() + "】" + cue.detail();
            sy = wrapped(g, tx, sy, tw, line, cueColor) + 2;
        }
    }

    private void renderPresentBody(GuiGraphics g, int left, int span, int bottom, float a) {
        int listHeight = Math.min(VISIBLE_CANDIDATES, Math.max(1, candidates.size())) * 21;
        int previewTop = panelY + 70 + Math.max(63, listHeight) + 4;
        int previewBottom = bottom - 50;
        if (previewBottom - previewTop < 28) {
            return;
        }

        Candidate selected = findSelectedCandidate();
        PresentationView outgoing = ClientViewState.outgoingTo(targetUuid);
        boolean isLive = selected != null && isCandidateCurrentlyPresented(selected, outgoing);

        g.fill(left, previewTop, left + span, previewBottom, black(.38f * a));
        outline(g, left, previewTop, left + span, previewBottom, white(.20f * a));
        g.fill(left, previewTop, left + 2, previewBottom,
                isLive ? tint(OK_RGB, a) : (selected != null && selected.accent() ? tint(ALERT_RGB, a) : white(.76f * a)));

        int tx = left + 9;
        int tw = span - 18;
        int ty = previewTop + 6;

        if (selected == null) {
            wrapped(g, tx, ty, tw, "暂无可出示的物件。", white(.76f * a));
            return;
        }

        if (!selected.icon().isEmpty()) {
            renderInlineItem(g, selected.icon(), tx, ty - 2);
            String head = (isLive ? "● 展示中 · " : "") + selected.title();
            g.drawString(font, font.plainSubstrByWidth(head, Math.max(40, tw - 18)), tx + 17, ty,
                    isLive ? tint(OK_RGB, a) : white(a), false);
        } else {
            String head = (isLive ? "● 展示中 · " : "") + selected.title();
            g.drawString(font, font.plainSubstrByWidth(head, tw), tx, ty,
                    isLive ? tint(OK_RGB, a) : white(a), false);
        }
        ty += 13;

        if (ty + 10 <= previewBottom - 3) {
            ty = wrapped(g, tx, ty, tw, selected.previewSummary(), white(.84f * a)) + 2;
        }
        if (ty + 10 <= previewBottom - 2) {
            String ruleHint = isLive
                    ? "对方长按 F →「查看」即可阅览；离开 5 格或遮挡视线将立即收回。"
                    : "仅当面展示，不交出所有权；离开 5 格或遮挡视线立即自动收回。";
            wrapped(g, tx, ty, tw, ruleHint, isLive ? tint(OK_RGB, .88f * a) : white(.60f * a));
        }
    }

    private void renderIncomingBody(GuiGraphics g, int left, int span, int bottom, boolean lit, float a) {
        int cardTop = panelY + 70;
        int cardBottom = bottom - 50;
        PresentationView incoming = ClientViewState.incomingFrom(targetUuid);

        g.fill(left, cardTop, left + span, cardBottom, black(.42f * a));
        outline(g, left, cardTop, left + span, cardBottom, white(.22f * a));

        int tx = left + 10;
        int tw = span - 20;
        int ty = cardTop + 8;

        if (incoming == null) {
            g.fill(left, cardTop, left + 2, cardBottom, white(.52f * a));
            ty = wrapped(g, tx, ty, tw, Component.literal("对方当前未出示物件").withStyle(ChatFormatting.BOLD), white(.90f * a)) + 5;
            ty = wrapped(g, tx, ty, tw, "当对方向你当面出示名片、信件、手写便条或白榆剧情证明物（如无尾鱼船票、扣薪单等）时，内容将实时呈现在此处。",
                    white(.76f * a)) + 5;
            if (ty + 11 < cardBottom - 4) {
                wrapped(g, tx, ty, tw, "一旦任一方离开 5 格、视线被门墙遮挡或对方主动收回，此视图会立即清空关闭。", white(.60f * a));
            }
            return;
        }

        if (!lit) {
            g.fill(left, cardTop, left + 2, cardBottom, tint(ALERT_RGB, a));
            ty = wrapped(g, tx, ty, tw, Component.literal("光线昏暗 · 无法看清出示内容").withStyle(ChatFormatting.BOLD),
                    tint(ALERT_RGB, a)) + 5;
            wrapped(g, tx, ty, tw, "对方正在向你出示物件，但当前光线不足，无法辨认上面的字迹与印记。请移步灯光处阅览。", white(.78f * a));
            return;
        }

        g.fill(left, cardTop, left + 2, cardBottom, tint(ALERT_RGB, a));

        // Category pill + title
        String cat = "【" + incoming.categoryTag() + "】";
        if (!incoming.icon().isEmpty()) {
            renderInlineItem(g, incoming.icon(), tx, ty - 2);
            g.drawString(font, Component.literal(font.plainSubstrByWidth(cat + incoming.title(), Math.max(40, tw - 18)))
                    .withStyle(ChatFormatting.BOLD), tx + 17, ty, tint(ALERT_RGB, a), false);
        } else {
            g.drawString(font, Component.literal(font.plainSubstrByWidth(cat + incoming.title(), tw))
                    .withStyle(ChatFormatting.BOLD), tx, ty, tint(ALERT_RGB, a), false);
        }
        ty += 13;

        if (!incoming.subtitle().isBlank() && ty + 10 < cardBottom - 16) {
            ty = wrapped(g, tx, ty, tw, incoming.subtitle(), white(.72f * a)) + 2;
        }
        g.fill(tx, ty, tx + tw, ty + 1, white(.20f * a));
        ty += 5;

        int contentFloor = cardBottom - 18;
        for (String line : incoming.lines()) {
            if (ty + 10 > contentFloor) break;
            ty = wrapped(g, tx, ty, tw, line, white(.92f * a)) + 2;
        }

        if (!incoming.verificationLine().isBlank() && cardBottom - 14 > ty - 2) {
            g.drawString(font, font.plainSubstrByWidth(incoming.verificationLine(), tw),
                    tx, cardBottom - 13, tint(OK_RGB, .94f * a), false);
        }
    }

    private PlayerInspectionView resolveInspectionSnapshot(boolean clientLit) {
        if (!clientLit) {
            return PlayerInspectionView.obscured(targetUuid);
        }
        PlayerInspectionView synced = ClientViewState.inspectionFor(targetUuid);
        if (synced != null) {
            return synced;
        }
        // First-frame client fallback before the 1-tick server snapshot arrives
        String badge = PlayerInteractionScreen.resolveBadge(target);
        ItemStack main = PlayerViewService.sanitizeVisibleHeldItem(target.getMainHandItem());
        ItemStack off = PlayerViewService.sanitizeVisibleHeldItem(target.getOffhandItem());
        List<Cue> cues = new ArrayList<>(3);
        PlayerDownedState downed = target.getData(ModAttachments.PLAYER_DOWNED);
        if (downed.isWeak() || downed.isRising()) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "虚弱初醒",
                    "刚被救起不久，气息微弱、步伐虚浮，尚在恢复。"));
        }
        float ratio = GameFunctions.getPlayerStaminaRatio(target);
        if (GameFunctions.isPlayerInExhaustionPenaltyZone(target)) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_ALERT, "力竭气喘",
                    "胸口剧烈起伏，急促喘息并伴随阵阵力竭咳嗽。"));
        } else if (ratio < GameConstants.SPRINT_PANT_THRESHOLD_RATIO) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_NOTICE, "呼吸急促",
                    "刚疾跑过，正在大口喘气平复呼吸。"));
        }
        if (cues.isEmpty()) {
            cues.add(new Cue(PlayerInspectionView.SEVERITY_CALM, "正在观察",
                    "正在核对对方当前体征与状态…"));
        }
        return new PlayerInspectionView(
                targetUuid,
                true,
                target.getDisplayName().getString(),
                badge == null ? "" : badge,
                main,
                off,
                List.copyOf(cues)
        );
    }

    private static String formatHeldStack(ItemStack stack) {
        String name = stack.getHoverName().getString();
        return stack.getCount() > 1 ? name + " ×" + stack.getCount() : name;
    }

    private void renderInlineItem(GuiGraphics g, ItemStack stack, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.82f, 0.82f, 1f);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private void renderNoticeBar(GuiGraphics g, int left, int span, long now, float a) {
        if (localNotice.isEmpty() || now >= localNoticeUntil) {
            return;
        }
        int barY = panelY + panelH + 4;
        if (barY + 18 > height) {
            barY = Math.max(4, panelY - 20);
        }
        List<FormattedCharSequence> lines = font.split(Component.literal(localNotice), Math.max(60, span));
        int h = Math.min(2, lines.size()) * 11 + 6;
        g.fill(panelX, barY, panelX + panelW, barY + h, black(.86f * a));
        g.fill(panelX, barY, panelX + 2, barY + h, tint(localNoticeColor, a));
        int ly = barY + 3;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.drawString(font, lines.get(i), panelX + 8, ly, tint(localNoticeColor, a), false);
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

    private static int computeInventoryHash(Player player) {
        Inventory inv = player.getInventory();
        int limit = PlayerGiftService.maxGiftSlot(player);
        int hash = inv.selected * 31 + limit;
        for (int i = 0; i < limit; i++) {
            ItemStack s = inv.getItem(i);
            hash = 31 * hash + (s.isEmpty() ? 0 : ItemStack.hashItemAndComponents(s) * 31 + s.getCount());
        }
        PlayerNoteState note = player.getData(ModAttachments.PLAYER_NOTE);
        hash = 31 * hash + (note.isWritten() ? 1 : 0);
        for (String line : note.getLines()) {
            hash = 31 * hash + Objects.hashCode(line);
        }
        return hash;
    }

    private static int white(float a) {
        return 0xFFFFFF | (Math.round(Mth.clamp(a, 0f, 1f) * 255) << 24);
    }

    private static int black(float a) {
        return Math.round(Mth.clamp(a, 0f, 1f) * 255) << 24;
    }

    private static int tint(int rgb, float a) {
        return (rgb & 0xFFFFFF) | (Math.round(Mth.clamp(a, 0f, 1f) * 245 + 10 * Mth.clamp(a, 0f, 1f)) << 24);
    }
}
