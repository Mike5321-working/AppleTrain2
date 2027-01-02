package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Monochrome railway-styled Baiyu character card panel shared between the backpack screen
 * ({@link com.mike5321.appletrain.client.screen.PassengerScreen}) and standalone {@link StoryScreen}.
 * All mutations remain server-authoritative via {@code appletrain:story} commands.
 */
public final class StoryPanel {
    private static final int ALERT_RGB = 0xF5DEC0;

    private final class RailButton extends Button {
        private final boolean tabButton;
        private final boolean urgent;

        private RailButton(Button.Builder builder, boolean tabButton, boolean urgent) {
            super(builder);
            this.tabButton = tabButton;
            this.urgent = urgent;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float dt) {
            float a = renderAlpha;
            if (a <= .02f) return;
            var f = Minecraft.getInstance().font;
            int x1 = getX(), y1 = getY(), x2 = getRight(), y2 = getBottom();
            if (tabButton) {
                boolean selected = !active;
                boolean hover = active && isHoveredOrFocused();
                if (selected) {
                    g.fill(x1, y1, x2, y2, white(.14f * a));
                    g.fill(x1, y2 - 2, x2, y2, white(a));
                } else if (hover) {
                    g.fill(x1, y1, x2, y2, white(.07f * a));
                    g.fill(x1, y2 - 1, x2, y2, white(.72f * a));
                } else {
                    g.fill(x1, y2 - 1, x2, y2, white(.24f * a));
                }
                if (urgent && !selected) {
                    g.fill(x2 - 4, y1 + 2, x2 - 2, y1 + 4, white(.95f * a));
                }
                int textColor = selected ? white(a)
                        : hover ? white(.96f * a)
                        : urgent ? white(.94f * a)
                        : white(.66f * a);
                drawLabel(g, f, textColor);
                return;
            }

            boolean focus = active && isHoveredOrFocused();
            boolean trade = active && getMessage().getString().startsWith("◇");
            int fill = !active ? black(.26f * a)
                    : focus ? black(.68f * a)
                    : trade ? black(.56f * a)
                    : black(.44f * a);
            int border = !active ? white(.18f * a)
                    : focus ? white(.92f * a)
                    : trade ? white(.74f * a)
                    : white(.38f * a);
            g.fill(x1, y1, x2, y2, fill);
            if (focus) {
                g.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, white(.08f * a));
            }
            outline(g, x1, y1, x2, y2, border);
            if (focus || trade) {
                g.fill(x1, y1, x1 + 2, y2, white((focus ? 1f : .86f) * a));
            }
            int textColor = !active ? white(.38f * a)
                    : (focus || trade) ? white(a)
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

    private Minecraft minecraft;
    private Font font;
    private Runnable rebuildCallback = () -> {};
    private Runnable closeCallback = () -> {};
    private @Nullable Runnable openWalletCallback;

    private int tab, left, top, span, bottom, historyOffset, receiptOffset;
    private CompoundTag data = new CompoundTag();
    private String target = "";
    private String query = "";
    private int directoryPage, invitePage;
    private boolean filterChanged;
    private boolean embedded;
    private float renderAlpha = 1f;
    private @Nullable EditBox search;
    private final List<CompoundTag> matches = new ArrayList<>();
    private String tradeGuideNotice = "";
    private long tradeGuideUntil;

    public StoryPanel() {
        selectDefaultTab(false, false);
    }

    public StoryPanel(boolean purse) {
        selectDefaultTab(true, purse);
    }

    public void setOpenWalletCallback(@Nullable Runnable openWalletCallback) {
        this.openWalletCallback = openWalletCallback;
    }

    public void selectActionTab() {
        tab = ClientStateCache.story.contains("case") ? 3 : 0;
    }

    public void selectDefaultTab(boolean fromItem, boolean purse) {
        CompoundTag card = ClientStateCache.story;
        boolean separateWallet = openWalletCallback != null;
        if (fromItem) {
            tab = !separateWallet && (purse || card.getCompound("wallet").contains("bill")) ? 5 : 3;
        } else {
            tab = !separateWallet && card.getCompound("wallet").contains("bill") ? 5
                    : received(card) > 0 ? 7
                    : card.contains("question") ? 2 : 0;
        }
    }

    public boolean isTyping() {
        return tab == 6 && search != null && search.isFocused();
    }

    public void clearWidgetsState() {
        search = null;
    }

    public void init(Minecraft mc, Font font, int left, int top, int span, int bottom,
                     Consumer<AbstractWidget> addWidget, Runnable rebuild, Runnable close, boolean embedded) {
        this.minecraft = mc;
        this.font = font;
        this.left = left;
        this.top = top;
        this.span = span;
        this.bottom = bottom;
        this.rebuildCallback = rebuild;
        this.closeCallback = close;
        this.embedded = embedded;
        this.data = ClientStateCache.story;
        this.search = null;

        if (data == null || data.isEmpty()) {
            return;
        }

        boolean personal = data.contains("case");
        boolean rehearsal = data.getBoolean("rehearsal");
        boolean scripted = data.getCompound("case").contains("history");
        boolean separateWallet = embedded && openWalletCallback != null;
        String actionTab = scripted ? "职业行动" : "寻亲行动";
        int[] pages = scripted ? (rehearsal ? new int[]{0, 3, 4, 2} : new int[]{0, 3, 4, 1, 2})
                : rehearsal ? new int[]{0, 3, 2} : personal ? new int[]{0, 3, 1, 2} : new int[]{0, 1, 2};
        if ((tab == 3 && !personal) || (tab == 1 && rehearsal) || (tab == 4 && !scripted)) tab = 0;
        if (data.contains("wallet") && !separateWallet) {
            pages = Arrays.copyOf(pages, pages.length + 1);
            pages[pages.length - 1] = 5;
        } else if (tab == 5) {
            tab = personal ? 3 : 0;
        }
        if (data.contains("directory")) {
            pages = Arrays.copyOf(pages, pages.length + 2);
            pages[pages.length - 2] = 6;
            pages[pages.length - 1] = 7;
        } else if (tab >= 6) tab = 0;

        int column = span / pages.length;
        int inviteCount = invitations(data).size();
        boolean hasBill = data.getCompound("wallet").contains("bill");
        boolean hasQuestion = data.contains("question");
        String[] tabs = {
                "人物与心愿",
                "故交与行动",
                hasQuestion ? "表决中" : rehearsal ? "试演结局" : "行车与结局",
                actionTab,
                "往来",
                hasBill ? "待签" : "钱物",
                "寻人",
                inviteCount == 0 ? "提醒" : "提醒" + inviteCount
        };
        if (column < 45) tabs[3] = scripted ? "行动" : "寻亲";
        if (column < 55) {
            tabs[0] = "人物";
            tabs[1] = "故交";
            if (!hasQuestion) tabs[2] = "结局";
        }
        for (int i = 0; i < pages.length; i++) {
            int page = pages[i];
            boolean urgent = (page == 2 && hasQuestion) || (page == 5 && hasBill) || (page == 7 && received(data) > 0);
            int width = i == pages.length - 1 ? (left + span) - (left + i * column) : column - 2;
            var button = Button.builder(Component.literal(tabs[page]), b -> {
                tab = page;
                rebuildCallback.run();
            }).bounds(left + i * column, top + 15, width, 18).build(b -> new RailButton(b, true, urgent));
            button.active = tab != page;
            addWidget.accept(button);
        }

        if (tab == 6) {
            directoryButtons(addWidget);
            return;
        }
        if (tab == 7) {
            inviteButtons(addWidget);
            return;
        }
        if (tab == 4) {
            int rows = historyRows();
            int size = historyLines().size();
            historyOffset = Math.clamp(historyOffset, 0, Math.max(0, size - 1));
            for (int col = 0; col < 2; col++) {
                int step = col == 0 ? -rows : rows;
                var button = actionButton(left + col * (span / 2 + 2), bottom - 22, span / 2 - 2,
                        col == 0 ? "上一页" : "下一页",
                        col == 0 ? historyOffset > 0 : historyOffset + rows < size,
                        () -> {
                            historyOffset += step;
                            rebuildCallback.run();
                        });
                addWidget.accept(button);
            }
            return;
        }

        target = "";
        if (minecraft.player != null && ProjectileUtil.getHitResultOnViewVector(minecraft.player,
                e -> e instanceof Player p && !p.isSpectator(), 5.0) instanceof EntityHitResult hit
                && hit.getEntity() instanceof Player p) {
            target = p.getGameProfile().getName();
        }
        if (tab == 5) {
            walletButtons(addWidget);
            return;
        }
        if (data.getBoolean("finished")) return;
        if (tab == 3 && hasBill) {
            addWidget.accept(actionButton(left, bottom - 22, span, "查看待签单据", true, () -> openPage(5)));
            return;
        }
        if (tab == 2 && hasQuestion) {
            choice(addWidget, 0, data.getString("slow") + "  +1", "slow", data.getInt("vote") == 1);
            choice(addWidget, 1, data.getString("go") + "  +0", "go", data.getInt("vote") == -1);
        } else if (tab == 3) {
            var scene = data.getCompound("case");
            int count = scene.getInt("count");
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            for (int i = 0; i < count; i++) {
                int row = i / 2;
                String key = scene.getString("cmd" + i);
                boolean isP2pTrade = scene.getBoolean("trade" + i);
                boolean isPureGift = scene.getBoolean("gift" + i);
                String label = scene.getString("label" + i);
                int w = span / 2 - 2;
                if (isP2pTrade || isPureGift) {
                    String peerJob = scene.getString((isP2pTrade ? "tradePeer" : "giftPeer") + i);
                    String itemTitleRaw = scene.getString((isP2pTrade ? "tradeTitle" : "giftTitle") + i);
                    String menuName = isP2pTrade ? "交易" : "赠送";
                    String kindLabel = isP2pTrade ? "面对面交易" : "面对面无偿交物";
                    String prefixTag = isP2pTrade ? "§6白榆交易 · §r" : "§6白榆交物 · §r";
                    String guideLabel = label + "（长按" + holdKey + "）";
                    addWidget.accept(actionButton(left + i % 2 * (w + 4), bottom - 46 + row * 24, w,
                            guideLabel, true, () -> {
                                String targetJob = peerJob.isBlank() ? "对应乘客" : peerJob;
                                String itemTitle = itemTitleRaw.isBlank() ? label : itemTitleRaw;
                                tradeGuideNotice = "「" + itemTitle + "」为" + kindLabel + "：请走近「" + targetJob
                                        + "」，对准后长按 [" + holdKey + "] 选择「" + menuName + "」发起与签收。";
                                tradeGuideUntil = Util.getMillis() + 5500L;
                                if (minecraft != null && minecraft.player != null) {
                                    minecraft.player.displayClientMessage(Component.literal(prefixTag + tradeGuideNotice), false);
                                }
                            }));
                } else {
                    addWidget.accept(actionButton(left + i % 2 * (w + 4), bottom - 46 + row * 24, w,
                            label, true, () -> send("act " + key)));
                }
            }
            if (count <= 2) {
                choice(addWidget, 0, target.isEmpty() ? "长按 " + holdKey + " 面对面见证" : "见证 · " + target, "meet " + target, target.isEmpty());
                choice(addWidget, 1, rehearsal ? "试演进度" : "行车与结局", "", false);
            }
        } else if (tab != 2) {
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            choice(addWidget, 0, target.isEmpty() ? "长按 " + holdKey + " 面对面见证" : "见证 · " + target, "meet " + target, target.isEmpty());
            if (personal && tab == 0) {
                addWidget.accept(actionButton(left + span / 2 + 2, bottom - 22, span / 2 - 2,
                        actionTab + " →", true, () -> openPage(3)));
            } else if (data.getBoolean("repair")) {
                choice(addWidget, 1, "共同抢修", "repair " + target, target.isEmpty());
            } else {
                choice(addWidget, 1, "行车表决", "", false);
            }
        }
    }

    public void tick(@Nullable Runnable onEmpty) {
        if (ClientStateCache.story.isEmpty()) {
            if (onEmpty != null) {
                onEmpty.run();
            } else if (data != ClientStateCache.story) {
                data = ClientStateCache.story;
                rebuildCallback.run();
            }
            return;
        }
        if (data != ClientStateCache.story || filterChanged) {
            boolean typing = isTyping();
            int cursor = typing && search != null ? search.getCursorPosition() : 0;
            filterChanged = false;
            var incoming = ClientStateCache.story;
            boolean hadBill = data.getCompound("wallet").contains("bill");
            boolean hasBill = incoming.getCompound("wallet").contains("bill");
            if (incoming.getBoolean("finished")) tab = 2;
            else if (hasBill && !hadBill) {
                if (embedded && openWalletCallback != null) {
                    data = incoming;
                    openWalletCallback.run();
                    return;
                }
                tab = 5;
            } else if (tab == 5 && hadBill && !hasBill) {
                tab = data.getCompound("wallet").getBoolean("gift") ? 5 : 3;
                receiptOffset = 0;
            } else if ((tab < 3 || tab == 4) && incoming.contains("question") && !data.contains("question")) {
                tab = 2;
            }
            rebuildCallback.run();
            if (typing && tab == 6 && search != null) {
                if (minecraft != null && minecraft.screen != null) {
                    minecraft.screen.setFocused(search);
                }
                search.setCursorPosition(cursor);
                search.setHighlightPos(cursor);
            }
        }
    }

    public void render(GuiGraphics g, float alpha) {
        this.renderAlpha = Mth.clamp(alpha, 0f, 1f);
        if (renderAlpha <= .02f) return;

        if (!embedded) {
            g.fill(left - 10, top - 8, left + span + 10, bottom + 8, black(.80f * renderAlpha));
            outline(g, left - 10, top - 8, left + span + 10, bottom + 8, white(.26f * renderAlpha));
            g.fill(left - 10, top - 8, left + span + 10, top - 7, white(.78f * renderAlpha));
        }

        if (data == null || data.isEmpty()) {
            int y = top + 12;
            g.drawString(font, Component.literal("白榆人物卡").withStyle(ChatFormatting.BOLD), left, y, white(renderAlpha), false);
            g.fill(left, y + 14, left + span, y + 15, white(.28f * renderAlpha));
            g.drawString(font, "当前对局尚未分配人物卡，或正等待车次数据同步。", left, y + 26, white(.68f * renderAlpha), false);
            return;
        }

        String headerTitle = data.getString("title");
        if (!headerTitle.isEmpty()) {
            g.drawString(font, Component.literal(headerTitle).withStyle(ChatFormatting.BOLD), left + 2, top, white(renderAlpha), false);
        } else {
            g.drawString(font, Component.literal("白榆线 · 人物卡").withStyle(ChatFormatting.BOLD), left + 2, top, white(renderAlpha), false);
        }
        boolean showPending = tab != 7 && tab != 6 && received(data) > 0 && !data.getBoolean("finished");
        if (showPending) {
            String text = "待回应 " + received(data);
            int x = left + span - 2 - font.width(text);
            g.fill(x - 6, top - 2, left + span, top + 11, black(.65f * renderAlpha));
            g.fill(x - 6, top - 2, x - 4, top + 11, white(renderAlpha));
            g.drawString(font, text, x, top, white(renderAlpha), false);
        } else {
            String caption = data.getBoolean("rehearsal") ? "单案试演" : "白榆线";
            g.drawString(font, caption, left + span - font.width(caption) - 2, top, white(.66f * renderAlpha), false);
        }

        int y = top + 41;
        var wallet = data.getCompound("wallet");
        boolean first = data.contains("wallet") && !wallet.getBoolean("opened") && !data.getBoolean("finished");
        if (tab == 6) {
            renderDirectory(g);
        } else if (tab == 7) {
            renderInvites(g, y);
        } else if (tab == 5) {
            renderWallet(g, y);
        } else if (tab == 0) {
            y = accentedLine(g, y, data.getString("identity"), white(renderAlpha), true);
            y = line(g, y, data.getString("task"), white(.88f * renderAlpha));
            y = line(g, y, "先找  " + data.getString("target"), white(.94f * renderAlpha));
            y = line(g, y, data.getString("line"), white(.82f * renderAlpha));
            y = line(g, y, "同一件事  " + data.getString("cast"), white(.72f * renderAlpha));
            if (!data.getBoolean("finished")) {
                String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
                if (first) y = accentedLine(g, y, "手持「" + wallet.getString("prop") + "」右键，或选上方行动页。", white(.96f * renderAlpha), false);
                var scene = data.getCompound("case");
                if (scene.contains("history")) {
                    y = optionalLine(g, y, "会面　" + scene.getString("meetings"), white(.78f * renderAlpha));
                    optionalLine(g, y, "先提交首步，再走近对准乘客长按 [" + holdKey + "] 选「见证」双向确认。", white(.66f * renderAlpha));
                } else if (!first) {
                    line(g, y, "按行动页提示，五格内对准彼此长按 [" + holdKey + "] 选「见证」确认。", white(.78f * renderAlpha));
                }
            }
        } else if (tab == 1) {
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            y = accentedLine(g, y, "故交  " + data.getString("friend"), white(renderAlpha), true);
            y = line(g, y, data.getString("memory"), white(.86f * renderAlpha));
            y = line(g, y, data.getString("action"), white(.96f * renderAlpha));
            y = line(g, y, data.getBoolean("friendAway") ? "故交已缺席，可另找一位案外乘客长按 [" + holdKey + "] 选「见证」。" :
                    data.contains("case") ? "末段可找案外乘客转托故交。心愿须亲自决定。" :
                    data.getBoolean("substitute") ? "已开放转托，可请新乘客长按 [" + holdKey + "] 见证尚未完成的一项。" : "最后三成时间可转托。心愿和故交需不同的人见证。",
                    white(.72f * renderAlpha));
            line(g, y, "误点后，抢修与担保两人可面对面长按 [" + holdKey + "] 选「见证 → 共同抢修」，全车限一次。", white(.66f * renderAlpha));
        } else if (tab == 4) {
            var lines = historyLines();
            int rows = historyRows();
            y = accentedLine(g, y, "获准查看的往来  ·  " + (historyOffset / rows + 1) + " / " + Math.max(1, (lines.size() + rows - 1) / rows),
                    white(renderAlpha), true);
            for (int i = historyOffset; i < Math.min(lines.size(), historyOffset + rows); i++) {
                g.drawString(font, lines.get(i), left + 4, y, white(.86f * renderAlpha), false);
                y += 12;
            }
        } else if (tab == 3 || (data.getBoolean("rehearsal") && !data.contains("question"))) {
            CompoundTag scene = data.getCompound("case");
            String outcome = scene.getString("outcome");
            y = accentedLine(g, y, outcome.isEmpty() ? "○ 心愿未完成" : "✓ " + outcome, white(renderAlpha), true);
            if (first && tab == 3) y = line(g, y, "首步请手持「" + wallet.getString("prop") + "」", white(.92f * renderAlpha));
            else y = line(g, y, scene.getString("status"), white(.86f * renderAlpha));
            if (data.getBoolean("finished") || tab == 2) {
                y = line(g, y, data.contains("end") ? data.getString("end") : "全员收尾或时间用尽后自动结算。", white(.74f * renderAlpha));
            } else {
                y = line(g, y, wallet.contains("bill") ? "你有一笔待签单据，办完或取消后才能继续行动。" : scene.getString("next"),
                        white(.94f * renderAlpha));
                if (scene.contains("away")) {
                    long grace = leftSeconds(scene.getLong("until"));
                    y = optionalLine(g, y, scene.getString("away") + "离线 · " + (grace > 0 ? "等候重连 " + grace + " 秒" : "可继续在场者的剧情"),
                            tint(ALERT_RGB, .95f * renderAlpha));
                }
                y = optionalLine(g, y, data.getString("remaining"), white(.78f * renderAlpha));
                y = optionalLine(g, y, scene.getString("readers"), white(.74f * renderAlpha));
                if (scene.contains("meetings")) y = optionalLine(g, y, "会面　" + scene.getString("meetings"), white(.80f * renderAlpha));
                if (scene.getInt("count") > 0 && !wallet.contains("bill") && scene.contains("history")) {
                    boolean hasP2pTrade = false;
                    boolean hasPureGift = false;
                    boolean hasCounterBill = false;
                    for (int i = 0; i < scene.getInt("count"); i++) {
                        if (scene.getBoolean("trade" + i)) {
                            hasP2pTrade = true;
                        } else if (scene.getBoolean("gift" + i)) {
                            hasPureGift = true;
                        } else if (scene.getString("label" + i).startsWith("◇")) {
                            hasCounterBill = true;
                        }
                    }
                    String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
                    String hint;
                    if (hasP2pTrade && hasPureGift) {
                        hint = "乘客交易与交物请面对对方长按 [" + holdKey + "] 选「交易 / 赠送」；普通与柜台项在此提交。";
                    } else if (hasP2pTrade) {
                        hint = "含钱物的乘客交易请面对对方长按 [" + holdKey + "] 选「交易」办理；普通与柜台项在此提交。";
                    } else if (hasPureGift) {
                        hint = "乘客间无偿交物请面对对方长按 [" + holdKey + "] 选「赠送」办理；普通与柜台项在此提交。";
                    } else if (hasCounterBill) {
                        hint = "普通选项提交即锁定。◇ 站务柜台项先看单据，本人确认后生效。";
                    } else {
                        hint = "普通选项提交即锁定。需要会面见证时对准乘客长按 [" + holdKey + "] 选「见证」。";
                    }
                    y = optionalLine(g, y, hint, white(.66f * renderAlpha));
                }
            }
            optionalLine(g, y, scene.getString("cast"), white(.68f * renderAlpha));
        } else {
            y = accentedLine(g, y, data.getString("result"), white(renderAlpha), true);
            if (!data.getBoolean("rehearsal")) y = line(g, y, "你的期望  " + data.getString("wish"), white(.84f * renderAlpha));
            if (data.contains("question")) {
                y = line(g, y, data.getString("question"), white(.96f * renderAlpha));
                int seconds = secondsLeft();
                int vote = data.getInt("vote");
                y = line(g, y, (vote == 0 ? "未投" : ("已选 " + data.getString(vote == 1 ? "slow" : "go")))
                        + " · " + data.getInt("weight") + " 票权 · " + seconds + " 秒后截止", white(renderAlpha));
                y = line(g, y, data.getBoolean("rehearsal") ? "试演投票 · 全员投票或倒计时结束后结算。" :
                        "左项增加一格误点。平票时第二次选左，其余选右。", white(.72f * renderAlpha));
                if (data.contains("reports")) line(g, y, data.getString("reports"), white(.78f * renderAlpha));
            } else {
                y = line(g, y, data.contains("end") ? data.getString("end") : data.contains("case")
                        ? "须完成职业心愿，再达成故交或行车任一项。" : "三项达成两项即如愿。误点三格会滞留。", white(.82f * renderAlpha));
                if (data.contains("case") && data.getBoolean("personal")) {
                    y = line(g, y, data.getCompound("case").getString("outcome"), white(renderAlpha));
                }
                line(g, y, data.getString("log").isEmpty() ? data.getString("intro") : data.getString("log"), white(.74f * renderAlpha));
            }
        }

        String banner = "";
        if ((tab == 5 || tab == 3) && !data.getBoolean("finished") && wallet.contains("warning")
                && minecraft.level != null && minecraft.level.getGameTime() < wallet.getLong("warnUntil")) {
            banner = wallet.getString("warning");
        } else if (tab == 3 && !data.getBoolean("finished") && !tradeGuideNotice.isEmpty()
                && Util.getMillis() < tradeGuideUntil) {
            banner = tradeGuideNotice;
        }
        if (!banner.isEmpty()) {
            int start = bottom - 49 - font.split(Component.literal(banner), span - 14).size() * 12;
            g.fill(left, start - 3, left + span, bottom - 47, black(.76f * renderAlpha));
            g.fill(left, start - 3, left + 2, bottom - 47, tint(ALERT_RGB, renderAlpha));
            line(g, start, banner, tint(ALERT_RGB, renderAlpha));
        }
    }

    private Button actionButton(int x, int y, int w, String label, boolean enabled, Runnable run) {
        var b = Button.builder(Component.literal(label), v -> run.run())
                .bounds(x, y, w, 20)
                .build(builder -> new RailButton(builder, false, false));
        b.active = enabled;
        return b;
    }

    private void walletButton(Consumer<AbstractWidget> addWidget, int x, int y, int w, String label, String cmd, boolean enabled) {
        addWidget.accept(actionButton(x, y, w, label, enabled, () -> send(cmd)));
    }

    private int receiptRows() {
        return Math.max(1, (bottom - top - 147) / 12);
    }

    private List<FormattedCharSequence> receipts() {
        var wallet = data.getCompound("wallet");
        String items = wallet.getString("lots"), history = wallet.getString("history");
        String body = "持有 · " + (items.isBlank() ? "无" : items) + "\n" + (history.isBlank() ? "还没有收付记录。" : history);
        if (wallet.getInt("reserve") > 0 && !data.getBoolean("finished")) {
            body = "自愿转账须留足退款金 " + wallet.getInt("reserve") + " 枚。\n" + body;
        }
        return font.split(Component.literal(body), span - 12);
    }

    private void walletButtons(Consumer<AbstractWidget> addWidget) {
        var w = data.getCompound("wallet");
        String token = w.getString("bill");
        if (!token.isEmpty()) {
            walletButton(addWidget, left, bottom - 22, span / 2 - 2, w.getString("confirm"), "confirm " + token, !w.getBoolean("waiting"));
            walletButton(addWidget, left + span / 2 + 2, bottom - 22, span / 2 - 2, "取消或拒绝", "cancel " + token, true);
            return;
        }
        int size = receipts().size(), rows = receiptRows();
        receiptOffset = Math.clamp(receiptOffset, 0, Math.max(0, size - 1));
        for (int i = 0; i < 2; i++) {
            int delta = i == 0 ? -rows : rows;
            addWidget.accept(actionButton(left + i * span / 4, bottom - 22, span / 4 - 2,
                    i == 0 ? "上一页" : "下一页",
                    i == 0 ? receiptOffset > 0 : receiptOffset + rows < size,
                    () -> {
                        receiptOffset += delta;
                        rebuildCallback.run();
                    }));
        }
        if (data.getBoolean("finished")) return;
        walletButton(addWidget, left + span / 2, bottom - 22, span / 2, "按账本补领", "reissue", true);
        int i = 0;
        for (int price : new int[]{1, 3, 6}) {
            walletButton(addWidget, left + i++ * span / 3, bottom - 46, span / 3 - 2,
                    "转 " + price + " 枚", "pay " + target + " " + price,
                    !target.isEmpty() && price <= w.getInt("coins") - w.getInt("reserve"));
        }
    }

    private void renderWallet(GuiGraphics g, int y) {
        var w = data.getCompound("wallet");
        String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
        y = accentedLine(g, y, "白榆钱袋　" + w.getInt("coins") + " 枚铜币　·　本趟有效", white(renderAlpha), true);
        if (w.contains("bill")) {
            y = line(g, y, (w.getBoolean("gift") ? "自愿转账 · " : "办理对象 · ") + w.getString("partner"), white(.92f * renderAlpha));
            y = line(g, y, w.getString("summary"), white(.82f * renderAlpha));
            if (w.contains("after")) {
                int after = w.getInt("after");
                y = line(g, y, w.getString("terms"), white(.84f * renderAlpha));
                y = line(g, y, after < 0 ? "还差 " + (-after) + " 枚。请取消后找人资助，或改选其他方案。"
                                : "签收后你的余额　" + w.getInt("coins") + " → " + after + " 枚",
                        after < 0 ? tint(ALERT_RGB, renderAlpha) : white(renderAlpha));
                if (w.contains("proof")) y = line(g, y, "请将「" + w.getString("proof") + "」留在快捷栏。", white(.80f * renderAlpha));
            }
            long leftTicks = minecraft.level == null ? 600 : w.getLong("expires") - minecraft.level.getGameTime();
            y = line(g, y, "剩余 " + Math.max(0, (leftTicks + 19) / 20) + " 秒　·　取消不扣款、不推进任务", white(.92f * renderAlpha));
            String f2fMenu = w.getBoolean("gift") ? "转账" : w.getBoolean("pureGift") ? "赠送" : "交易";
            line(g, y, w.getBoolean("waiting")
                    ? "已送交。留在五格内，等对方长按 [" + holdKey + "] 选「" + f2fMenu + "」或打开待签确认。"
                    : StoryScreen.isFaceToFaceBill(w)
                            ? "可在此确认，或面对对方长按 [" + holdKey + "] 选「" + f2fMenu + "」签收。"
                            : "站务柜台项由本人在此确认。", white(.74f * renderAlpha));
        } else {
            if (!data.getBoolean("finished")) {
                y = line(g, y, target.isEmpty()
                                ? "转账请对准乘客长按 [" + holdKey + "] 选「转账」（或对准开卡）。◇ 代表收付或交物。"
                                : "自愿转账给 " + target + " · 不抵任务款",
                        white(.74f * renderAlpha));
            }
            var lines = receipts();
            for (int i = receiptOffset; i < Math.min(lines.size(), receiptOffset + receiptRows()); i++) {
                g.drawString(font, lines.get(i), left + 4, y, white(.86f * renderAlpha), false);
                y += 12;
            }
        }
    }

    private void choice(Consumer<AbstractWidget> addWidget, int col, String label, String cmd, boolean disabled) {
        int w = span / 2 - 2;
        addWidget.accept(actionButton(left + col * (w + 4), bottom - 22, w, label, !disabled, () -> {
            if (cmd.isEmpty()) {
                openPage(2);
                return;
            }
            send(cmd);
            closeCallback.run();
        }));
    }

    private int historyRows() {
        return Math.max(1, (bottom - top - 84) / 12);
    }

    private List<FormattedCharSequence> historyLines() {
        String history = data.getCompound("case").getString("history");
        return font.split(Component.literal(history.isEmpty() ? "还没有收到答复。" : history), span - 12);
    }

    private int accentedLine(GuiGraphics g, int y, String text, int color, boolean bold) {
        if (text.isBlank()) return y;
        var comp = bold ? Component.literal(text).withStyle(ChatFormatting.BOLD) : Component.literal(text);
        var parts = font.split(comp, span - 16);
        int barHeight = Math.max(9, parts.size() * 12 - 3);
        g.fill(left, y, left + 2, y + barHeight, white(.88f * renderAlpha));
        for (var part : parts) {
            g.drawString(font, part, left + 8, y, color, false);
            y += 12;
        }
        return y + 4;
    }

    private int line(GuiGraphics g, int y, String text, int color) {
        if (text.isBlank()) return y;
        for (var part : font.split(Component.literal(text), span - 12)) {
            g.drawString(font, part, left + 4, y, color, false);
            y += 12;
        }
        return y + 4;
    }

    private int optionalLine(GuiGraphics g, int y, String text, int color) {
        if (text.isBlank() || y + font.split(Component.literal(text), span - 12).size() * 12 > bottom - 48) return y;
        return line(g, y, text, color);
    }

    private void send(String cmd) {
        if (minecraft != null && minecraft.player != null) {
            minecraft.player.connection.sendCommand("appletrain:story " + cmd);
        }
    }

    private void openPage(int index) {
        if (index == 5 && embedded && openWalletCallback != null) {
            openWalletCallback.run();
            return;
        }
        tab = index;
        rebuildCallback.run();
    }

    private int directoryRows() {
        return Math.min(6, Math.max(1, (bottom - top - 126) / 24));
    }

    private void directoryButtons(Consumer<AbstractWidget> addWidget) {
        search = new EditBox(font, left + 3, top + 41, span - 61, 18, Component.literal("查找乘客"));
        search.setMaxLength(32);
        search.setHint(Component.literal("职业、姓名、玩家名或房号"));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            directoryPage = 0;
            filterChanged = true;
        });
        addWidget.accept(search);
        addWidget.accept(actionButton(left + span - 53, top + 40, span > 350 ? 52 : 51, "清空",
                !query.isBlank(), () -> search.setValue("")));
        matches.clear();
        for (Tag t : data.getList("directory", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) t;
            String name = row.getString("job") + " " + row.getString("name") + " " + row.getString("player") + " " + row.getInt("room") + "号房";
            String value = query.strip().toLowerCase(Locale.ROOT);
            if (value.matches("[0-9]+") ? value.equals(Integer.toString(row.getInt("room")))
                    : name.toLowerCase(Locale.ROOT).contains(value)) {
                matches.add(row);
            }
        }
        int rows = directoryRows();
        directoryPage = Math.clamp(directoryPage, 0, Math.max(0, (matches.size() - 1) / rows));
        var guide = data.getCompound("guide");
        boolean looking = !guide.isEmpty();
        boolean requested = false;
        for (Tag t : invitations(data)) {
            var i = (CompoundTag) t;
            if (!i.getBoolean("incoming") && i.getString("kind").equals("寻人")) requested = true;
        }
        for (int k = 0; k < rows && directoryPage * rows + k < matches.size(); k++) {
            var row = matches.get(directoryPage * rows + k);
            boolean off = row.contains("offline");
            int id = row.getInt("id");
            addWidget.accept(actionButton(left + span - 53, top + 81 + 24 * k, 52,
                    off ? "离线" : "约见", !off && !looking && !requested, () -> {
                        send("locate " + id);
                        openPage(7);
                    }));
        }
        addWidget.accept(actionButton(left, bottom - 22, span / 4 - 2, "上一页", directoryPage > 0, () -> {
            directoryPage--;
            rebuildCallback.run();
        }));
        addWidget.accept(actionButton(left + span / 4, bottom - 22, span / 4 - 2, "下一页", (directoryPage + 1) * rows < matches.size(), () -> {
            directoryPage++;
            rebuildCallback.run();
        }));
        addWidget.accept(actionButton(left + span / 2, bottom - 22, span / 2, looking ? "结束寻人" : "查看提醒", true, () -> {
            if (looking) send("decline " + guide.getString("token"));
            else openPage(7);
        }));
    }

    private void renderDirectory(GuiGraphics g) {
        int rows = directoryRows();
        String guide = guidance(data.getCompound("guide"));
        line(g, top + 66, "找到 " + matches.size() + " 人　·　" + (directoryPage + 1) + " / " + Math.max(1, (matches.size() + rows - 1) / rows)
                + " 页　·　先找 / 同案 / 故交优先", white(.78f * renderAlpha));
        if (matches.isEmpty()) line(g, top + 92, "没有匹配的乘客。试试职业中的一个字。", white(.68f * renderAlpha));
        for (int k = 0; k < rows && directoryPage * rows + k < matches.size(); k++) {
            var row = matches.get(directoryPage * rows + k);
            int y = top + 81 + 24 * k;
            int relation = row.getInt("relation");
            String badge = switch (relation) {
                case 0 -> "先找";
                case 1 -> "同案";
                case 2 -> "故交";
                default -> "乘客";
            };
            g.fill(left, y, left + span - 57, y + 20, black((k % 2 == 0 ? .42f : .26f) * renderAlpha));
            if (relation == 0) {
                g.fill(left, y, left + 2, y + 20, white(renderAlpha));
            } else {
                g.fill(left, y + 19, left + span - 57, y + 20, white(.14f * renderAlpha));
            }
            g.drawString(font, badge, left + 6, y + 6, white((relation == 0 ? 1f : relation <= 2 ? .82f : .56f) * renderAlpha), false);
            String who = row.getInt("room") + " 号 · " + row.getString("job") + " " + row.getString("name") + "  " + row.getString("player");
            g.drawString(font, font.plainSubstrByWidth(who, span - 92), left + 31, y + 6,
                    white((row.contains("offline") ? .44f : .90f) * renderAlpha), false);
        }
        line(g, bottom - 38, guide.isEmpty() ? "双方同意后，互看方向和距离 60 秒。" : guide, white(.76f * renderAlpha));
    }

    private void inviteButtons(Consumer<AbstractWidget> addWidget) {
        var list = invitations(data);
        var guide = data.getCompound("guide");
        if (list.isEmpty()) {
            if (!guide.isEmpty()) {
                addWidget.accept(actionButton(left, bottom - 22, span / 2 - 2, "结束寻人", true,
                        () -> send("decline " + guide.getString("token"))));
            } else {
                addWidget.accept(actionButton(left, bottom - 22, span / 2 - 2, "去寻人", true, () -> openPage(6)));
            }
            if (data.getCompound("wallet").contains("bill")) {
                addWidget.accept(actionButton(left + span / 2 + 2, bottom - 22, span / 2 - 2, "查看待签", true, () -> openPage(5)));
            } else {
                addWidget.accept(actionButton(left + span / 2 + 2, bottom - 22, span / 2 - 2, "返回行动", true, () -> openPage(3)));
            }
            return;
        }
        invitePage = Math.clamp(invitePage, 0, list.size() - 1);
        var i = list.getCompound(invitePage);
        String token = i.getString("token");
        if (list.size() > 1) {
            addWidget.accept(actionButton(left, bottom - 46, span / 2 - 2, "上一条", invitePage > 0, () -> {
                invitePage--;
                rebuildCallback.run();
            }));
            addWidget.accept(actionButton(left + span / 2 + 2, bottom - 46, span / 2 - 2, "下一条", invitePage + 1 < list.size(), () -> {
                invitePage++;
                rebuildCallback.run();
            }));
        }
        boolean incoming = i.getBoolean("incoming");
        if (incoming) {
            addWidget.accept(actionButton(left, bottom - 22, span / 2 - 2,
                    i.getString("kind").equals("寻人") ? "同意寻人" : "确认" + i.getString("kind"),
                    true, () -> send("accept " + token)));
        } else {
            addWidget.accept(actionButton(left, bottom - 22, span / 2 - 2, "返回行动", true, () -> openPage(3)));
        }
        addWidget.accept(actionButton(left + span / 2 + 2, bottom - 22, span / 2 - 2,
                incoming ? "婉拒" : "撤回邀请", true, () -> send("decline " + token)));
    }

    private void renderInvites(GuiGraphics g, int y) {
        var list = invitations(data);
        String guide = guidance(data.getCompound("guide"));
        String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
        if (!list.isEmpty()) {
            var i = list.getCompound(invitePage);
            String kind = i.getString("kind");
            boolean incoming = i.getBoolean("incoming");
            y = accentedLine(g, y, kind + "邀请　·　" + (invitePage + 1) + " / " + list.size() + "　·　剩余 " + leftSeconds(i.getLong("expires")) + " 秒",
                    white(renderAlpha), true);
            y = line(g, y, (incoming ? "来自　" : "已发给　") + i.getString("who"), white(.92f * renderAlpha));
            y = line(g, y, switch (kind) {
                case "寻人" -> "同意后双方共享方向和距离 60 秒。随时可结束，见面后仍须另做见证。";
                case "抢修" -> "双方同意共同抢修，追回一格误点（也可面对面长按 [" + holdKey + "] 选「见证」确认）。";
                case "案外见证" -> "只为案外剧情作证，不计入故交，也不替对方签收（也可面对面长按 [" + holdKey + "] 确认）。";
                default -> "请在五格内、视线无遮挡时确认（也可面对面长按 [" + holdKey + "] 选「见证」）。会面不等于付款或交物。";
            }, white(.78f * renderAlpha));
            if (!incoming) y = line(g, y, "等待对方长按 [" + holdKey + "] 或在「提醒」回应，也可以随时撤回。", white(.68f * renderAlpha));
        } else if (data.getCompound("wallet").contains("bill")) {
            var bill = data.getCompound("wallet");
            String f2fMenu = bill.getBoolean("gift") ? "转账" : bill.getBoolean("pureGift") ? "赠送" : "交易";
            y = accentedLine(g, y, f2fMenu + " · " + bill.getString("party") + "　剩余 " + leftSeconds(bill.getLong("expires")) + " 秒",
                    white(renderAlpha), true);
            y = line(g, y, bill.getString("summary"), white(.88f * renderAlpha));
            y = line(g, y, StoryScreen.isFaceToFaceBill(bill)
                    ? "可面对对方长按 [" + holdKey + "] 选「" + f2fMenu + "」，或在"
                            + (embedded && openWalletCallback != null ? "「03 金币钱物」" : "「待签」") + "核对处理。"
                    : (embedded && openWalletCallback != null
                            ? "请在「03 金币钱物」核对并处理这笔柜台单据。"
                            : "请在「待签」核对并处理这笔柜台单据。"), white(.76f * renderAlpha));
        } else if (guide.isEmpty()) {
            y = accentedLine(g, y, "当前没有待回应的邀请", white(renderAlpha), true);
            y = line(g, y, "寻人约见在此回应；面对面见证、赠送、交易、转账与委托均可对准乘客长按 [" + holdKey + "] 办理。",
                    white(.74f * renderAlpha));
        }
        if (!guide.isEmpty()) {
            y = optionalLine(g, y, "寻人中　" + guide, white(renderAlpha));
            y = optionalLine(g, y, "关闭后看左上方指引。到达后，对准乘客长按 [" + holdKey + "] 选「见证」发起确认。", white(.74f * renderAlpha));
        }
        optionalLine(g, y, notice(data), white(.88f * renderAlpha));
    }

    public static String alertSummary(@Nullable CompoundTag card) {
        if (card == null || card.isEmpty() || card.getBoolean("finished")) return "";
        if (card.getCompound("wallet").contains("bill")) return "待签";
        return storyAlertSummary(card);
    }

    /** Alert badge for page 02 (character card), excluding bill alerts owned by page 03 (wallet). */
    public static String storyAlertSummary(@Nullable CompoundTag card) {
        if (card == null || card.isEmpty() || card.getBoolean("finished")) return "";
        int incoming = received(card);
        if (incoming > 0) return "待回应 " + incoming;
        if (card.contains("question")) return "表决中";
        return "";
    }

    static int secondsLeft() {
        var p = Minecraft.getInstance().player;
        if (p == null) return 0;
        return Math.max(0, (p.level().getData(ModAttachments.GAME_TIME).getTime() - ClientStateCache.story.getInt("close") + 19) / 20);
    }

    public static ListTag invitations(CompoundTag card) {
        return card.getList("invites", Tag.TAG_COMPOUND);
    }

    static int received(CompoundTag card) {
        int count = 0;
        for (var value : invitations(card)) if (((CompoundTag) value).getBoolean("incoming")) count++;
        return count;
    }

    public static long leftSeconds(long expiry) {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : Math.max(0, (expiry - level.getGameTime() + 19) / 20);
    }

    public static String notice(CompoundTag card) {
        return leftSeconds(card.getLong("noticeUntil")) > 0 ? card.getString("notice") : "";
    }

    public static String guidance(CompoundTag guide) {
        var player = Minecraft.getInstance().player;
        if (player == null || guide.isEmpty()) return "";
        long time = leftSeconds(guide.getLong("expires"));
        if (time <= 0) return "";
        float angle = Mth.wrapDegrees(guide.getInt("angle") - player.getYRot());
        int height = guide.getInt("height"), distance = guide.getInt("distance");
        String turn = distance <= 1 ? "身边" : Math.abs(angle) < 18 ? "前方" : Math.abs(angle) > 155 ? "身后"
                : (angle > 0 ? "右转 " : "左转 ") + Math.round(Math.abs(angle)) + "°";
        return guide.getString("who") + " · " + turn + " · " + distance + " 格"
                + (Math.abs(height) < 2 ? "" : height > 0 ? " 上层" : " 下层") + " · " + time + "s";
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
