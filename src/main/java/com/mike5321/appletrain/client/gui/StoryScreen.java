package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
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
    private String query="";
    private int directoryPage, invitePage;
    private boolean filterChanged;
    private EditBox search;
    private final java.util.List<CompoundTag> matches=new java.util.ArrayList<>();

    public StoryScreen() {
        super(Component.literal("白榆线 · 人物卡"));
        tab = ClientStateCache.story.getCompound("wallet").contains("bill") ? 5 : received(ClientStateCache.story)>0 ? 7 : ClientStateCache.story.contains("question") ? 2 : 0;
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
        if (data.contains("directory")) {
            pages=java.util.Arrays.copyOf(pages,pages.length+2);
            pages[pages.length-2]=6;
            pages[pages.length-1]=7;
        } else if (tab>=6) tab=0;
        int column = span / pages.length;
        String[] tabs = {"人物与心愿", "故交与行动", data.contains("question") ? "表决中" :
                rehearsal ? "试演结局" : "行车与结局", actionTab, "往来", data.getCompound("wallet").contains("bill") ? "待签" : "钱物",
                "寻人",invitations(data).isEmpty() ? "提醒" : "提醒"+invitations(data).size()};
        if (column<45) tabs[3]=scripted ? "行动" : "寻亲";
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
        if (tab==6) { directoryButtons(); return; }
        if (tab==7) { inviteButtons(); return; }
        search=null;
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
        if (data!=ClientStateCache.story || filterChanged) {
            boolean typing=tab==6 && search!=null && search.isFocused();
            int cursor=typing ? search.getCursorPosition() : 0;
            filterChanged=false;
            var incoming=ClientStateCache.story;
            boolean hadBill=data.getCompound("wallet").contains("bill");
            boolean hasBill=incoming.getCompound("wallet").contains("bill");
            if (incoming.getBoolean("finished")) tab=2;
            else if (hasBill && !hadBill) tab=5;
            else if (tab==5 && hadBill && !hasBill) { tab=data.getCompound("wallet").getBoolean("gift") ? 5 : 3; receiptOffset=0; }
            // Keep the existing poll shortcut from history, without interrupting an action or search.
            else if ((tab<3 || tab==4) && incoming.contains("question") && !data.contains("question")) tab=2;
            rebuildWidgets();
            if (typing && tab==6) { setFocused(search); search.setCursorPosition(cursor); search.setHighlightPos(cursor); }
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
        if (tab==6) renderDirectory(g);
        else if (tab==7) renderInvites(g,y);
        else if (tab==5) {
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
                    optionalLine(g,y,"先提交首步。五格内点见证，对方可在「提醒」回应。",WHITE);
                } else if (!first) line(g,y,"按行动页提示，在五格内对准彼此，30 秒内互点见证。",GOLD);
            }
        } else if(tab==1){
            y=line(g,y,"故交  "+data.getString("friend"),MINT);
            y=line(g,y,data.getString("memory"),WHITE);
            y=line(g,y,data.getString("action"),GOLD);
            y=line(g,y,data.getBoolean("friendAway") ? "故交已缺席，可另找一位案外乘客互相见证。" :
                    data.contains("case") ? "末段可找案外乘客转托故交。心愿须亲自决定。" :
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
                if (scene.contains("away")) {
                    long grace=leftSeconds(scene.getLong("until"));
                    y=optionalLine(g,y,scene.getString("away")+"离线 · "+(grace>0?"等候重连 "+grace+" 秒":"可继续在场者的剧情"),GOLD);
                }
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
        if (tab!=7 && tab!=6 && received(data)>0 && !data.getBoolean("finished")) {
            String text="待回应 "+received(data);
            int x=left+span-6-font.width(text);
            g.fill(x-3,top-2,left+span,top+11,0xFF102929);
            g.drawString(font,text,x,top,GOLD,false);
        }
        for (var widget:renderables) widget.render(g,mx,my,dt);
    }

    private static int secondsLeft(){
        var p=Minecraft.getInstance().player;
        if(p==null) return 0;
        return Math.max(0,(p.level().getData(ModAttachments.GAME_TIME).getTime()-ClientStateCache.story.getInt("close")+19)/20);
    }
    private static ListTag invitations(CompoundTag card) { return card.getList("invites",Tag.TAG_COMPOUND); }
    private static int received(CompoundTag card) {
        int count=0;
        for (var value: invitations(card)) if (((CompoundTag)value).getBoolean("incoming")) count++;
        return count;
    }
    private static long leftSeconds(long expiry) {
        var level=Minecraft.getInstance().level;
        return level==null ? 0 : Math.max(0,(expiry-level.getGameTime()+19)/20);
    }
    private static String notice(CompoundTag card) {
        return leftSeconds(card.getLong("noticeUntil"))>0 ? card.getString("notice") : "";
    }
    private static String guidance(CompoundTag guide) {
        var player=Minecraft.getInstance().player;
        if (player==null || guide.isEmpty()) return "";
        long time=leftSeconds(guide.getLong("expires"));
        if (time<=0) return "";
        float angle=net.minecraft.util.Mth.wrapDegrees(guide.getInt("angle")-player.getYRot());
        int height=guide.getInt("height"), distance=guide.getInt("distance");
        String turn=distance<=1 ? "身边" : Math.abs(angle)<18 ? "前方" : Math.abs(angle)>155 ? "身后"
                : (angle>0 ? "右转 " : "左转 ")+Math.round(Math.abs(angle))+"°";
        return guide.getString("who")+" · "+turn+" · "+distance+" 格"
                +(Math.abs(height)<2 ? "" : height>0 ? " 上层" : " 下层")+" · "+time+"s";
    }
    private void button(int x,int y,int w,String label,boolean enabled,Runnable run) {
        var b=Button.builder(Component.literal(label),v->run.run()).bounds(x,y,w,20).build(TicketButton::new);
        b.active=enabled;
        addRenderableWidget(b);
    }
    private void send(String cmd) {
        if (minecraft.player!=null) minecraft.player.connection.sendCommand("appletrain:story "+cmd);
    }
    private void openPage(int index) { tab=index;rebuildWidgets(); }

    private int directoryRows() { return Math.min(6,(bottom-top-126)/24); }
    private void directoryButtons() {
        search=new EditBox(font,left+3,top+41,span-61,18,Component.literal("查找乘客"));
        search.setMaxLength(32);
        search.setHint(Component.literal("职业、姓名、玩家名或房号"));
        search.setValue(query);
        search.setResponder(value->{query=value;directoryPage=0;filterChanged=true;});
        addRenderableWidget(search);
        button(left+span-53,top+40,span>350 ? 52 : 51,"清空",!query.isBlank(),()->search.setValue(""));
        matches.clear();
        for (Tag t:data.getList("directory",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)t;
            String name=row.getString("job")+" "+row.getString("name")+" "+row.getString("player")+" "+row.getInt("room")+"号房";
            String value=query.strip().toLowerCase(java.util.Locale.ROOT);
            if (value.matches("[0-9]+") ? value.equals(Integer.toString(row.getInt("room")))
                    : name.toLowerCase(java.util.Locale.ROOT).contains(value)) matches.add(row);
        }
        int rows=directoryRows();
        directoryPage=Math.clamp(directoryPage,0,Math.max(0,(matches.size()-1)/rows));
        var guide=data.getCompound("guide");
        boolean looking=!guide.isEmpty();
        boolean requested=false;
        for (Tag t : invitations(data)) {
            var i=(CompoundTag)t;
            if (!i.getBoolean("incoming") && i.getString("kind").equals("寻人")) requested=true;
        }
        for (int k=0;k<rows && directoryPage*rows+k<matches.size();k++) {
            var row=matches.get(directoryPage*rows+k);
            boolean off=row.contains("offline");
            int id=row.getInt("id");
            button(left+span-53,top+81+24*k,52,off?"离线":"约见",!off && !looking && !requested,()->{
                send("locate "+id);
                openPage(7);
            });
        }
        button(left,bottom-22,span/4-2,"上一页",directoryPage>0,()->{directoryPage--;rebuildWidgets();});
        button(left+span/4,bottom-22,span/4-2,"下一页",(directoryPage+1)*rows<matches.size(),()->{directoryPage++;rebuildWidgets();});
        button(left+span/2,bottom-22,span/2,looking?"结束寻人":"查看提醒",true,()->{
            if (looking) send("decline "+guide.getString("token")); else openPage(7);
        });
    }
    private void renderDirectory(GuiGraphics g) {
        int rows=directoryRows();
        String guide=guidance(data.getCompound("guide"));
        line(g,top+66,"找到 "+matches.size()+" 人　·　"+(directoryPage+1)+" / "+Math.max(1,(matches.size()+rows-1)/rows)
                +" 页　·　先找 / 同案 / 故交优先",GOLD);
        if (matches.isEmpty()) line(g,top+92,"没有匹配的乘客。试试职业中的一个字。",WHITE);
        for (int k=0;k<rows && directoryPage*rows+k<matches.size();k++) {
            var row=matches.get(directoryPage*rows+k);
            int y=top+81+24*k;
            int relation=row.getInt("relation");
            String badge=switch(relation) {case 0 -> "先找"; case 1 -> "同案"; case 2 -> "故交"; default -> "乘客";};
            g.fill(left,y,left+span-57,y+20,k%2==0 ? 0xFF193B39 : 0xFF153331);
            g.drawString(font,badge,left+5,y+6,relation==0 ? GOLD : MINT,false);
            String who=row.getInt("room")+" 号 · "+row.getString("job")+" "+row.getString("name")+"  "+row.getString("player");
            g.drawString(font,font.plainSubstrByWidth(who,span-90),left+30,y+6,row.contains("offline")?0xFF95ACA9:WHITE,false);
        }
        line(g,bottom-38,guide.isEmpty() ? "双方同意后，互看方向和距离 60 秒。" : guide,MINT);
    }

    private void inviteButtons() {
        var list=invitations(data);
        var guide=data.getCompound("guide");
        if (list.isEmpty()) {
            if (!guide.isEmpty()) button(left,bottom-22,span/2-2,"结束寻人",true,()->send("decline "+guide.getString("token")));
            else button(left,bottom-22,span/2-2,"去寻人",true,()->openPage(6));
            if (data.getCompound("wallet").contains("bill"))
                button(left+span/2+2,bottom-22,span/2-2,"查看待签",true,()->openPage(5));
            else button(left+span/2+2,bottom-22,span/2-2,"返回行动",true,()->openPage(3));
            return;
        }
        invitePage=Math.clamp(invitePage,0,list.size()-1);
        var i=list.getCompound(invitePage);
        String token=i.getString("token");
        if (list.size()>1) {
            button(left,bottom-46,span/2-2,"上一条",invitePage>0,()->{invitePage--;rebuildWidgets();});
            button(left+span/2+2,bottom-46,span/2-2,"下一条",invitePage+1<list.size(),()->{invitePage++;rebuildWidgets();});
        }
        boolean incoming=i.getBoolean("incoming");
        if (incoming) button(left,bottom-22,span/2-2,i.getString("kind").equals("寻人")?"同意寻人":"确认"+i.getString("kind"),
                true,()->send("accept "+token));
        else button(left,bottom-22,span/2-2,"返回行动",true,()->openPage(3));
        button(left+span/2+2,bottom-22,span/2-2,incoming?"婉拒":"撤回邀请",true,()->send("decline "+token));
    }

    private void renderInvites(GuiGraphics g,int y) {
        var list=invitations(data);
        String guide=guidance(data.getCompound("guide"));
        if (!list.isEmpty()) {
            var i=list.getCompound(invitePage);
            String kind=i.getString("kind");
            boolean incoming=i.getBoolean("incoming");
            y=line(g,y,kind+"邀请　·　"+(invitePage+1)+" / "+list.size()+"　·　剩余 "+leftSeconds(i.getLong("expires"))+" 秒",GOLD);
            y=line(g,y,(incoming?"来自　":"已发给　")+i.getString("who"),WHITE);
            y=line(g,y,switch(kind) {
                case "寻人" -> "同意后双方共享方向和距离 60 秒。随时可结束，见面后仍须另做见证。";
                case "抢修" -> "双方同意共同抢修，追回一格误点。全车限一次。";
                case "案外见证" -> "只为案外剧情作证，不计入故交，也不替对方签收。";
                default -> "请在五格内、视线无遮挡时确认。会面不等于签字、付款或交接。";
            },MINT);
            if (!incoming) y=line(g,y,"等待对方回应，也可以随时撤回。",WHITE);
        } else if (data.getCompound("wallet").contains("bill")) {
            var bill=data.getCompound("wallet");
            y=line(g,y,"交易 · "+bill.getString("party")+"　剩余 "+leftSeconds(bill.getLong("expires"))+" 秒",GOLD);
            y=line(g,y,bill.getString("summary"),WHITE);
            y=line(g,y,"请在「待签」核对并处理这笔交易。",MINT);
        } else if (guide.isEmpty()) {
            y=line(g,y,"当前没有待回应的邀请",GOLD);
            y=line(g,y,"约见和见证在这里回应。交易请在「待签」核对钱物。",WHITE);
        }
        if (!guide.isEmpty()) {
            y=optionalLine(g,y,"寻人中　"+guide,GOLD);
            y=optionalLine(g,y,"关闭卡片后看左上方指引。到达后，对准乘客按 G 发起见证。",MINT);
        }
        optionalLine(g,y,notice(data),GOLD);
    }

    private static void banner(GuiGraphics g, int y, String message, int color) {
        var font=Minecraft.getInstance().font;
        String text=font.plainSubstrByWidth(message,g.guiWidth()-24);
        int x=7;
        g.fill(x,y,x+font.width(text)+12,y+15,0xE8102929);
        g.fill(x,y,x+2,y+15,color);
        g.drawString(font,text,x+6,y+3,color,false);
    }

    public static void hud(GuiGraphics g) {
        var mc=Minecraft.getInstance();
        var card=ClientStateCache.story;
        if (mc.screen!=null || card.isEmpty() || card.getBoolean("finished") || mc.player==null || mc.player.isSpectator()) return;
        String key=ClientStateCache.STORY_KEY.getTranslatedKeyMessage().getString();
        if (card.contains("question")) {
            String hint=key+" · 行车表决 "+secondsLeft()+"s";
            g.drawString(mc.font,hint,g.guiWidth()-mc.font.width(hint)-7,7,GOLD);
        }
        int y=36;
        var wallet=card.getCompound("wallet");
        if (wallet.contains("bill")) {
            String status=wallet.getBoolean("received")?"待签":wallet.getBoolean("waiting")?"等待签收":"待确认";
            banner(g,y,key+" · "+status+"　"+wallet.getString("party")+"　"+leftSeconds(wallet.getLong("expires"))+"s",GOLD);
            y+=17;
        }
        var invites=invitations(card);
        if (!invites.isEmpty()) {
            var i=invites.getCompound(0);
            banner(g,y,key+" · "+i.getString("kind")+(i.getBoolean("incoming")?"邀请　":"已发　")+i.getString("who")
                    +"　"+leftSeconds(i.getLong("expires"))+"s"+(invites.size()>1?"　共 "+invites.size()+" 条":""),GOLD);
            y+=17;
        }
        String guide=guidance(card.getCompound("guide"));
        if (!guide.isEmpty()) { banner(g,y,"寻人 · "+guide,MINT); y+=17; }
        if (!notice(card).isEmpty() && !(wallet.contains("bill") && notice(card).startsWith("请按 G")))
            banner(g,y,notice(card),WHITE);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (tab==6 && search!=null && search.isFocused() && key!=256) return super.keyPressed(key,scan,mods);
        if(ClientStateCache.STORY_KEY.matches(key,scan)){onClose();return true;}
        return super.keyPressed(key,scan,mods);
    }
}
