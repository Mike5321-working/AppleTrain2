package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Monochrome railway-styled coin &amp; ledger panel displayed as top-level page 03 inside
 * {@link com.mike5321.appletrain.client.screen.PassengerScreen}.
 * All mutations remain server-authoritative via {@code appletrain:story} commands.
 */
public final class WalletPanel {
    private static final int ALERT_RGB = 0xF5DEC0;
    private static final int BASE_COINS = 12;

    private final class RailButton extends Button {
        private final boolean primary;

        private RailButton(Button.Builder builder, boolean primary) {
            super(builder);
            this.primary = primary;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float dt) {
            float a = renderAlpha;
            if (a <= .02f) return;
            var f = Minecraft.getInstance().font;
            int x1 = getX(), y1 = getY(), x2 = getRight(), y2 = getBottom();
            boolean focus = active && isHoveredOrFocused();
            int fill = !active ? black(.26f * a)
                    : focus ? black(.68f * a)
                    : primary ? black(.56f * a)
                    : black(.44f * a);
            int border = !active ? white(.18f * a)
                    : focus ? white(.92f * a)
                    : primary ? white(.74f * a)
                    : white(.38f * a);
            g.fill(x1, y1, x2, y2, fill);
            if (focus) {
                g.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, white(.08f * a));
            }
            outline(g, x1, y1, x2, y2, border);
            if (focus || (primary && active)) {
                g.fill(x1, y1, x1 + 2, y2, white((focus ? 1f : .86f) * a));
            }
            int textColor = !active ? white(.38f * a)
                    : (focus || primary) ? white(a)
                    : white(.88f * a);
            if (f.width(getMessage()) <= getWidth() - 6) {
                g.drawString(f, getMessage(),
                        getX() + (getWidth() - f.width(getMessage())) / 2,
                        getY() + (getHeight() - f.lineHeight) / 2, textColor, false);
            } else {
                renderString(g, f, textColor);
            }
        }
    }

    private Minecraft minecraft;
    private Font font;
    private Runnable rebuildCallback = () -> {};
    private int left, top, span, bottom;
    private int receiptOffset;
    private CompoundTag data = new CompoundTag();
    private String target = "";
    private String customAmount = "";
    private float renderAlpha = 1f;
    private @Nullable EditBox amountBox;
    private @Nullable Button customPayButton;

    public static String navBadge(@Nullable CompoundTag card) {
        if (card == null || !card.contains("wallet")) return "";
        var wallet = card.getCompound("wallet");
        if (!card.getBoolean("finished") && wallet.contains("bill")) return "待签";
        return wallet.getInt("coins") + " 枚";
    }

    public static boolean navUrgent(@Nullable CompoundTag card) {
        return card != null && !card.getBoolean("finished") && card.getCompound("wallet").contains("bill");
    }

    public boolean isTyping() {
        return amountBox != null && amountBox.isFocused();
    }

    public boolean submitCustomTransfer() {
        if (!isTyping() || data == null || !data.contains("wallet") || data.getBoolean("finished")) {
            return false;
        }
        var wallet = data.getCompound("wallet");
        if (wallet.contains("bill")) return false;
        int spendable = Math.max(0, wallet.getInt("coins") - wallet.getInt("reserve"));
        if (!canCustomPay(spendable)) return false;
        send("pay " + target + " " + parsedCustomAmount());
        return true;
    }

    public void clearWidgetsState() {
        amountBox = null;
        customPayButton = null;
    }

    public void init(Minecraft mc, Font font, int left, int top, int span, int bottom,
                     Consumer<AbstractWidget> addWidget, Runnable rebuild) {
        this.minecraft = mc;
        this.font = font;
        this.left = left;
        this.top = top;
        this.span = span;
        this.bottom = bottom;
        this.rebuildCallback = rebuild;
        this.data = ClientStateCache.story;
        this.amountBox = null;
        this.customPayButton = null;

        if (data == null || !data.contains("wallet")) {
            return;
        }

        target = "";
        if (minecraft.player != null && ProjectileUtil.getHitResultOnViewVector(minecraft.player,
                e -> e instanceof Player p && !p.isSpectator(), 5.0) instanceof EntityHitResult hit
                && hit.getEntity() instanceof Player p) {
            target = p.getGameProfile().getName();
        }

        var wallet = data.getCompound("wallet");
        String token = wallet.getString("bill");
        if (!token.isEmpty()) {
            int half = span / 2 - 2;
            addWidget.accept(actionButton(left, bottom - 22, half, wallet.getString("confirm"),
                    !wallet.getBoolean("waiting"), true, () -> send("confirm " + token)));
            addWidget.accept(actionButton(left + span - half, bottom - 22, half, "取消或拒绝",
                    true, false, () -> send("cancel " + token)));
            return;
        }

        boolean finished = data.getBoolean("finished");
        int coins = wallet.getInt("coins");
        int reserve = wallet.getInt("reserve");
        int spendable = Math.max(0, coins - reserve);

        if (wideLayout()) {
            int leftW = leftColumnWidth();
            int rightX = rightColumnX();
            int rightW = left + span - rightX;

            if (!finished) {
                int quickGap = 4;
                int quickW = (leftW - quickGap * 2) / 3;
                int[] prices = {1, 3, 6};
                for (int i = 0; i < prices.length; i++) {
                    int price = prices[i];
                    int x = left + i * (quickW + quickGap);
                    int w = i == prices.length - 1 ? (left + leftW - x) : quickW;
                    addWidget.accept(actionButton(x, bottom - 74, w, "转 " + price + " 枚",
                            !target.isEmpty() && price <= spendable, false,
                            () -> send("pay " + target + " " + price)));
                }

                int payW = 64;
                int boxW = Math.max(48, leftW - payW - 6);
                amountBox = new EditBox(font, left + 1, bottom - 49, boxW, 18, Component.literal("自定义转账金额"));
                amountBox.setMaxLength(2);
                amountBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
                amountBox.setHint(Component.literal("1-99 枚"));
                amountBox.setValue(customAmount);
                amountBox.setResponder(value -> {
                    customAmount = value;
                    refreshCustomPayState(spendable);
                });
                addWidget.accept(amountBox);

                customPayButton = actionButton(left + leftW - payW, bottom - 50, payW, "自定转账",
                        canCustomPay(spendable), true, () -> {
                            int amount = parsedCustomAmount();
                            if (amount >= 1 && amount <= 99 && !target.isEmpty() && amount <= spendable) {
                                send("pay " + target + " " + amount);
                            }
                        });
                addWidget.accept(customPayButton);

                addWidget.accept(actionButton(left, bottom - 22, leftW, "按账本补领",
                        true, false, () -> send("reissue")));
            }

            List<FormattedCharSequence> lines = historyLines(rightW - 14);
            int rows = wideHistoryRows();
            receiptOffset = Math.clamp(receiptOffset, 0, Math.max(0, lines.size() - 1));
            int navW = (rightW - 4) / 2;
            addWidget.accept(actionButton(rightX, bottom - 22, navW, "上一页",
                    receiptOffset > 0, false, () -> {
                        receiptOffset = Math.max(0, receiptOffset - rows);
                        rebuildCallback.run();
                    }));
            addWidget.accept(actionButton(rightX + rightW - navW, bottom - 22, navW, "下一页",
                    receiptOffset + rows < lines.size(), false, () -> {
                        receiptOffset += rows;
                        rebuildCallback.run();
                    }));
        } else {
            List<FormattedCharSequence> lines = compactReceiptLines();
            int rows = compactReceiptRows();
            receiptOffset = Math.clamp(receiptOffset, 0, Math.max(0, lines.size() - 1));
            int prevNextW = finished ? (span / 2 - 2) : (span / 4 - 2);
            addWidget.accept(actionButton(left, bottom - 22, prevNextW, "上一页",
                    receiptOffset > 0, false, () -> {
                        receiptOffset = Math.max(0, receiptOffset - rows);
                        rebuildCallback.run();
                    }));
            addWidget.accept(actionButton(left + (finished ? span - prevNextW : span / 4), bottom - 22, prevNextW, "下一页",
                    receiptOffset + rows < lines.size(), false, () -> {
                        receiptOffset += rows;
                        rebuildCallback.run();
                    }));
            if (!finished) {
                int reissueX = left + span / 2;
                addWidget.accept(actionButton(reissueX, bottom - 22, left + span - reissueX, "按账本补领",
                        true, false, () -> send("reissue")));
                int[] prices = {1, 3, 6};
                int quickW = span / 3 - 2;
                for (int i = 0; i < prices.length; i++) {
                    int price = prices[i];
                    int x = left + i * (span / 3);
                    int w = i == prices.length - 1 ? (left + span - x) : quickW;
                    addWidget.accept(actionButton(x, bottom - 46, w, "转 " + price + " 枚",
                            !target.isEmpty() && price <= spendable, false,
                            () -> send("pay " + target + " " + price)));
                }
            }
        }
    }

    public void tick() {
        if (data == ClientStateCache.story) {
            return;
        }
        boolean typing = isTyping();
        int cursor = typing && amountBox != null ? amountBox.getCursorPosition() : 0;
        boolean hadBill = data.getCompound("wallet").contains("bill");
        boolean hasBill = ClientStateCache.story.getCompound("wallet").contains("bill");
        if (hadBill != hasBill) {
            receiptOffset = 0;
        }
        data = ClientStateCache.story;
        rebuildCallback.run();
        if (typing && amountBox != null) {
            if (minecraft != null && minecraft.screen != null) {
                minecraft.screen.setFocused(amountBox);
            }
            amountBox.setCursorPosition(cursor);
            amountBox.setHighlightPos(cursor);
        }
    }

    public void render(GuiGraphics g, float alpha) {
        this.renderAlpha = Mth.clamp(alpha, 0f, 1f);
        if (renderAlpha <= .02f) return;

        if (data == null || !data.contains("wallet")) {
            renderEmpty(g);
            return;
        }

        var wallet = data.getCompound("wallet");
        if (wallet.contains("bill")) {
            renderBill(g, wallet);
        } else if (wideLayout()) {
            renderWide(g, wallet);
        } else {
            renderCompact(g, wallet);
        }
        renderWarning(g, wallet);
    }

    private void renderEmpty(GuiGraphics g) {
        int y = top + 12;
        g.drawString(font, Component.literal("金币钱物").withStyle(ChatFormatting.BOLD), left, y, white(renderAlpha), false);
        String tag = "账本未启用";
        g.drawString(font, tag, left + span - font.width(tag), y, white(.52f * renderAlpha), false);
        g.fill(left, y + 14, left + span, y + 15, white(.28f * renderAlpha));

        int cardY = y + 26;
        int cardH = Math.min(72, Math.max(44, bottom - cardY - 12));
        g.fill(left, cardY, left + span, cardY + cardH, black(.34f * renderAlpha));
        g.fill(left, cardY, left + 2, cardY + cardH, white(.76f * renderAlpha));
        int ty = cardY + 10;
        ty = wrapped(g, left + 12, ty, span - 24, "当前对局尚未分配钱物账本，或正等待车次数据同步。", white(.86f * renderAlpha));
        if (ty + 12 < cardY + cardH) {
            wrapped(g, left + 12, ty + 2, span - 24, "白榆线发牌后，每人将获得 12 枚初始铜币与钱袋，可在此查看余额、核对账单、自愿转账及按账本补领。",
                    white(.60f * renderAlpha));
        }
    }

    private void renderBill(GuiGraphics g, CompoundTag w) {
        int coins = w.getInt("coins");
        long leftTicks = minecraft.level == null ? 600 : w.getLong("expires") - minecraft.level.getGameTime();
        long seconds = Math.max(0, (leftTicks + 19) / 20);
        float progress = Mth.clamp(leftTicks / 600f, 0f, 1f);

        g.drawString(font, Component.literal("白榆钱袋  ·  待签账单").withStyle(ChatFormatting.BOLD),
                left + 2, top, white(renderAlpha), false);
        String rightMeta = "当前余额 " + coins + " 枚  ·  剩余 " + seconds + " 秒";
        g.drawString(font, rightMeta, left + span - font.width(rightMeta) - 2, top,
                tint(ALERT_RGB, .95f * renderAlpha), false);

        // Countdown rail across top of bill view.
        g.fill(left, top + 14, left + span, top + 16, white(.20f * renderAlpha));
        g.fill(left, top + 14, left + Math.round(span * progress), top + 16, tint(ALERT_RGB, renderAlpha));

        int cardTop = top + 24;
        int cardBottom = bottom - 30;
        boolean deficit = w.contains("after") && w.getInt("after") < 0;
        g.fill(left, cardTop, left + span, cardBottom, black(.40f * renderAlpha));
        outline(g, left, cardTop, left + span, cardBottom, white(.22f * renderAlpha));
        g.fill(left, cardTop, left + 2, cardBottom, deficit ? tint(ALERT_RGB, renderAlpha) : white(.94f * renderAlpha));

        int x = left + 12;
        int wText = span - 24;
        int y = cardTop + 10;
        String headline = (w.getBoolean("gift") ? "自愿转账  ·  " : "办理对象  ·  ") + w.getString("partner");
        y = wrapped(g, x, y, wText, Component.literal(headline).withStyle(ChatFormatting.BOLD), white(renderAlpha)) + 4;
        y = wrapped(g, x, y, wText, w.getString("summary"), white(.86f * renderAlpha)) + 4;

        if (w.contains("after")) {
            int after = w.getInt("after");
            y = wrapped(g, x, y, wText, w.getString("terms"), white(.82f * renderAlpha)) + 4;
            String balanceLine = after < 0
                    ? "余额不足，还差 " + (-after) + " 枚。请取消后找人资助，或改选其他方案。"
                    : "签收后余额　" + coins + " → " + after + " 枚";
            y = wrapped(g, x, y, wText,
                    after < 0 ? Component.literal(balanceLine) : Component.literal(balanceLine).withStyle(ChatFormatting.BOLD),
                    after < 0 ? tint(ALERT_RGB, renderAlpha) : white(renderAlpha)) + 4;
            if (w.contains("proof") && y + 12 < cardBottom - 18) {
                y = wrapped(g, x, y, wText, "需保留凭据：请将「" + w.getString("proof") + "」留在快捷栏。",
                        white(.82f * renderAlpha)) + 4;
            }
        }
        if (y + 12 < cardBottom - 8) {
            g.fill(x, y + 1, left + span - 12, y + 2, white(.16f * renderAlpha));
            y += 8;
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            String f2fMenu = w.getBoolean("gift") ? "转账" : w.getBoolean("pureGift") ? "赠送" : "交易";
            String rule = w.getBoolean("waiting")
                    ? "已送交。留在五格内，等对方长按 [" + holdKey + "] 选「" + f2fMenu + "」或打开钱物页确认；取消不扣款。"
                    : StoryScreen.isFaceToFaceBill(w)
                            ? "可在此确认，或面对对方长按 [" + holdKey + "] 选「" + f2fMenu + "」签收。取消不扣款、不推进任务。"
                            : "站务柜台项由本人确认；取消不扣款、不推进任务。";
            wrapped(g, x, y, wText, rule, white(.68f * renderAlpha));
        }
    }

    private void renderWide(GuiGraphics g, CompoundTag w) {
        boolean finished = data.getBoolean("finished");
        int coins = w.getInt("coins");
        int reserve = w.getInt("reserve");
        int escrowed = w.getInt("escrowed");
        int spendable = Math.max(0, coins - reserve);

        // Header strip
        String title = finished ? "白榆钱袋  ·  已结算" : "白榆钱袋  ·  本趟有效";
        g.drawString(font, Component.literal(title).withStyle(ChatFormatting.BOLD), left + 2, top, white(renderAlpha), false);
        String status = finished ? "本趟已结算，账本仅供回看"
                : escrowed > 0 && reserve > 0 ? "托管 " + escrowed + " 枚  ·  退款金 " + reserve + " 枚"
                : escrowed > 0 ? "委托托管 " + escrowed + " 枚  ·  可转 " + spendable + " 枚"
                : reserve > 0 ? "须留退款金 " + reserve + " 枚  ·  可自由转 " + spendable + " 枚"
                : "可自由转账 " + spendable + " 枚";
        g.drawString(font, status, left + span - font.width(status) - 2, top,
                (reserve > 0 || escrowed > 0) && !finished ? tint(ALERT_RGB, .92f * renderAlpha) : white(.68f * renderAlpha), false);
        g.fill(left, top + 14, left + span, top + 15, white(.28f * renderAlpha));

        int bodyTop = top + 23;
        int leftW = leftColumnWidth();
        int rightX = rightColumnX();
        int rightW = left + span - rightX;

        // Left column: Balance Hero Card
        int heroH = 74;
        g.fill(left, bodyTop, left + leftW, bodyTop + heroH, black(.38f * renderAlpha));
        outline(g, left, bodyTop, left + leftW, bodyTop + heroH, white(.20f * renderAlpha));
        g.fill(left, bodyTop, left + 2, bodyTop + heroH, white(.94f * renderAlpha));

        g.drawString(font, "当前余额", left + 12, bodyTop + 8, white(.66f * renderAlpha), false);
        String numStr = Integer.toString(coins);
        g.pose().pushPose();
        g.pose().translate(left + 12, bodyTop + 21, 0);
        g.pose().scale(2.0f, 2.0f, 1f);
        g.drawString(font, Component.literal(numStr).withStyle(ChatFormatting.BOLD), 0, 0, white(renderAlpha), false);
        g.pose().popPose();
        int unitX = left + 12 + Math.round(font.width(numStr) * 2.0f) + 6;
        g.drawString(font, "枚铜币", unitX, bodyTop + 29, white(.80f * renderAlpha), false);
        if (coins > BASE_COINS) {
            String bonus = "+" + (coins - BASE_COINS);
            g.drawString(font, bonus, left + leftW - font.width(bonus) - 10, bodyTop + 29, white(.78f * renderAlpha), false);
        }

        // 12-segment railway coin meter
        int railX = left + 12;
        int railY = bodyTop + 47;
        int railW = leftW - 24;
        int gap = 3;
        int segW = Math.max(4, (railW - gap * (BASE_COINS - 1)) / BASE_COINS);
        int lit = Math.min(BASE_COINS, Math.max(0, coins));
        int reservedSegs = Math.min(lit, Math.max(0, reserve));
        for (int i = 0; i < BASE_COINS; i++) {
            int sx = railX + i * (segW + gap);
            int color;
            if (i < reservedSegs) {
                color = tint(ALERT_RGB, .95f * renderAlpha);
            } else if (i < lit) {
                color = white(.95f * renderAlpha);
            } else {
                color = white(.22f * renderAlpha);
            }
            g.fill(sx, railY, sx + segW, railY + 3, color);
        }
        String subCaption = escrowed > 0 && !finished
                ? "另有 " + escrowed + " 枚在委托托管中 · 验收放款或放弃退回"
                : reserve > 0 && !finished
                ? "暖色段为退款准备金 · 其余可自由转账"
                : "初始 12 枚 · 余额仅本趟有效";
        g.drawString(font, font.plainSubstrByWidth(subCaption, railW), railX, bodyTop + 57, white(.58f * renderAlpha), false);

        // Left column: Held lots card
        int lotsTop = bodyTop + heroH + 8;
        int lotsBottom = finished ? bottom - 34 : bottom - 102;
        if (lotsBottom - lotsTop >= 30) {
            g.fill(left, lotsTop, left + leftW, lotsBottom, black(.28f * renderAlpha));
            g.fill(left, lotsTop, left + 2, lotsBottom, white(.44f * renderAlpha));
            g.drawString(font, "账本持有", left + 10, lotsTop + 6, white(.64f * renderAlpha), false);
            String lots = w.getString("lots");
            List<FormattedCharSequence> lotLines = font.split(Component.literal(lots.isBlank() ? "无" : lots), leftW - 18);
            int ly = lotsTop + 19;
            for (var line : lotLines) {
                if (ly + 10 > lotsBottom - 3) break;
                g.drawString(font, line, left + 10, ly, white(.90f * renderAlpha), false);
                ly += 11;
            }
        }

        // Left column: Transfer header above buttons
        if (!finished) {
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            String targetLine = target.isEmpty()
                    ? "对准乘客长按 [" + holdKey + "] 选「转账」（或对准开包）"
                    : "转账对象  ·  " + target + "（不抵任务款）";
            g.drawString(font, font.plainSubstrByWidth(targetLine, leftW), left, bottom - 90,
                    target.isEmpty() ? white(.62f * renderAlpha) : white(.95f * renderAlpha), false);
        } else {
            g.drawString(font, "本趟已结束，不可再转账或补领。", left, bottom - 20, white(.58f * renderAlpha), false);
        }

        // Right column: Transaction Ledger
        List<FormattedCharSequence> history = historyLines(rightW - 14);
        int rows = wideHistoryRows();
        int totalPages = Math.max(1, (history.size() + rows - 1) / rows);
        int curPage = history.isEmpty() ? 1 : (receiptOffset / rows + 1);

        g.drawString(font, Component.literal("收付明细").withStyle(ChatFormatting.BOLD), rightX, bodyTop, white(renderAlpha), false);
        String pageMeta = "第 " + curPage + " / " + totalPages + " 页";
        g.drawString(font, pageMeta, rightX + rightW - font.width(pageMeta), bodyTop, white(.62f * renderAlpha), false);
        g.fill(rightX, bodyTop + 13, rightX + rightW, bodyTop + 14, white(.26f * renderAlpha));

        int listTop = bodyTop + 20;
        int listBottom = bottom - 30;
        if (history.isEmpty()) {
            g.fill(rightX, listTop, rightX + rightW, Math.min(listTop + 48, listBottom), black(.26f * renderAlpha));
            g.fill(rightX, listTop, rightX + 2, Math.min(listTop + 48, listBottom), white(.32f * renderAlpha));
            g.drawString(font, "还没有收付记录。", rightX + 10, listTop + 10, white(.76f * renderAlpha), false);
            wrapped(g, rightX + 10, listTop + 24, rightW - 18, "完成剧情交割或自愿转账后，最近 12 笔收付会记录在此。", white(.54f * renderAlpha));
        } else {
            int y = listTop;
            int shown = 0;
            for (int i = receiptOffset; i < Math.min(history.size(), receiptOffset + rows); i++) {
                if (y + 13 > listBottom) break;
                g.fill(rightX, y - 1, rightX + rightW, y + 12, black((shown % 2 == 0 ? .32f : .18f) * renderAlpha));
                g.fill(rightX, y - 1, rightX + 1, y + 12, white(.30f * renderAlpha));
                g.drawString(font, history.get(i), rightX + 7, y + 1, white(.88f * renderAlpha), false);
                y += 14;
                shown++;
            }
        }
    }

    private void renderCompact(GuiGraphics g, CompoundTag w) {
        boolean finished = data.getBoolean("finished");
        int coins = w.getInt("coins");
        int reserve = w.getInt("reserve");
        int escrowed = w.getInt("escrowed");

        String headline = "白榆钱袋  " + coins + " 枚铜币";
        g.drawString(font, Component.literal(headline).withStyle(ChatFormatting.BOLD), left + 2, top, white(renderAlpha), false);
        String rightTag = finished ? "已结算"
                : escrowed > 0 ? "托管 " + escrowed + " 枚"
                : reserve > 0 ? "留 " + reserve + " 枚"
                : "本趟有效";
        g.drawString(font, rightTag, left + span - font.width(rightTag) - 2, top,
                (reserve > 0 || escrowed > 0) && !finished ? tint(ALERT_RGB, .92f * renderAlpha) : white(.68f * renderAlpha), false);
        g.fill(left, top + 13, left + span, top + 14, white(.28f * renderAlpha));

        int y = top + 19;
        if (!finished) {
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            String targetLine = target.isEmpty()
                    ? "对准乘客长按 [" + holdKey + "] 可转账 · ◇ 代表收付或交物"
                    : "自愿转账给 " + target + " · 不抵任务款";
            g.drawString(font, font.plainSubstrByWidth(targetLine, span - 8), left + 4, y, white(.76f * renderAlpha), false);
            y += 13;
        }
        List<FormattedCharSequence> lines = compactReceiptLines();
        int rows = compactReceiptRows();
        int limitY = finished ? bottom - 28 : bottom - 52;
        for (int i = receiptOffset; i < Math.min(lines.size(), receiptOffset + rows); i++) {
            if (y + 10 > limitY) break;
            g.drawString(font, lines.get(i), left + 4, y, white(.86f * renderAlpha), false);
            y += 12;
        }
    }

    private void renderWarning(GuiGraphics g, CompoundTag w) {
        if (data.getBoolean("finished") || !w.contains("warning") || minecraft == null || minecraft.level == null
                || minecraft.level.getGameTime() >= w.getLong("warnUntil")) {
            return;
        }
        String warning = w.getString("warning");
        int boxX = wideLayout() && !w.contains("bill") ? rightColumnX() : left;
        int boxW = wideLayout() && !w.contains("bill") ? (left + span - rightColumnX()) : span;
        List<FormattedCharSequence> parts = font.split(Component.literal(warning), boxW - 14);
        int boxH = parts.size() * 12 + 6;
        int anchorBottom = w.contains("bill") ? bottom - 26 : (wideLayout() ? bottom - 28 : bottom - 50);
        int startY = anchorBottom - boxH;
        g.fill(boxX, startY, boxX + boxW, anchorBottom, black(.82f * renderAlpha));
        g.fill(boxX, startY, boxX + 2, anchorBottom, tint(ALERT_RGB, renderAlpha));
        int y = startY + 3;
        for (var part : parts) {
            g.drawString(font, part, boxX + 7, y, tint(ALERT_RGB, renderAlpha), false);
            y += 12;
        }
    }

    private boolean wideLayout() {
        return span >= 430 && (bottom - top) >= 220;
    }

    private int leftColumnWidth() {
        return Math.round(span * 0.44f);
    }

    private int rightColumnX() {
        return left + leftColumnWidth() + 16;
    }

    private int wideHistoryRows() {
        int listTop = top + 23 + 20;
        int listBottom = bottom - 30;
        return Math.max(1, (listBottom - listTop) / 14);
    }

    private List<FormattedCharSequence> historyLines(int maxWidth) {
        String history = data.getCompound("wallet").getString("history");
        if (history.isBlank()) return List.of();
        List<FormattedCharSequence> out = new ArrayList<>();
        for (String entry : history.split("\n")) {
            if (entry.isBlank()) continue;
            out.addAll(font.split(Component.literal(entry), Math.max(40, maxWidth)));
        }
        return out;
    }

    private int compactReceiptRows() {
        boolean finished = data.getBoolean("finished");
        int startY = top + 19 + (finished ? 0 : 13);
        int limitY = finished ? bottom - 28 : bottom - 52;
        return Math.max(1, (limitY - startY) / 12);
    }

    private List<FormattedCharSequence> compactReceiptLines() {
        var wallet = data.getCompound("wallet");
        String items = wallet.getString("lots");
        String history = wallet.getString("history");
        String body = "持有 · " + (items.isBlank() ? "无" : items) + "\n" + (history.isBlank() ? "还没有收付记录。" : history);
        if (wallet.getInt("reserve") > 0 && !data.getBoolean("finished")) {
            body = "自愿转账须留足退款金 " + wallet.getInt("reserve") + " 枚。\n" + body;
        }
        return font.split(Component.literal(body), Math.max(40, span - 12));
    }

    private int parsedCustomAmount() {
        if (customAmount.isBlank()) return 0;
        try {
            return Integer.parseInt(customAmount);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private boolean canCustomPay(int spendable) {
        int amount = parsedCustomAmount();
        return !target.isEmpty() && amount >= 1 && amount <= 99 && amount <= spendable;
    }

    private void refreshCustomPayState(int spendable) {
        if (customPayButton != null) {
            customPayButton.active = canCustomPay(spendable);
        }
    }

    private Button actionButton(int x, int y, int w, String label, boolean enabled, boolean primary, Runnable run) {
        var b = Button.builder(Component.literal(label), v -> run.run())
                .bounds(x, y, w, 20)
                .build(builder -> new RailButton(builder, primary));
        b.active = enabled;
        return b;
    }

    private void send(String cmd) {
        if (minecraft != null && minecraft.player != null) {
            minecraft.player.connection.sendCommand("appletrain:story " + cmd);
        }
    }

    private int wrapped(GuiGraphics g, int x, int y, int width, String text, int color) {
        return wrapped(g, x, y, width, Component.literal(text), color);
    }

    private int wrapped(GuiGraphics g, int x, int y, int width, Component text, int color) {
        for (var part : font.split(text, Math.max(40, width))) {
            g.drawString(font, part, x, y, color, false);
            y += 12;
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
