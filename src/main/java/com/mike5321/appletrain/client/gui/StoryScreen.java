package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.EntityHitResult;

/** Local, private ticket with a contextual occupation page. All mutations are verified on the server. */
public final class StoryScreen extends Screen {
    private static final int GOLD=0xFFF5CC84, WHITE=0xFFF6F1DF, MINT=0xFF9EDFCC;
    private static final class TicketButton extends Button {
        private TicketButton(Button.Builder builder) { super(builder); }
        @Override protected void renderWidget(GuiGraphics g,int x,int y,float dt) {
            boolean selected = getHeight()==18 && !active;
            boolean focus = active && isHoveredOrFocused();
            boolean trade = active && getMessage().getString().startsWith("◇");
            int edge = selected || focus || trade ? GOLD : active ? 0xFF598F82 : 0xFF30504D;
            int fill = selected ? 0xFFEEC67E : focus ? 0xFF346358 : active ? 0xFF1D4341 : 0xFF142F2F;
            g.fill(getX(),getY(),getRight(),getBottom(),edge);
            g.fill(getX()+1,getY()+1,getRight()-1,getBottom()-1,fill);
            int color = selected ? 0xFF102929 : !active ? 0xFF88A49E : trade ? GOLD : WHITE;
            var font=Minecraft.getInstance().font;
            if (font.width(getMessage()) <= getWidth()-4)
                g.drawString(font,getMessage(),getX()+(getWidth()-font.width(getMessage()))/2,
                        getY()+(getHeight()-font.lineHeight)/2,color,false);
            else renderString(g,font,color);
        }
    }

    private int tab, left, top, span, bottom, historyOffset, receiptOffset;
    private CompoundTag data;
    private String target;

    public StoryScreen() {
        super(Component.literal("白榆线 · 人物卡"));
        tab = ClientStateCache.story.getCompound("wallet").contains("bill") ? 5 : ClientStateCache.story.contains("question") ? 2 : 0;
    }

    public StoryScreen(boolean purse) {
        this();
        tab = purse || ClientStateCache.story.getCompound("wallet").contains("bill") ? 5 : 3;
    }

    @Override protected void init() {
        data=ClientStateCache.story;
        span=Math.min(405,width-24);
        left=(width-span)/2;
        top=Math.max(8,(height-286)/2);
        bottom=height-top;
        boolean personal = data.contains("case");
        boolean rehearsal = data.getBoolean("rehearsal");
        boolean scripted = data.getCompound("case").contains("history");
        String actionTab = scripted ? "职业行动" : "寻亲行动";
        int[] pages = scripted ? (rehearsal ? new int[]{0,3,4,2} : new int[]{0,3,4,1,2})
                : rehearsal ? new int[]{0,3,2} : personal ? new int[]{0,3,1,2} : new int[]{0,1,2};
        if ((tab == 3 && !personal) || (tab == 1 && rehearsal) || (tab == 4 && !scripted)) tab = 0;
        if (data.contains("wallet")) {
            pages=java.util.Arrays.copyOf(pages,pages.length+1);
            pages[pages.length-1]=5;
        } else if (tab==5) tab=0;
        int column = span / pages.length;
        String[] tabs = {"人物与心愿", "故交与行动", data.contains("question") ? "表决中" :
                rehearsal ? "试演结局" : "行车与结局", actionTab, "往来", data.getCompound("wallet").contains("bill") ? "待签" : "钱物"};
        if (column<55) {
            tabs[0]="人物";
            tabs[1]="故交";
            if (!data.contains("question")) tabs[2]="结局";
        }
        for(int i=0;i<pages.length;i++){
            int page=pages[i];
            var button=Button.builder(Component.literal(tabs[page]),b->{tab=page;rebuildWidgets();})
                    .bounds(left+i*column,top+15,column-2,18).build(TicketButton::new);
            button.active = tab != page;
            addRenderableWidget(button);
        }
        if (tab == 4) {
            int rows = historyRows();
            int size = historyLines().size();
            historyOffset = Math.clamp(historyOffset,0,Math.max(0,size-1));
            for (int col = 0; col < 2; col++) {
                int step = col == 0 ? -rows : rows;
                var button = Button.builder(Component.literal(col == 0 ? "上一页" : "下一页"), b -> {
                    historyOffset += step;
                    rebuildWidgets();
                }).bounds(left + col*(span/2+2),bottom-22,span/2-2,20).build(TicketButton::new);
                button.active = col == 0 ? historyOffset > 0 : historyOffset + rows < size;
                addRenderableWidget(button);
            }
            return;
        }
        target="";
        if(minecraft.player!=null && ProjectileUtil.getHitResultOnViewVector(minecraft.player,
                e->e instanceof Player p && !p.isSpectator(),5.0) instanceof EntityHitResult hit && hit.getEntity() instanceof Player p)
            target=p.getGameProfile().getName();
        if (tab==5) {
            walletButtons();
            return;
        }
        if (data.getBoolean("finished")) return;
        if (tab==3 && data.getCompound("wallet").contains("bill")) {
            addRenderableWidget(Button.builder(Component.literal("查看待签单据"),b->{tab=5;rebuildWidgets();})
                    .bounds(left,bottom-22,span,20).build(TicketButton::new));
            return;
        }
        if(tab==2 && data.contains("question")) {
            choice(0,data.getString("slow")+"  +1","slow",data.getInt("vote")==1);
            choice(1,data.getString("go")+"  +0","go",data.getInt("vote")==-1);
        } else if (tab == 3) {
            var scene = data.getCompound("case");
            int count = scene.getInt("count");
            for (int i = 0; i < count; i++) {
                int row = i / 2;
                String key = scene.getString("cmd" + i);
                int w = span / 2 - 2;
                addRenderableWidget(Button.builder(Component.literal(scene.getString("label" + i)), b -> {
                    if (minecraft.player != null) minecraft.player.connection.sendCommand("appletrain:story act " + key);
                    // The authoritative response rebuilds the page. Keep retries possible on refusal.
                }).bounds(left + i % 2 * (w + 4), bottom - 46 + row * 24, w, 20).build(TicketButton::new));
            }
            if (count <= 2) {
                choice(0,target.isEmpty()?"对准乘客后重开卡片":"见证 · "+target,"meet "+target,target.isEmpty());
                choice(1, rehearsal ? "试演进度" : "行车与结局", "", false);
            }
        } else if(tab!=2) {
            choice(0,target.isEmpty()?"先对准一位乘客":"见证 · "+target,"meet "+target,target.isEmpty());
            if (personal && tab == 0)
                addRenderableWidget(Button.builder(Component.literal(actionTab + " →"), b -> {tab = 3;rebuildWidgets();})
                        .bounds(left+span/2+2,bottom-22,span/2-2,20).build(TicketButton::new));
            else if(data.getBoolean("repair")) choice(1,"共同抢修","repair "+target,target.isEmpty());
            else choice(1, "行车表决", "", false);
        }
    }
    private void walletButton(int x,int y,int w,String label,String cmd,boolean enabled) {
        var b=Button.builder(Component.literal(label),v->{
            if (minecraft.player!=null) minecraft.player.connection.sendCommand("appletrain:story "+cmd);
        }).bounds(x,y,w,20).build(TicketButton::new);
        b.active=enabled;
        addRenderableWidget(b);
    }

    private int receiptRows() { return Math.max(1,(bottom-top-147)/12); }
    private java.util.List<net.minecraft.util.FormattedCharSequence> receipts() {
        var wallet=data.getCompound("wallet");
        String items=wallet.getString("lots"), history=wallet.getString("history");
        String body="持有 · "+(items.isBlank()?"无":items)+"\n"+(history.isBlank()?"还没有收付记录。":history);
        if (wallet.getInt("reserve")>0 && !data.getBoolean("finished"))
            body="自愿转账须留足退款金 "+wallet.getInt("reserve")+" 枚。\n"+body;
        return font.split(Component.literal(body),span-12);
    }

    private void walletButtons() {
        var w=data.getCompound("wallet");
        String token=w.getString("bill");
        if (!token.isEmpty()) {
            walletButton(left,bottom-22,span/2-2,w.getString("confirm"),"confirm "+token,!w.getBoolean("waiting"));
            walletButton(left+span/2+2,bottom-22,span/2-2,"取消或拒绝","cancel "+token,true);
            return;
        }
        int size=receipts().size(), rows=receiptRows();
        receiptOffset=Math.clamp(receiptOffset,0,Math.max(0,size-1));
        for (int i=0;i<2;i++) {
            int delta=i==0 ? -rows : rows;
            var page=Button.builder(Component.literal(i==0 ? "上一页" : "下一页"),v->{
                receiptOffset+=delta;
                rebuildWidgets();
            }).bounds(left+i*span/4,bottom-22,span/4-2,20).build(TicketButton::new);
            page.active=i==0 ? receiptOffset>0 : receiptOffset+rows<size;
            addRenderableWidget(page);
        }
        if (data.getBoolean("finished")) return;
        walletButton(left+span/2,bottom-22,span/2,"按账本补领","reissue",true);
        int i=0;
        for (int price : new int[]{1,3,6}) {
            walletButton(left+i++*span/3,bottom-46,span/3-2,"转 "+price+" 枚","pay "+target+" "+price,
                    !target.isEmpty() && price<=w.getInt("coins")-w.getInt("reserve"));
        }
    }

    private void renderWallet(GuiGraphics g,int y) {
        var w=data.getCompound("wallet");
        y=line(g,y,"白榆钱袋　"+w.getInt("coins")+" 枚铜币　·　本趟有效",GOLD);
        if (w.contains("bill")) {
            y=line(g,y,(w.getBoolean("gift") ? "自愿转账 · " : "办理对象 · ")+w.getString("partner"),WHITE);
            y=line(g,y,w.getString("summary"),MINT);
            if (w.contains("after")) {
                int after=w.getInt("after");
                y=line(g,y,w.getString("terms"),WHITE);
                y=line(g,y,after<0 ? "还差 "+(-after)+" 枚。请取消后找人资助，或改选其他方案。"
                        : "签收后你的余额　"+w.getInt("coins")+" → "+after+" 枚",after<0 ? 0xFFFFAA99 : GOLD);
                if (w.contains("proof")) y=line(g,y,"请将「"+w.getString("proof")+"」留在快捷栏。",MINT);
            }
            long leftTicks=minecraft.level==null?600:w.getLong("expires")-minecraft.level.getGameTime();
            y=line(g,y,"剩余 "+Math.max(0,(leftTicks+19)/20)+" 秒　·　取消不扣款、不推进任务",GOLD);
            line(g,y,w.getBoolean("waiting") ? "已送交。留在五格内，等对方打开待签并确认。"
                    : "柜台由本人确认。与乘客交接须双方五格内、无遮挡。",WHITE);
        } else {
            if (!data.getBoolean("finished"))
                y=line(g,y,target.isEmpty()?"转账请先对准乘客再开卡。◇ 代表要办理收付。":"自愿转账给 "+target+" · 不抵任务款",MINT);
            var lines=receipts();
            for (int i=receiptOffset;i<Math.min(lines.size(),receiptOffset+receiptRows());i++) {
                g.drawString(font,lines.get(i),left+6,y,WHITE,false);
                y+=12;
            }
        }
    }

    private void choice(int col,String label,String cmd,boolean disabled) {
        int w=span/2-2;
        var b=Button.builder(Component.literal(label),v->{
            if(cmd.isEmpty()){tab=2;rebuildWidgets();return;}
            if(minecraft.player!=null) minecraft.player.connection.sendCommand("appletrain:story "+cmd);
            onClose();
        }).bounds(left+col*(w+4),bottom-22,w,20).build(TicketButton::new);
        b.active=!disabled;
        addRenderableWidget(b);
    }

    @Override public void tick() {
        if (ClientStateCache.story.isEmpty()) { onClose(); return; }
        if (data!=ClientStateCache.story) {
            var incoming=ClientStateCache.story;
            boolean hadBill=data.getCompound("wallet").contains("bill");
            boolean hasBill=incoming.getCompound("wallet").contains("bill");
            if (incoming.getBoolean("finished")) tab=2;
            else if (hasBill && !hadBill) tab=5;
            else if (tab==5 && hadBill && !hasBill) { tab=data.getCompound("wallet").getBoolean("gift") ? 5 : 3; receiptOffset=0; }
            else if (tab!=3 && tab!=5 && incoming.contains("question") && !data.contains("question")) tab=2;
            rebuildWidgets();
        }
    }
    private int historyRows() { return Math.max(1,(bottom-top-84)/12); }
    private java.util.List<net.minecraft.util.FormattedCharSequence> historyLines() {
        String history = data.getCompound("case").getString("history");
        return font.split(Component.literal(history.isEmpty() ? "还没有收到答复。" : history), span-12);
    }
    private int line(GuiGraphics g,int y,String text,int color){
        for(var part:font.split(Component.literal(text),span-12)) {
            g.drawString(font,part,left+6,y,color,false);
            y+=12;
        }
        return y+4;
    }

    private int optionalLine(GuiGraphics g,int y,String text,int color) {
        if (text.isBlank() || y + font.split(Component.literal(text),span-12).size()*12 > bottom-48) return y;
        return line(g,y,text,color);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        g.fill(0,0,width,height,0xAA000000);
        g.fill(left-7,top-5,left+span+7,bottom+4,0xFA102929);
        g.fill(left-7,top-6,left+span+7,top-5,GOLD);
        line(g,top,data.getString("title"),GOLD);
        String caption = data.getBoolean("rehearsal") ? "单案试演" : "白榆线";
        g.drawString(font,caption,left+span-font.width(caption)-6,top,MINT,false);
        int y=top+41;
        var wallet=data.getCompound("wallet");
        boolean first=data.contains("wallet") && !wallet.getBoolean("opened") && !data.getBoolean("finished");
        if (tab==5) {
            renderWallet(g,y);
        } else if(tab==0){
            y=line(g,y,data.getString("identity"),GOLD);
            y=line(g,y,data.getString("task"),WHITE);
            y=line(g,y,"先找  "+data.getString("target"),MINT);
            y=line(g,y,data.getString("line"),WHITE);
            y=line(g,y,"同一件事  "+data.getString("cast"),MINT);
            if (!data.getBoolean("finished")) {
                if (first) y=line(g,y,"手持「"+wallet.getString("prop")+"」右键，或选上方行动页。",GOLD);
                var scene=data.getCompound("case");
                if (scene.contains("history")) {
                    y=optionalLine(g,y,"会面　"+scene.getString("meetings"),MINT);
                    optionalLine(g,y,"双方先提交首步，再于五格内对准彼此，30 秒内互点见证。",WHITE);
                } else if (!first) line(g,y,"按行动页提示，在五格内对准彼此，30 秒内互点见证。",GOLD);
            }
        } else if(tab==1){
            y=line(g,y,"故交  "+data.getString("friend"),MINT);
            y=line(g,y,data.getString("memory"),WHITE);
            y=line(g,y,data.getString("action"),GOLD);
            y=line(g,y,data.contains("case") ? "末段仅故交可找案外乘客转托。心愿须亲自决定。" :
                    data.getBoolean("substitute")?"已开放转托，可请新乘客见证尚未完成的一项。":"最后三成时间可转托。心愿和故交需不同的人见证。",MINT);
            line(g,y,"误点后，抢修和担保两人可跨事件互点抢修，全车限一次。",WHITE);
        } else if (tab == 4) {
            var lines = historyLines();
            int rows = historyRows();
            y = line(g,y,"获准查看的往来  ·  "+(historyOffset/rows+1)+"/"+((lines.size()+rows-1)/rows),GOLD);
            for (int i = historyOffset; i < Math.min(lines.size(),historyOffset+rows); i++) {
                g.drawString(font,lines.get(i),left+6,y,WHITE,false);
                y += 12;
            }
        } else if (tab == 3 || (data.getBoolean("rehearsal") && !data.contains("question"))) {
            CompoundTag scene = data.getCompound("case");
            String outcome = scene.getString("outcome");
            y=line(g,y, outcome.isEmpty() ? "○ 心愿未完成" : "✓ " + outcome, GOLD);
            if (first && tab==3) y=line(g,y,"首步请手持「"+wallet.getString("prop")+"」",MINT);
            else y=line(g,y,scene.getString("status"), WHITE);
            if (data.getBoolean("finished") || tab == 2) {
                y=line(g,y,data.contains("end") ? data.getString("end") : "全员收尾或时间用尽后自动结算。",MINT);
            } else {
                y=line(g,y,wallet.contains("bill") ? "你有一笔待签单据，办完或取消后才能继续行动。" : scene.getString("next"), MINT);
                y=optionalLine(g,y,data.getString("remaining"),GOLD);
                y=optionalLine(g,y,scene.getString("readers"),GOLD);
                if (scene.contains("meetings")) y=optionalLine(g,y,"会面　"+scene.getString("meetings"),MINT);
                if (scene.getInt("count")>0 && !wallet.contains("bill") && scene.contains("history"))
                    y=optionalLine(g,y,"普通选项提交即锁定。◇ 先看单据，确认成交才生效。",GOLD);
            }
            optionalLine(g,y,scene.getString("cast"),WHITE);
        } else {
            y=line(g,y,data.getString("result"),GOLD);
            if (!data.getBoolean("rehearsal")) y=line(g,y,"你的期望  "+data.getString("wish"),MINT);
            if (data.contains("question")) {
                y=line(g,y,data.getString("question"),WHITE);
                int seconds=secondsLeft();
                int vote=data.getInt("vote");
                y=line(g,y,(vote==0?"未投":("已选 "+data.getString(vote==1?"slow":"go")))+" · "+data.getInt("weight")+" 票权 · "+seconds+" 秒后截止",GOLD);
                y=line(g,y,data.getBoolean("rehearsal") ? "试演投票 · 全员投票或倒计时结束后结算。" :
                        "左项增加一格误点。平票时第二次选左，其余选右。",WHITE);
                if (data.contains("reports")) line(g,y,data.getString("reports"), MINT);
            } else {
                y=line(g,y,data.contains("end")?data.getString("end"):data.contains("case")
                        ? "须完成职业心愿，再达成故交或行车任一项。" : "三项达成两项即如愿。误点三格会滞留。",WHITE);
                if (data.contains("case") && data.getBoolean("personal"))
                    y=line(g,y,data.getCompound("case").getString("outcome"), GOLD);
                line(g,y,data.getString("log").isEmpty()?data.getString("intro"):data.getString("log"),MINT);
            }
        }
        if ((tab==5 || tab==3) && !data.getBoolean("finished") && wallet.contains("warning")
                && minecraft.level!=null && minecraft.level.getGameTime()<wallet.getLong("warnUntil")) {
            String warning=wallet.getString("warning");
            int start=bottom-49-font.split(Component.literal(warning),span-12).size()*12;
            g.fill(left,start-3,left+span,bottom-47,0xFF512829);
            line(g,start,warning,0xFFFFE1AB);
        }
        for (var widget:renderables) widget.render(g,mx,my,dt);
    }

    private static int secondsLeft(){
        var p=Minecraft.getInstance().player;
        if(p==null) return 0;
        return Math.max(0,(p.level().getData(ModAttachments.GAME_TIME).getTime()-ClientStateCache.story.getInt("close")+19)/20);
    }
    public static void hud(GuiGraphics g) {
        var mc=Minecraft.getInstance();
        var card=ClientStateCache.story;
        if (mc.screen != null || !card.contains("question") || card.getBoolean("finished")
                || mc.player == null || mc.player.isSpectator()) return;
        String hint = ClientStateCache.STORY_KEY.getTranslatedKeyMessage().getString() + " · 行车表决 " + secondsLeft() + "s";
        g.drawString(mc.font,hint,g.guiWidth()-mc.font.width(hint)-7,7,GOLD);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if(ClientStateCache.STORY_KEY.matches(key,scan)){onClose();return true;}
        return super.keyPressed(key,scan,mods);
    }
}
