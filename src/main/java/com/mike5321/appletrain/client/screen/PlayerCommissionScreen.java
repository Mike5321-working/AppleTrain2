package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.network.PlayerCommissionActionPayload;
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
import net.minecraft.nbt.ListTag;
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
 * Left-anchored monochrome railway face-to-face commission screen
 * launched from the hold-F {@link PlayerInteractionScreen}.
 */
public final class PlayerCommissionScreen extends Screen {
    private enum Mode {
        PAIR,
        CREATE,
        ALL
    }

    private static final int ALERT_RGB = 0xF5DEC0;
    private static final int OK_RGB = 0xCBE8C6;

    private static final int KIND_RELAY = 0;
    private static final int KIND_ESCORT = 1;
    private static final int KIND_PROXY = 2;
    private static final int KIND_SHIFT = 3;
    private static final int KIND_REPAIR = 4;

    private static final int COND_VERIFY = 0;
    private static final int COND_MEET_SUBJECT = 1;
    private static final int COND_ESCORT_FOLLOW = 2;
    private static final int COND_REPAIR_PACT = 3;

    private static final int STATUS_PROPOSED = 0;
    private static final int STATUS_ACTIVE = 1;
    private static final int STATUS_SUBMITTED = 2;

    private static final String[] KIND_LABELS = {"托话", "护送", "代理", "换班", "抢修"};
    private static final String[] COND_LABELS = {"面对面验收", "会面指定人", "同行护送", "抢修担保"};
    private static final String[][] KIND_PRESETS = {
            {"代为转达口信：人已平安", "代向对方致一句无声的道歉", "代传新年祝福并回报答复"},
            {"陪同前往餐车会面并交接", "护送回房并确认安全抵达", "同行照应直至会面结束"},
            {"代转站牌或信件并回报", "代送最后一支血清至接头人", "代递手稿或照看花圃栽种"},
            {"替我守铺换班赴约", "顶岗值班并在交班后回报", "互换时段共同照看事务"},
            {"抢修与担保协作约定", "联手抢修追回一格误点", "互作担保并配合验收结案"}
    };

    private record ThirdParty(int cardId, String uuid, String label, boolean offline) {}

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
    private final String targetUuid;
    private final InteractionMotion motion = new InteractionMotion(Util.getMillis(), 0);

    private CompoundTag data = new CompoundTag();
    private final List<CompoundTag> pairCommissions = new ArrayList<>();
    private final List<CompoundTag> allCommissions = new ArrayList<>();
    private final List<ThirdParty> thirdParties = new ArrayList<>();
    private final List<String> storyHandoverNotes = new ArrayList<>();
    private boolean repairEligible;

    private Mode mode;
    private int pairIndex;
    private int allIndex;

    // Create form state
    private int selectedKind = KIND_RELAY;
    private int selectedCondition = COND_VERIFY;
    private int selectedSubjectCardId = 0;
    private int presetCursor = 0;
    private String noteInput = "";
    private boolean noteCustomized;
    private String rewardInput = "0";
    private @Nullable EditBox noteBox;
    private @Nullable EditBox rewardBox;
    private @Nullable Button submitButton;

    private float panelAlpha = 1f;
    private int trackedPairCount;
    private String localNotice = "";
    private long localNoticeUntil;
    private boolean switchToPairOnNextSync;

    private int panelX, panelY, panelW, panelH;

    public PlayerCommissionScreen(Player target) {
        super(Component.literal("面对面委托"));
        this.target = target;
        this.targetUuid = target.getStringUUID();
        this.data = ClientStateCache.story == null ? new CompoundTag() : ClientStateCache.story;
        refreshState();
        this.trackedPairCount = pairCommissions.size();
        this.mode = pairCommissions.isEmpty() ? Mode.CREATE : Mode.PAIR;
        if (repairEligible) {
            selectKind(KIND_REPAIR, false);
        } else if (!storyHandoverNotes.isEmpty()) {
            selectKind(KIND_PROXY, false);
        } else {
            selectKind(KIND_RELAY, false);
        }
    }

    public static void zoom(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov() && Minecraft.getInstance().screen instanceof PlayerCommissionScreen screen) {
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

    static @Nullable String resolveInteractionBadge(@Nullable CompoundTag card, String targetUuid) {
        if (card == null || card.getBoolean("finished") || !card.contains("commissions")) {
            return null;
        }
        CompoundTag comm = card.getCompound("commissions");
        boolean incomingProposal = false;
        boolean awaitVerify = false;
        boolean subjectCheckIn = false;
        boolean waitingPeer = false;
        boolean activePair = false;
        if (comm.contains("items", Tag.TAG_LIST)) {
            for (Tag t : comm.getList("items", Tag.TAG_COMPOUND)) {
                CompoundTag item = (CompoundTag) t;
                boolean asClient = item.getBoolean("asClient");
                int status = item.getInt("status");
                boolean isPartner = targetUuid.equals(asClient ? item.getString("contractorUuid") : item.getString("clientUuid"));
                boolean isSubject = !asClient && status == STATUS_ACTIVE
                        && item.getInt("condition") == COND_MEET_SUBJECT
                        && targetUuid.equals(item.getString("subjectUuid"))
                        && !item.getBoolean("relayedToSubject");
                if (isSubject) {
                    subjectCheckIn = true;
                }
                if (!isPartner) continue;
                if (status == STATUS_PROPOSED) {
                    if (asClient) waitingPeer = true;
                    else incomingProposal = true;
                } else if (status == STATUS_SUBMITTED) {
                    if (asClient) awaitVerify = true;
                    else waitingPeer = true;
                } else if (status == STATUS_ACTIVE) {
                    activePair = true;
                }
            }
        }
        if (incomingProposal) return "待接单";
        if (awaitVerify) return "待验收";
        if (subjectCheckIn) return "待打卡";
        if (waitingPeer) return "待对方";
        if (activePair) return "履约中";
        if (isRepairEligible(comm, targetUuid)) return "可抢修";
        return null;
    }

    static boolean hasUrgentForTarget(@Nullable CompoundTag card, String targetUuid) {
        String badge = resolveInteractionBadge(card, targetUuid);
        return "待接单".equals(badge) || "待验收".equals(badge) || "待打卡".equals(badge);
    }

    private static boolean isRepairEligible(CompoundTag comm, String targetUuid) {
        if (!comm.contains("repairEligible", Tag.TAG_LIST)) return false;
        for (Tag t : comm.getList("repairEligible", Tag.TAG_STRING)) {
            if (targetUuid.equals(t.getAsString())) return true;
        }
        return false;
    }

    private void refreshState() {
        pairCommissions.clear();
        allCommissions.clear();
        thirdParties.clear();
        storyHandoverNotes.clear();
        repairEligible = false;

        if (data == null || data.isEmpty()) return;

        if (data.contains("directory", Tag.TAG_LIST)) {
            for (Tag t : data.getList("directory", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) t;
                String uuid = row.getString("uuid");
                if (uuid.equals(targetUuid)) continue;
                int id = row.getInt("id");
                String label = row.getString("job") + " " + row.getString("player");
                thirdParties.add(new ThirdParty(id, uuid, label, row.contains("offline")));
            }
        }

        if (!data.contains("commissions")) return;
        CompoundTag comm = data.getCompound("commissions");
        repairEligible = isRepairEligible(comm, targetUuid);

        if (comm.contains("handovers", Tag.TAG_LIST)) {
            for (Tag t : comm.getList("handovers", Tag.TAG_COMPOUND)) {
                CompoundTag h = (CompoundTag) t;
                if (targetUuid.equals(h.getString("peerUuid"))) {
                    String title = h.getString("title");
                    if (!title.isBlank()) storyHandoverNotes.add(title);
                }
            }
        }

        if (comm.contains("items", Tag.TAG_LIST)) {
            ListTag list = comm.getList("items", Tag.TAG_COMPOUND);
            for (Tag t : list) {
                CompoundTag item = (CompoundTag) t;
                allCommissions.add(item);
                if (involvesTarget(item)) {
                    pairCommissions.add(item);
                }
            }
        }
        pairCommissions.sort((a, b) -> Integer.compare(urgencyRank(a), urgencyRank(b)));
        pairIndex = pairCommissions.isEmpty() ? 0 : Mth.clamp(pairIndex, 0, pairCommissions.size() - 1);
        allIndex = allCommissions.isEmpty() ? 0 : Mth.clamp(allIndex, 0, allCommissions.size() - 1);

        if (selectedSubjectCardId > 0 && findThirdParty(selectedSubjectCardId) == null) {
            selectedSubjectCardId = thirdParties.isEmpty() ? 0 : thirdParties.getFirst().cardId();
        }
        if (selectedCondition == COND_MEET_SUBJECT && selectedSubjectCardId == 0 && !thirdParties.isEmpty()) {
            selectedSubjectCardId = thirdParties.getFirst().cardId();
        }
    }

    private boolean involvesTarget(CompoundTag item) {
        boolean asClient = item.getBoolean("asClient");
        if (targetUuid.equals(asClient ? item.getString("contractorUuid") : item.getString("clientUuid"))) {
            return true;
        }
        return !asClient && item.getInt("status") == STATUS_ACTIVE
                && item.getInt("condition") == COND_MEET_SUBJECT
                && targetUuid.equals(item.getString("subjectUuid"));
    }

    private boolean isThirdPartyCheckIn(CompoundTag item) {
        return !item.getBoolean("asClient")
                && item.getInt("status") == STATUS_ACTIVE
                && item.getInt("condition") == COND_MEET_SUBJECT
                && targetUuid.equals(item.getString("subjectUuid"))
                && !item.getBoolean("relayedToSubject");
    }

    private int urgencyRank(CompoundTag item) {
        boolean asClient = item.getBoolean("asClient");
        int status = item.getInt("status");
        if (isThirdPartyCheckIn(item)) return 0;
        if (!asClient && status == STATUS_PROPOSED) return 1;
        if (asClient && status == STATUS_SUBMITTED) return 2;
        if (status == STATUS_ACTIVE) return 3;
        return 4;
    }

    private @Nullable ThirdParty findThirdParty(int cardId) {
        for (ThirdParty tp : thirdParties) {
            if (tp.cardId() == cardId) return tp;
        }
        return null;
    }

    private void selectKind(int kind, boolean resetCustomFlag) {
        selectedKind = Mth.clamp(kind, 0, KIND_LABELS.length - 1);
        presetCursor = 0;
        selectedCondition = switch (selectedKind) {
            case KIND_RELAY, KIND_PROXY -> !thirdParties.isEmpty() ? COND_MEET_SUBJECT : COND_VERIFY;
            case KIND_ESCORT -> COND_ESCORT_FOLLOW;
            case KIND_REPAIR -> COND_REPAIR_PACT;
            default -> COND_VERIFY;
        };
        if (selectedCondition == COND_MEET_SUBJECT && selectedSubjectCardId == 0 && !thirdParties.isEmpty()) {
            selectedSubjectCardId = thirdParties.getFirst().cardId();
        }
        if (resetCustomFlag || !noteCustomized) {
            noteInput = currentPresetList().getFirst();
            noteCustomized = false;
            if (noteBox != null) noteBox.setValue(noteInput);
        }
    }

    private List<String> currentPresetList() {
        List<String> list = new ArrayList<>();
        if (selectedKind == KIND_PROXY && !storyHandoverNotes.isEmpty()) {
            for (String s : storyHandoverNotes) {
                list.add("剧情代办：" + s);
            }
        }
        for (String s : KIND_PRESETS[selectedKind]) {
            list.add(s);
        }
        return list;
    }

    private void cyclePreset() {
        List<String> presets = currentPresetList();
        presetCursor = (presetCursor + 1) % presets.size();
        noteInput = presets.get(presetCursor);
        noteCustomized = false;
        if (noteBox != null) noteBox.setValue(noteInput);
        refreshSubmitButton();
    }

    private void cycleCondition() {
        selectedCondition = (selectedCondition + 1) % COND_LABELS.length;
        if (selectedCondition == COND_MEET_SUBJECT && selectedSubjectCardId == 0 && !thirdParties.isEmpty()) {
            selectedSubjectCardId = thirdParties.getFirst().cardId();
        }
        rebuildWidgets();
    }

    private void cycleSubject() {
        if (thirdParties.isEmpty()) return;
        if (selectedSubjectCardId == 0) {
            selectedSubjectCardId = thirdParties.getFirst().cardId();
        } else {
            int idx = -1;
            for (int i = 0; i < thirdParties.size(); i++) {
                if (thirdParties.get(i).cardId() == selectedSubjectCardId) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0 || idx + 1 >= thirdParties.size()) {
                selectedSubjectCardId = selectedCondition == COND_MEET_SUBJECT
                        ? thirdParties.getFirst().cardId() : 0;
            } else {
                selectedSubjectCardId = thirdParties.get(idx + 1).cardId();
            }
        }
        rebuildWidgets();
    }

    private int spendableCoins() {
        CompoundTag wallet = data.getCompound("wallet");
        return Math.max(0, wallet.getInt("coins") - wallet.getInt("reserve"));
    }

    private int parsedReward() {
        if (rewardInput.isBlank()) return 0;
        try {
            return Mth.clamp(Integer.parseInt(rewardInput), 0, 99);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void adjustReward(int delta) {
        int max = Math.min(99, Math.max(spendableCoins(), parsedReward()));
        int next = Mth.clamp(parsedReward() + delta, 0, Math.max(0, max));
        rewardInput = Integer.toString(next);
        if (rewardBox != null) rewardBox.setValue(rewardInput);
        rebuildWidgets();
    }

    private void computeLayout() {
        panelW = Math.min(344, Math.max(260, Math.round(width * 0.50f)));
        panelH = Math.min(324, Math.max(222, height - 14));
        panelX = Math.max(10, Math.round(width * 0.04f));
        panelY = Math.max(7, (height - panelH) / 2);
    }

    @Override
    protected void init() {
        computeLayout();
        noteBox = null;
        rewardBox = null;
        submitButton = null;

        int left = panelX + 12;
        int span = panelW - 24;
        int bottom = panelY + panelH - 10;

        // Footer navigation
        int backW = 74;
        int closeW = 52;
        addRenderableWidget(railButton(left, bottom - 18, backW, 18, "← 返回", true, false, false, false, false, () -> {
            if (minecraft != null) {
                minecraft.setScreen(new PlayerInteractionScreen(target, false));
            }
        }));
        addRenderableWidget(railButton(left + span - closeW, bottom - 18, closeW, 18, "关闭", true, false, false, false, false, this::onClose));

        if (data == null || !data.contains("wallet") || data.getBoolean("finished")) {
            return;
        }

        // Top mode tabs: 01 往来委托 | 02 发起委托 | 03 全部委托
        int tabY = panelY + 41;
        int gap = 3;
        int tabW = (span - gap * 2) / 3;
        boolean urgentPair = hasUrgentForTarget(data, targetUuid);
        String pairLabel = pairCommissions.isEmpty() ? "01 往来" : "01 往来(" + pairCommissions.size() + ")";
        String allLabel = allCommissions.isEmpty() ? "03 全部" : "03 全部(" + allCommissions.size() + ")";

        addRenderableWidget(railButton(left, tabY, tabW, 17, pairLabel, mode != Mode.PAIR, false, true,
                mode == Mode.PAIR, urgentPair, () -> {
                    mode = Mode.PAIR;
                    rebuildWidgets();
                }));
        addRenderableWidget(railButton(left + tabW + gap, tabY, tabW, 17, "02 发起委托", mode != Mode.CREATE, false, true,
                mode == Mode.CREATE, false, () -> {
                    mode = Mode.CREATE;
                    rebuildWidgets();
                }));
        addRenderableWidget(railButton(left + (tabW + gap) * 2, tabY, left + span - (left + (tabW + gap) * 2), 17,
                allLabel, mode != Mode.ALL, false, true, mode == Mode.ALL, false, () -> {
                    mode = Mode.ALL;
                    rebuildWidgets();
                }));

        if (mode == Mode.PAIR) {
            initPairWidgets(left, span, bottom);
        } else if (mode == Mode.CREATE) {
            initCreateWidgets(left, span, bottom);
        } else {
            initAllWidgets(left, span, bottom);
        }
    }

    private void initPairWidgets(int left, int span, int bottom) {
        int btnY = bottom - 42;
        if (pairCommissions.isEmpty()) {
            addRenderableWidget(railButton(left, btnY, span, 20, "+ 向对方发起新委托", true, true, false, false, false, () -> {
                mode = Mode.CREATE;
                rebuildWidgets();
            }));
            return;
        }

        if (pairCommissions.size() > 1) {
            int navY = panelY + 62;
            int navW = 24;
            addRenderableWidget(railButton(left + span - navW * 2 - 4, navY, navW, 15, "<", true, false, false, false, false, () -> {
                pairIndex = Math.floorMod(pairIndex - 1, pairCommissions.size());
                rebuildWidgets();
            }));
            addRenderableWidget(railButton(left + span - navW, navY, navW, 15, ">", true, false, false, false, false, () -> {
                pairIndex = Math.floorMod(pairIndex + 1, pairCommissions.size());
                rebuildWidgets();
            }));
        }

        CompoundTag item = pairCommissions.get(pairIndex);
        String id = item.getString("id");
        boolean asClient = item.getBoolean("asClient");
        int status = item.getInt("status");
        int kind = item.getInt("kind");
        int condition = item.getInt("condition");
        int reward = item.getInt("reward");
        boolean condMet = item.getBoolean("conditionMet");
        boolean contractorAbsent = item.getBoolean("contractorAbsent");
        int half = (span - 4) / 2;

        if (isThirdPartyCheckIn(item)) {
            String label = kind == KIND_RELAY ? "✓ 转达口信并打卡提交" : "✓ 当面交接并打卡提交";
            addRenderableWidget(railButton(left, btnY, span, 20, label, true, true, false, false, false,
                    () -> sendPayload(PlayerCommissionActionPayload.checkInSubject(target.getUUID(), id))));
            return;
        }

        if (status == STATUS_PROPOSED) {
            if (!asClient) {
                String acceptLabel = reward > 0 ? "接下委托（托管 " + reward + " 枚）" : "接下无偿委托";
                addRenderableWidget(railButton(left, btnY, half + 20, 20, acceptLabel, true, true, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.accept(target.getUUID(), id))));
                addRenderableWidget(railButton(left + half + 24, btnY, span - half - 24, 20, "婉拒", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.decline(id))));
            } else {
                addRenderableWidget(railButton(left, btnY, half, 20, "等待对方接单", false, false, false, false, false, () -> {}));
                addRenderableWidget(railButton(left + span - half, btnY, half, 20, "撤回委托", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.cancel(id))));
            }
            return;
        }

        if (status == STATUS_ACTIVE) {
            if (!asClient) {
                boolean canSubmit = condition != COND_MEET_SUBJECT || condMet;
                String submitLbl = canSubmit ? "提交履约验收" : "请先会面指定人打卡";
                addRenderableWidget(railButton(left, btnY, half + 16, 20, submitLbl, canSubmit, true, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.submit(id, ""))));
                addRenderableWidget(railButton(left + half + 20, btnY, span - half - 20, 20, "放弃委托", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.abandon(id))));
            } else {
                boolean willRepair = condition == COND_REPAIR_PACT && repairEligible;
                String approveLbl = willRepair ? "✓ 验收并联动抢修"
                        : reward > 0 ? "直接验收放款（" + reward + "枚）" : "直接验收结案";
                boolean canCancel = contractorAbsent || !condMet || condition == COND_VERIFY || condition == COND_REPAIR_PACT;
                addRenderableWidget(railButton(left, btnY, half + 22, 20, approveLbl, true, true, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.approve(target.getUUID(), id))));
                addRenderableWidget(railButton(left + half + 26, btnY, span - half - 26, 20, "撤回退款", canCancel, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.cancel(id))));
            }
            return;
        }

        // STATUS_SUBMITTED
        if (asClient) {
            boolean willRepair = condition == COND_REPAIR_PACT && repairEligible;
            String approveLbl = willRepair ? "✓ 验收并联动抢修"
                    : reward > 0 ? "✓ 验收放款（" + reward + " 枚）" : "✓ 验收结案";
            addRenderableWidget(railButton(left, btnY, half + 22, 20, approveLbl, true, true, false, false, false,
                    () -> sendPayload(PlayerCommissionActionPayload.approve(target.getUUID(), id))));
            addRenderableWidget(railButton(left + half + 26, btnY, span - half - 26, 20, "退回整改", true, false, false, false, false,
                    () -> sendPayload(PlayerCommissionActionPayload.returnForRevision(id))));
        } else {
            addRenderableWidget(railButton(left, btnY, half, 20, "等待委托人验收", false, false, false, false, false, () -> {}));
            addRenderableWidget(railButton(left + span - half, btnY, half, 20, "放弃委托", true, false, false, false, false,
                    () -> sendPayload(PlayerCommissionActionPayload.abandon(id))));
        }
    }

    private void initCreateWidgets(int left, int span, int bottom) {
        int y = panelY + 63;

        // Row 1: 5 commission type chips
        int kindGap = 3;
        int kindW = (span - kindGap * 4) / 5;
        for (int i = 0; i < KIND_LABELS.length; i++) {
            int k = i;
            int kx = left + i * (kindW + kindGap);
            int kw = i == KIND_LABELS.length - 1 ? (left + span - kx) : kindW;
            boolean accent = (k == KIND_REPAIR && repairEligible) || (k == KIND_PROXY && !storyHandoverNotes.isEmpty());
            addRenderableWidget(railButton(kx, y, kw, 17, KIND_LABELS[i], true, false, false,
                    selectedKind == i, accent, () -> {
                        selectKind(k, false);
                        rebuildWidgets();
                    }));
        }
        y += 21;

        // Row 2: Fulfillment condition + 3rd-party subject selector
        int half = (span - 4) / 2;
        addRenderableWidget(railButton(left, y, half, 18, "条件：" + COND_LABELS[selectedCondition], true, false, false,
                false, false, this::cycleCondition));

        ThirdParty subject = findThirdParty(selectedSubjectCardId);
        boolean subjectUseful = selectedCondition == COND_MEET_SUBJECT
                || selectedKind == KIND_RELAY || selectedKind == KIND_ESCORT || selectedKind == KIND_PROXY;
        String subjectLabel = thirdParties.isEmpty() ? "对象：无第三方"
                : subject == null ? "对象：未指定" : "对象：" + subject.label();
        addRenderableWidget(railButton(left + half + 4, y, span - half - 4, 18, subjectLabel,
                !thirdParties.isEmpty() && subjectUseful, false, false,
                selectedCondition == COND_MEET_SUBJECT && subject != null, false, this::cycleSubject));
        y += 22;

        // Row 3: Commission instruction / relay note input + preset cycler
        int presetW = 42;
        int noteW = span - presetW - 4;
        noteBox = new EditBox(font, left, y, noteW, 18, Component.literal("委托内容"));
        noteBox.setMaxLength(48);
        noteBox.setHint(Component.literal("输入委托事项或口信…"));
        noteBox.setValue(noteInput);
        noteBox.setResponder(value -> {
            noteInput = value;
            noteCustomized = true;
            refreshSubmitButton();
        });
        addRenderableWidget(noteBox);
        addRenderableWidget(railButton(left + noteW + 4, y, presetW, 18, "换例", true, false, false, false, false, this::cyclePreset));
        y += 22;

        // Row 4: Escrow reward selector (0 / 1 / 3 / 6 + stepper + numeric box)
        int spendable = spendableCoins();
        int[] chips = {0, 1, 3, 6};
        int chipGap = 2;
        int chipW = 30;
        int rx = left;
        for (int price : chips) {
            String lbl = price == 0 ? "无偿" : price + "枚";
            addRenderableWidget(railButton(rx, y, chipW, 18, lbl, price <= spendable, false, false,
                    parsedReward() == price, false, () -> {
                        rewardInput = Integer.toString(price);
                        if (rewardBox != null) rewardBox.setValue(rewardInput);
                        rebuildWidgets();
                    }));
            rx += chipW + chipGap;
        }
        int stepW = 18;
        int boxW = Math.max(28, left + span - rx - stepW * 2 - chipGap * 2);
        addRenderableWidget(railButton(rx, y, stepW, 18, "-", true, false, false, false, false, () -> adjustReward(-1)));
        rx += stepW + chipGap;

        rewardBox = new EditBox(font, rx, y, boxW, 18, Component.literal("托管报酬"));
        rewardBox.setMaxLength(2);
        rewardBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        rewardBox.setHint(Component.literal("0-99"));
        rewardBox.setValue(rewardInput);
        rewardBox.setResponder(value -> {
            rewardInput = value;
            refreshSubmitButton();
        });
        addRenderableWidget(rewardBox);
        rx += boxW + chipGap;

        addRenderableWidget(railButton(rx, y, left + span - rx, 18, "+", true, false, false, false, false, () -> adjustReward(1)));

        // Submit button above footer
        int submitY = bottom - 42;
        submitButton = railButton(left, submitY, span, 19, submitLabel(), canSubmitCreate(), true, false, false, false,
                this::performCreateSubmit);
        addRenderableWidget(submitButton);
    }

    private void initAllWidgets(int left, int span, int bottom) {
        if (allCommissions.isEmpty()) return;

        if (allCommissions.size() > 1) {
            int navY = panelY + 62;
            int navW = 24;
            addRenderableWidget(railButton(left + span - navW * 2 - 4, navY, navW, 15, "<", true, false, false, false, false, () -> {
                allIndex = Math.floorMod(allIndex - 1, allCommissions.size());
                rebuildWidgets();
            }));
            addRenderableWidget(railButton(left + span - navW, navY, navW, 15, ">", true, false, false, false, false, () -> {
                allIndex = Math.floorMod(allIndex + 1, allCommissions.size());
                rebuildWidgets();
            }));
        }

        CompoundTag item = allCommissions.get(allIndex);
        String id = item.getString("id");
        boolean asClient = item.getBoolean("asClient");
        int status = item.getInt("status");
        int condition = item.getInt("condition");
        boolean condMet = item.getBoolean("conditionMet");
        boolean contractorAbsent = item.getBoolean("contractorAbsent");
        int btnY = bottom - 42;
        int half = (span - 4) / 2;

        if (status == STATUS_PROPOSED) {
            if (asClient) {
                addRenderableWidget(railButton(left, btnY, span, 19, "撤回该委托", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.cancel(id))));
            } else {
                addRenderableWidget(railButton(left, btnY, span, 19, "婉拒该委托（接单须面对委托人）", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.decline(id))));
            }
        } else if (status == STATUS_ACTIVE) {
            if (!asClient) {
                boolean canSubmit = condition != COND_MEET_SUBJECT || condMet;
                addRenderableWidget(railButton(left, btnY, half + 16, 19, canSubmit ? "提交履约" : "待会面指定人",
                        canSubmit, true, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.submit(id, ""))));
                addRenderableWidget(railButton(left + half + 20, btnY, span - half - 20, 19, "放弃委托", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.abandon(id))));
            } else {
                boolean canCancel = contractorAbsent || !condMet || condition == COND_VERIFY || condition == COND_REPAIR_PACT;
                addRenderableWidget(railButton(left, btnY, span, 19, canCancel ? "撤回并退回托管款" : "请面对受托人长按 F 验收",
                        canCancel, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.cancel(id))));
            }
        } else {
            if (asClient) {
                addRenderableWidget(railButton(left, btnY, span, 19, "退回整改（验收放款须面对受托人）", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.returnForRevision(id))));
            } else {
                addRenderableWidget(railButton(left, btnY, span, 19, "放弃委托（退回托管款）", true, false, false, false, false,
                        () -> sendPayload(PlayerCommissionActionPayload.abandon(id))));
            }
        }
    }

    private String submitLabel() {
        int reward = parsedReward();
        String kind = KIND_LABELS[selectedKind];
        if (selectedCondition == COND_MEET_SUBJECT && findThirdParty(selectedSubjectCardId) == null) {
            return "请先指定第三方乘客或更换履约条件";
        }
        if (reward > spendableCoins()) {
            return "余额不足以托管 " + reward + " 枚铜币";
        }
        return reward > 0
                ? "发起「" + kind + "」委托 · 拟托管 " + reward + " 枚"
                : "发起无偿「" + kind + "」委托";
    }

    private boolean canSubmitCreate() {
        if (data == null || !data.contains("wallet") || data.getBoolean("finished")) return false;
        int reward = parsedReward();
        if (reward < 0 || reward > 99 || reward > spendableCoins()) return false;
        if (selectedCondition == COND_MEET_SUBJECT) {
            ThirdParty subject = findThirdParty(selectedSubjectCardId);
            if (subject == null || subject.offline()) return false;
        }
        return true;
    }

    private void refreshSubmitButton() {
        if (submitButton == null) return;
        submitButton.setMessage(Component.literal(submitLabel()));
        submitButton.active = canSubmitCreate();
    }

    private void performCreateSubmit() {
        if (minecraft == null || !PlayerInteractionScreen.canInteract(minecraft, target)) {
            onClose();
            return;
        }
        if (!canSubmitCreate()) return;
        int subjectId = (selectedCondition == COND_MEET_SUBJECT || selectedKind == KIND_RELAY || selectedKind == KIND_ESCORT || selectedKind == KIND_PROXY)
                ? selectedSubjectCardId : 0;
        switchToPairOnNextSync = true;
        sendPayload(PlayerCommissionActionPayload.propose(
                target.getUUID(), selectedKind, selectedCondition, subjectId, parsedReward(), noteInput));
    }

    private void sendPayload(PlayerCommissionActionPayload payload) {
        if (minecraft != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(payload);
        }
    }

    @Override
    public void tick() {
        if (minecraft == null) return;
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
            boolean focusNote = noteBox != null && noteBox.isFocused();
            boolean focusReward = rewardBox != null && rewardBox.isFocused();
            int cursor = focusNote ? noteBox.getCursorPosition() : focusReward ? rewardBox.getCursorPosition() : 0;
            data = latest;
            refreshState();
            if (switchToPairOnNextSync && !pairCommissions.isEmpty()) {
                mode = Mode.PAIR;
                switchToPairOnNextSync = false;
            } else if (trackedPairCount > 0 && pairCommissions.isEmpty()
                    && !data.getCompound("wallet").contains("warning")) {
                localNotice = "✓ 委托状态已更新，托管与账本已同步。";
                localNoticeUntil = now + 3500L;
            }
            trackedPairCount = pairCommissions.size();
            rebuildWidgets();
            if (focusNote && noteBox != null) {
                setFocused(noteBox);
                noteBox.setCursorPosition(cursor);
                noteBox.setHighlightPos(cursor);
            } else if (focusReward && rewardBox != null) {
                setFocused(rewardBox);
                rewardBox.setCursorPosition(cursor);
                rewardBox.setHighlightPos(cursor);
            }
        }
    }

    @Override
    public void onClose() {
        motion.close(Util.getMillis());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (motion.closing()) return true;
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
        if (motion.closing()) return true;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && mode == Mode.CREATE
                && ((noteBox != null && noteBox.isFocused()) || (rewardBox != null && rewardBox.isFocused()))) {
            performCreateSubmit();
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
        int bottom = panelY + panelH - 10;

        // Main panel surface
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, black(.76f * a));
        outline(g, panelX, panelY, panelX + panelW, panelY + panelH, white(.24f * a));
        g.fill(panelX, panelY, panelX + panelW, panelY + 2, white(.86f * a));

        // Header
        CompoundTag wallet = data.getCompound("wallet");
        int coins = wallet.getInt("coins");
        int escrowed = wallet.getInt("escrowed");
        g.drawString(font, Component.literal("面对面委托").withStyle(ChatFormatting.BOLD), left, panelY + 9, white(a), false);

        String coinMeta = escrowed > 0 ? "余 " + coins + " · 托管 " + escrowed + " 枚" : "余额 " + coins + " 枚";
        g.drawString(font, coinMeta, left + span - font.width(coinMeta), panelY + 9,
                escrowed > 0 ? tint(ALERT_RGB, .94f * a) : white(.84f * a), false);

        // Target line + role badge
        Player viewer = ClientStateCache.getLocalPlayer();
        String targetName = viewer != null && RoleNameRenderer.hasEnoughLight(viewer)
                ? target.getDisplayName().getString() : "???";
        String badge = PlayerInteractionScreen.resolveBadge(target);
        String targetLine = "对象：" + targetName;
        if (badge != null && !badge.isBlank()) {
            int maxBadgeW = Math.min(116, span / 2);
            String clippedBadge = font.plainSubstrByWidth(badge, maxBadgeW);
            g.drawString(font, clippedBadge, left + span - font.width(clippedBadge), panelY + 24, white(.66f * a), false);
            g.drawString(font, font.plainSubstrByWidth(targetLine, span - font.width(clippedBadge) - 8),
                    left, panelY + 24, white(.86f * a), false);
        } else {
            g.drawString(font, font.plainSubstrByWidth(targetLine, span), left, panelY + 24, white(.86f * a), false);
        }
        g.fill(left, panelY + 36, left + span, panelY + 37, white(.24f * a));

        if (!data.contains("wallet") || data.getBoolean("finished")) {
            wrapped(g, left, panelY + 52, span, "当前对局不可发起或验收委托。", white(.78f * a));
            return;
        }

        if (mode == Mode.PAIR) {
            renderPairBody(g, left, span, bottom, a);
        } else if (mode == Mode.CREATE) {
            renderCreatePreview(g, wallet, left, span, bottom, a);
        } else {
            renderAllBody(g, left, span, bottom, a);
        }

        renderNoticeBar(g, wallet, left, span, now, a);
    }

    private void renderPairBody(GuiGraphics g, int left, int span, int bottom, float a) {
        int y = panelY + 63;
        int cardBottom = bottom - 48;
        if (pairCommissions.isEmpty()) {
            g.fill(left, y, left + span, cardBottom, black(.38f * a));
            outline(g, left, y, left + span, cardBottom, white(.20f * a));
            g.fill(left, y, left + 2, cardBottom, white(.76f * a));
            int tx = left + 10;
            int tw = span - 20;
            int ty = y + 9;
            ty = wrapped(g, tx, ty, tw, Component.literal("与当前乘客暂无进行中的委托").withStyle(ChatFormatting.BOLD), white(a)) + 4;
            ty = wrapped(g, tx, ty, tw, "支持托话、护送、代理、换班与抢修担保，可约定履约条件并托管铜币报酬。", white(.76f * a)) + 4;
            if (repairEligible && ty + 11 < cardBottom - 6) {
                ty = wrapped(g, tx, ty, tw, "✓ 双方符合「抢修 + 担保」搭档条件，可发起抢修担保委托追回 1 格误点。", tint(OK_RGB, a)) + 3;
            }
            if (!storyHandoverNotes.isEmpty() && ty + 11 < cardBottom - 6) {
                wrapped(g, tx, ty, tw, "◇ 当前有可搭配的剧情交办项：「" + storyHandoverNotes.getFirst() + "」", tint(ALERT_RGB, .94f * a));
            }
            return;
        }
        renderCommissionCard(g, pairCommissions.get(pairIndex), pairIndex + 1, pairCommissions.size(),
                true, left, y, span, cardBottom, a);
    }

    private void renderAllBody(GuiGraphics g, int left, int span, int bottom, float a) {
        int y = panelY + 63;
        int cardBottom = bottom - 48;
        if (allCommissions.isEmpty()) {
            g.fill(left, y, left + span, bottom - 24, black(.36f * a));
            outline(g, left, y, left + span, bottom - 24, white(.18f * a));
            g.fill(left, y, left + 2, bottom - 24, white(.64f * a));
            int tx = left + 10;
            int tw = span - 20;
            int ty = y + 8;
            ty = wrapped(g, tx, ty, tw, Component.literal("暂无进行中的委托单").withStyle(ChatFormatting.BOLD), white(.92f * a)) + 4;
            String hist = data.getCompound("commissions").getString("history");
            if (hist.isBlank()) {
                wrapped(g, tx, ty, tw, "切至「02 发起委托」即可创建通用委托单并托管报酬。", white(.66f * a));
            } else {
                ty = wrapped(g, tx, ty, tw, "最近委托记录：", white(.64f * a)) + 2;
                for (String line : hist.split("\n")) {
                    if (ty + 11 > bottom - 28) break;
                    ty = wrapped(g, tx, ty, tw, line, white(.82f * a)) + 1;
                }
            }
            return;
        }
        renderCommissionCard(g, allCommissions.get(allIndex), allIndex + 1, allCommissions.size(),
                false, left, y, span, cardBottom, a);
    }

    private void renderCommissionCard(GuiGraphics g, CompoundTag item, int index, int total, boolean pairView,
                                      int left, int y, int span, int cardBottom, float a) {
        boolean asClient = item.getBoolean("asClient");
        int status = item.getInt("status");
        int condition = item.getInt("condition");
        int reward = item.getInt("reward");
        int escrow = item.getInt("escrow");
        boolean condMet = item.getBoolean("conditionMet");
        boolean checkIn = pairView && isThirdPartyCheckIn(item);

        String stateTag;
        int stateColor;
        if (checkIn) {
            stateTag = "第三方打卡 · 待向此人交接";
            stateColor = tint(ALERT_RGB, a);
        } else if (status == STATUS_PROPOSED) {
            stateTag = asClient ? "已发出 · 等待对方接单" : "待你接单";
            stateColor = tint(ALERT_RGB, a);
        } else if (status == STATUS_SUBMITTED) {
            stateTag = asClient ? "待你验收放款" : "已提交 · 等待对方验收";
            stateColor = tint(asClient ? OK_RGB : ALERT_RGB, a);
        } else {
            stateTag = condMet ? "履约中 · ✓ 条件已达标" : "履约中 · 进行中";
            stateColor = condMet ? tint(OK_RGB, a) : white(.92f * a);
        }

        int rightLimit = total > 1 ? span - 56 : span;
        String indexTag = total > 1 ? " [" + index + "/" + total + "]" : "";
        g.drawString(font, Component.literal(font.plainSubstrByWidth(stateTag + indexTag, rightLimit))
                .withStyle(ChatFormatting.BOLD), left, y + 3, stateColor, false);
        y += 17;

        // Progress / countdown rail
        if (status == STATUS_PROPOSED) {
            long leftTicks = minecraft == null || minecraft.level == null
                    ? 1200L : item.getLong("expires") - minecraft.level.getGameTime();
            float p = Mth.clamp(leftTicks / 1200f, 0f, 1f);
            g.fill(left, y, left + span, y + 2, white(.20f * a));
            g.fill(left, y, left + Math.round(span * p), y + 2, tint(ALERT_RGB, a));
            y += 6;
        } else if (status == STATUS_ACTIVE && condition == COND_ESCORT_FOLLOW && !condMet) {
            int ticks = item.getInt("escortTicks");
            int targetTicks = Math.max(1, item.getInt("escortTargetTicks"));
            int dist = item.getInt("escortDist");
            int targetDist = Math.max(1, item.getInt("escortTargetDist"));
            float p = Mth.clamp(Math.max(ticks / (float) targetTicks, dist / (float) targetDist), 0f, 1f);
            g.fill(left, y, left + span, y + 2, white(.20f * a));
            g.fill(left, y, left + Math.round(span * p), y + 2, tint(OK_RGB, a));
            y += 6;
        }

        if (cardBottom - y < 34) return;
        g.fill(left, y, left + span, cardBottom, black(.40f * a));
        outline(g, left, y, left + span, cardBottom, white(.20f * a));
        int barCol = checkIn || status == STATUS_PROPOSED ? tint(ALERT_RGB, a)
                : status == STATUS_SUBMITTED || condMet ? tint(OK_RGB, a) : white(.88f * a);
        g.fill(left, y, left + 2, cardBottom, barCol);

        int tx = left + 9;
        int tw = span - 18;
        int ty = y + 6;
        String headline = "【" + item.getString("kindLabel") + "】"
                + (asClient ? "你 → " + item.getString("contractorName")
                : item.getString("clientName") + " → 你");
        ty = wrapped(g, tx, ty, tw, Component.literal(font.plainSubstrByWidth(headline, tw)).withStyle(ChatFormatting.BOLD), white(a)) + 2;

        if (ty + 10 < cardBottom) {
            ty = wrapped(g, tx, ty, tw, "事项：" + item.getString("note"), white(.90f * a)) + 2;
        }
        if (ty + 10 < cardBottom) {
            String condLine = "条件：" + item.getString("conditionLabel");
            if (item.getInt("subjectId") > 0) {
                condLine += " · " + item.getString("subjectName");
            }
            if (condition == COND_ESCORT_FOLLOW && status == STATUS_ACTIVE && !condMet) {
                condLine += "（" + (item.getInt("escortTicks") / 20) + "/8秒 · " + item.getInt("escortDist") + "/10格）";
            } else if (condition == COND_MEET_SUBJECT) {
                condLine += condMet ? "（✓ 已会面）" : "（○ 未会面）";
            } else if (condition == COND_REPAIR_PACT && repairEligible && pairView) {
                condLine += "（✓ 验收联动抢修）";
            }
            ty = wrapped(g, tx, ty, tw, condLine, condMet ? tint(OK_RGB, .95f * a) : white(.82f * a)) + 2;
        }
        if (ty + 10 < cardBottom) {
            String payLine = reward == 0 ? "报酬：无偿相托（0 枚铜币）"
                    : status == STATUS_PROPOSED ? "报酬：拟托管 " + reward + " 枚铜币（接单后冻结）"
                    : "托管：" + escrow + " 枚铜币（验收放款 / 放弃退回）";
            ty = wrapped(g, tx, ty, tw, payLine, reward > 0 ? tint(ALERT_RGB, .95f * a) : white(.76f * a)) + 2;
        }
        if (item.contains("proofNote") && ty + 10 < cardBottom) {
            ty = wrapped(g, tx, ty, tw, "回报：" + item.getString("proofNote"), tint(OK_RGB, .92f * a)) + 1;
        }
        if (item.getBoolean("contractorAbsent") && ty + 10 < cardBottom) {
            wrapped(g, tx, ty, tw, "⚠ 受托人已缺席，可立即撤单退回托管款。", tint(ALERT_RGB, a));
        } else if (status == STATUS_PROPOSED && ty + 10 < cardBottom) {
            long secs = minecraft == null || minecraft.level == null
                    ? 60L : Math.max(0L, (item.getLong("expires") - minecraft.level.getGameTime() + 19) / 20);
            wrapped(g, tx, ty, tw, "剩余 " + secs + " 秒有效 · 接单即锁定托管报酬。", white(.62f * a));
        }
    }

    private void renderCreatePreview(GuiGraphics g, CompoundTag wallet, int left, int span, int bottom, float a) {
        int cardTop = panelY + 150;
        int cardBottom = bottom - 47;
        if (cardBottom - cardTop < 22) return;

        g.fill(left, cardTop, left + span, cardBottom, black(.34f * a));
        outline(g, left, cardTop, left + span, cardBottom, white(.18f * a));
        boolean ready = canSubmitCreate();
        g.fill(left, cardTop, left + 2, cardBottom, ready ? tint(OK_RGB, .90f * a) : tint(ALERT_RGB, .90f * a));

        int tx = left + 8;
        int tw = span - 16;
        int ty = cardTop + 5;

        int coins = wallet.getInt("coins");
        int reserve = wallet.getInt("reserve");
        int spendable = Math.max(0, coins - reserve);
        int reward = parsedReward();

        String escrowLine;
        int escrowColor;
        if (reward == 0) {
            escrowLine = "无偿委托 · 不冻结铜币，验收后双方记档。";
            escrowColor = white(.82f * a);
        } else if (reward > spendable) {
            escrowLine = reserve > 0
                    ? "⚠ 须留退款金 " + reserve + " 枚，最多可托管 " + spendable + " 枚。"
                    : "⚠ 余额不足，当前最多可托管 " + spendable + " 枚。";
            escrowColor = tint(ALERT_RGB, a);
        } else {
            escrowLine = "接单冻结 " + reward + " 枚（余 " + coins + " → " + (coins - reward) + " 枚），验收放款。";
            escrowColor = tint(OK_RGB, a);
        }
        ty = wrapped(g, tx, ty, tw, escrowLine, escrowColor) + 2;

        if (ty + 10 <= cardBottom - 2) {
            String condHint;
            int condCol = white(.70f * a);
            if (selectedCondition == COND_MEET_SUBJECT) {
                ThirdParty tp = findThirdParty(selectedSubjectCardId);
                if (tp == null) {
                    condHint = "⚠ 当前无其他在场乘客，请切换为「面对面验收」或「同行护送」。";
                    condCol = tint(ALERT_RGB, a);
                } else if (tp.offline()) {
                    condHint = "⚠ 指定对象暂时离线，请改选其他乘客。";
                    condCol = tint(ALERT_RGB, a);
                } else {
                    condHint = "受托人走向 " + tp.label() + " 长按 F 打卡转达后，再返回验收。";
                }
            } else if (selectedCondition == COND_ESCORT_FOLLOW) {
                condHint = "双方保持 6 格内同行满 8 秒或 10 格自动达标，也可随时提前验收。";
            } else if (selectedCondition == COND_REPAIR_PACT) {
                if (repairEligible) {
                    condHint = "✓ 符合抢修+担保搭档条件，验收将联动追回 1 格误点！";
                    condCol = tint(OK_RGB, a);
                } else {
                    condHint = "作为通用抢修/担保约定，验收时若满足跨案抢修条件将自动追回误点。";
                }
            } else {
                condHint = "受托人完成并提交后，双方五格内面对面长按 F 验收放款。";
            }
            wrapped(g, tx, ty, tw, condHint, condCol);
        }
    }

    private void renderNoticeBar(GuiGraphics g, CompoundTag w, int left, int span, long now, float a) {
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
