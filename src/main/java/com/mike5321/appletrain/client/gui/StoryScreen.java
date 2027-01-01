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
    private int tab, left, top, span, bottom, historyOffset;
    private CompoundTag data;
    private String target;

    public StoryScreen() {
        super(Component.literal("白榆线 · 人物卡"));
        tab = ClientStateCache.story.contains("question") ? 2 : 0;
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
        int column = span / pages.length;
        String[] tabs = {"人物与心愿", "故交与行动", data.contains("question") ? "表决中" :
                rehearsal ? "试演结局" : "行车与结局", actionTab, "往来"};
        for(int i=0;i<pages.length;i++){
            int page=pages[i];
            var button=Button.builder(Component.literal(tabs[page]),b->{tab=page;rebuildWidgets();})
                    .bounds(left+i*column,top+15,column-2,18).build();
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
                }).bounds(left + col*(span/2+2),bottom-22,span/2-2,20).build();
                button.active = col == 0 ? historyOffset > 0 : historyOffset + rows < size;
                addRenderableWidget(button);
            }
            return;
        }
        if (data.getBoolean("finished")) return;
        target="";
        if(minecraft.player!=null && ProjectileUtil.getHitResultOnViewVector(minecraft.player,
                e->e instanceof Player p && !p.isSpectator(),5.0) instanceof EntityHitResult hit && hit.getEntity() instanceof Player p)
            target=p.getGameProfile().getName();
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
                    b.active = false;
                }).bounds(left + i % 2 * (w + 4), bottom - 46 + row * 24, w, 20).build());
            }
            if (count <= 2) {
                choice(0,target.isEmpty()?"对准乘客后重开卡片":"见证 · "+target,"meet "+target,target.isEmpty());
                choice(1, rehearsal ? "试演进度" : "行车与结局", "", false);
            }
        } else if(tab!=2) {
            choice(0,target.isEmpty()?"先对准一位乘客":"见证 · "+target,"meet "+target,target.isEmpty());
            if (personal && tab == 0)
                addRenderableWidget(Button.builder(Component.literal(actionTab + " →"), b -> {tab = 3;rebuildWidgets();})
                        .bounds(left+span/2+2,bottom-22,span/2-2,20).build());
            else if(data.getBoolean("repair")) choice(1,"共同抢修","repair "+target,target.isEmpty());
            else choice(1, "行车表决", "", false);
        }
    }
    private void choice(int col,String label,String cmd,boolean disabled) {
        int w=span/2-2;
        var b=Button.builder(Component.literal(label),v->{
            if(cmd.isEmpty()){tab=2;rebuildWidgets();return;}
            if(minecraft.player!=null) minecraft.player.connection.sendCommand("appletrain:story "+cmd);
            onClose();
        }).bounds(left+col*(w+4),bottom-22,w,20).build();
        b.active=!disabled;
        addRenderableWidget(b);
    }

    @Override public void tick() {
        if (ClientStateCache.story.isEmpty()) { onClose(); return; }
        if (data!=ClientStateCache.story) {
            if ((tab != 3 && ClientStateCache.story.contains("question") && !data.contains("question"))
                    || ClientStateCache.story.getBoolean("finished")) tab=2;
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

    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        g.fill(0,0,width,height,0xAA000000);
        g.fill(left-7,top-5,left+span+7,bottom+4,0xFA102929);
        g.fill(left-7,top-6,left+span+7,top-5,GOLD);
        line(g,top,data.getString("title"),GOLD);
        int y=top+41;
        if(tab==0){
            y=line(g,y,data.getString("identity"),GOLD);
            y=line(g,y,data.getString("task"),WHITE);
            y=line(g,y,"先找  "+data.getString("target"),MINT);
            y=line(g,y,data.getString("line"),WHITE);
            y=line(g,y,"同一件事  "+data.getString("cast"),MINT);
            line(g,y,data.contains("case") ? "先在行动页做决定，再于五格内互点见证。" :
                    "交谈后，双方五格内对准彼此，30 秒内互点见证。",GOLD);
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
            y=line(g,y,scene.getString("status"), WHITE);
            if (data.getBoolean("finished") || tab == 2) {
                y=line(g,y,data.contains("end") ? data.getString("end") : "全员收尾或时间用尽后自动结算。",MINT);
            } else {
                y=line(g,y,scene.getString("next"), MINT);
                if (!scene.getString("readers").isEmpty() && y + 14 <= bottom - 46)
                    y=line(g,y,scene.getString("readers"),GOLD);
            }
            if (y + 24 <= bottom - 46) line(g,y,scene.getString("cast"),WHITE);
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
