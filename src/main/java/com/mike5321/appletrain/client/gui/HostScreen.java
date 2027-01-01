package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.game.story.HostDesk;
import com.mike5321.appletrain.game.story.StoryBook;
import com.mike5321.appletrain.network.HostRequest;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import java.util.function.Consumer;

/** A transient, operator-only console. No global client cache and no writes to the item. */
public final class HostScreen extends Screen {
    private static final int INK=0xFF163936, PAPER=0xFFF6EFDC, GOLD=0xFFF2C67E, SEA=0xFF226C60,
            SUB=0xFF48635E, RUST=0xFF98412B, LINE=0xFFC8C7AD;
    private static final int CASES=0, PEOPLE=1, ALERTS=2;
    private int left,top,span,bottom,tab,page,pages,selection,chapter,trial=1,confirm,casePage;
    private int sinceReply,tick,toastTime;
    private int rosterPage=-1;
    private String scene="",query="",toast="";
    private boolean filterChanged;
    private EditBox search;
    private CompoundTag data=new CompoundTag();
    private final List<CompoundTag> rows=new ArrayList<>();
    private final List<Consumer<GuiGraphics>> labels=new ArrayList<>();

    public HostScreen() { super(Component.literal("主持人手册")); }
    @Override public boolean isPauseScreen() { return false; }

    private void send(int action,int target) {
        PacketDistributor.sendToServer(new HostRequest(action,target,data.getLong("revision")));
    }
    @Override public void tick() {
        if (minecraft.player==null || !minecraft.player.getMainHandItem().is(ModItems.HOST_BOOK.get())) {
            onClose();
            return;
        }
        if (tick++%20==0) send(HostDesk.READ,0);
        if (toastTime>0) toastTime--;
        if (++sinceReply>100) { onClose(); return; }
        if (filterChanged) refresh();
    }
    public void update(CompoundTag report) {
        sinceReply=0;
        if (report.contains("denied")) {
            if (minecraft.player!=null) minecraft.player.displayClientMessage(Component.literal(report.getString("denied")),true);
            onClose();
            return;
        }
        if (report.getBoolean("lobby")!=data.getBoolean("lobby") ||
                report.contains("rows")!=data.contains("rows") ||
                report.contains("rows") && report.getLong("revision")!=data.getLong("revision")) {
            tab=CASES; casePage=page=selection=confirm=0; scene=query=toast="";
            rosterPage=-1;
            chapter=report.getInt("chapter");
        }
        if (confirm!=0 && report.getLong("revision")!=data.getLong("revision")) {
            confirm=0;
            feedback("准备名单已变化，请重新确认。");
        }
        if (report.contains("feedback")) feedback(report.getString("feedback"));
        data=report;
        rows.clear();
        for (Tag value:data.getList("rows",Tag.TAG_COMPOUND)) rows.add((CompoundTag)value);
        refresh();
    }
    private void feedback(String text) { toast=text; toastTime=60; }
    private void refresh() {
        boolean typing=search!=null && search.isFocused();
        int cursor=typing ? search.getCursorPosition() : 0;
        filterChanged=false;
        rebuildWidgets();
        if (typing && search!=null) {
            setFocused(search);
            search.setCursorPosition(cursor);
            search.setHighlightPos(cursor);
        }
    }
    private static class DeskButton extends Button {
        private final boolean selected,light;
        private final Consumer<GuiGraphics> content;
        DeskButton(Builder builder,boolean selected,Consumer<GuiGraphics> content) {
            super(builder);
            this.selected=selected;
            this.light=content!=null;
            this.content=content;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta) {
            boolean hover=active && isHoveredOrFocused();
            int fill=selected ? GOLD : light ? hover ? 0xFFD7E9DD : 0xFFFFFAEE :
                    !active ? 0xFFDDD9C8 : hover ? SEA : INK;
            g.fill(getX(),getY(),getRight(),getBottom(),hover ? SEA : light ? LINE : fill);
            g.fill(getX()+1,getY()+1,getRight()-1,getBottom()-1,fill);
            if (content!=null) { content.accept(g); return; }
            var f=Minecraft.getInstance().font;
            int color=selected ? INK : active ? PAPER : SUB;
            if (f.width(getMessage())<=getWidth()-4)
                g.drawString(f,getMessage(),getX()+(getWidth()-f.width(getMessage()))/2,
                        getY()+(getHeight()-f.lineHeight)/2,color,false);
            else renderString(g,f,color);
        }
    }
    private void add(int x,int y,int w,int h,String name,boolean enabled,boolean selected,Runnable click,Consumer<GuiGraphics> content) {
        var b=new DeskButton(Button.builder(Component.literal(name),button->click.run()).bounds(x,y,w,h),selected,content);
        b.active=enabled;
        addRenderableWidget(b);
    }
    private void button(int x,int y,int w,String title,boolean enabled,Runnable click) {
        add(x,y,w,19,title,enabled,false,click,null);
    }
    private void text(GuiGraphics g,int x,int y,int w,String title,int color) {
        if (font.width(title)>w) title=font.plainSubstrByWidth(title,Math.max(1,w-font.width("…")))+"…";
        g.drawString(font,title,x,y,color,false);
    }
    private void line(int y,String title,int color) {
        labels.add(g->text(g,left+4,y,span-8,title,color));
    }
    private void select(int mode,String code) {
        if (tab==CASES) casePage=page;
        tab=mode; scene=code; query=""; page=mode==CASES ? casePage : 0; selection=0; refresh();
    }
    @Override protected void init() {
        span=Math.min(width-32,442);
        left=(width-span)/2;
        top=Math.max(5,(height-294)/2);
        bottom=height-top;
        labels.clear(); search=null;
        button(left+span-21,top+5,21,"×",true,this::onClose);
        if (data.getBoolean("lobby")) lobby();
        else if (data.contains("rows")) overview();
        else line(top+52,data.contains("transition") ? data.getString("transition") : "正在核对主持权限…",SUB);
    }

    private void lobby() {
        int count=data.getInt("ready");
        boolean inside=data.getBoolean("inside");
        var chosen=StoryBook.BOOK.chapters().get(chapter);
        var rehearsal=new StoryBook.Rehearsal(chapter,trial);
        int need=rehearsal.cast().size();
        String trialTitle=rehearsal.code()+" · "+chosen.scenes().get(trial-1);
        line(top+39,"准备区　"+count+" 人　"+(inside ? "请先走出准备区" : "主持人在准备区外"),inside ? RUST : SEA);
        if (rosterPage>=0) {
            roster(count);
            return;
        }
        if (confirm==0) button(left+span-68,top+32,68,"核对名单",count>0,()->{rosterPage=0;refresh();});
        line(top+56,count==0 ? "等候乘客进入准备区。" : data.getString("names"),SUB);
        int half=span/2;
        if (confirm!=0) {
            line(top+88,"确认开局　"+(confirm%100==0 ? "正式局 · "+chosen.title() : "试演 · "+trialTitle),INK);
            line(top+109,"将为准备区内 "+count+" 人发卡并清空其背包。",RUST);
            line(top+128,"主持人将进入旁观模式，可继续使用手册。",SUB);
            button(left,bottom-46,half-2,"返回设置",true,()->{confirm=0;refresh();});
            button(left+half+2,bottom-46,half-2,"确认开局",!inside,()->{
                send(HostDesk.START,confirm); confirm=0; refresh();
            });
            return;
        }
        int third=span/3;
        for (int i=0;i<3;i++) {
            int k=i;
            var ch=StoryBook.BOOK.chapters().get(i);
            add(left+i*third,top+77,third-2,20,ch.code()+" · "+ch.title(),i!=chapter,i==chapter,
                    ()->{chapter=k;trial=1;refresh();},null);
        }
        int y=top+109;
        button(left,y,26,"‹",true,()->{trial=trial==1 ? 12 : trial-1;refresh();});
        button(left+span-26,y,26,"›",true,()->{trial=trial%12+1;refresh();});
        labels.add(g->text(g,left+36,y+5,span-72,trialTitle+"　试演需 "+need+" 人",INK));
        line(y+31,"正式局需 6 至 40 人。试演只发所选案件的人物卡。",SUB);
        if (bottom-top>250) line(y+50,"开局前请核对准备区、游玩区和车厢重置配置。",SUB);
        button(left,bottom-46,half-2,"试演 "+rehearsal.code(),!inside && count==need,
                ()->{confirm=(chapter+1)*100+trial;refresh();});
        button(left+half+2,bottom-46,half-2,"正式发车 · "+chosen.code(),!inside && count>=6 && count<=40,
                ()->{confirm=(chapter+1)*100;refresh();});
    }

    private void roster(int count) {
        String[] names=count==0 ? new String[0] : data.getString("names").split("、");
        int cols=span>=396 ? 3 : 2;
        int perPage=cols*((bottom-top-111)/17);
        int total=Math.max(1,(names.length+perPage-1)/perPage);
        rosterPage=Math.clamp(rosterPage,0,total-1);
        line(top+56,"准备名单　"+(rosterPage+1)+" / "+total+" 页"+(count>40 ? "　超过 40 人，暂时无法开局" : ""),count>40 ? RUST : SUB);
        for (int j=0;j<perPage && rosterPage*perPage+j<names.length;j++) {
            int x=left+4+(j%cols)*(span/cols),y=top+74+(j/cols)*17;
            int idx=rosterPage*perPage+j;
            labels.add(g->text(g,x,y,span/cols-6,(idx+1)+"  "+names[idx],INK));
        }
        button(left,bottom-46,66,"上一页",rosterPage>0,()->{rosterPage--;refresh();});
        button(left+span-66,bottom-46,66,"下一页",rosterPage+1<total,()->{rosterPage++;refresh();});
        button(left+73,bottom-46,span-146,"返回设置",true,()->{rosterPage=-1;refresh();});
    }

    private static int priority(CompoundTag row) {
        if (row.getBoolean("offline")) return 0;
        if (row.contains("bill")) return 1;
        if (row.contains("invite")) return 2;
        return row.getBoolean("transfer") ? 3 : 4;
    }

    private static boolean alert(CompoundTag row) {
        return row.getBoolean("offline") || row.getBoolean("stalled") || row.contains("bill") ||
                row.contains("invite") || row.getBoolean("transfer");
    }
    private static int count(List<CompoundTag> list,String key) {
        return (int)list.stream().filter(p->p.getBoolean(key)).count();
    }
    private void overview() {
        var cases=new LinkedHashMap<String,List<CompoundTag>>();
        for (var r:rows) cases.computeIfAbsent(r.getString("case"),k->new ArrayList<>()).add(r);
        var alerts=rows.stream().filter(HostScreen::alert).sorted(Comparator.comparingInt(HostScreen::priority)).toList();
        String[] names={"案件总览 "+cases.size(),"全部乘客 "+rows.size(),"需关注 "+alerts.size()};
        for (int i=0;i<3;i++) {
            int mode=i;
            boolean here=tab==i && scene.isEmpty() && selection==0;
            add(left+i*(span/3),top+32,span/3-2,19,names[i],!here,here,()->select(mode,""),null);
        }
        int done=count(rows,"done"),away=count(rows,"offline");
        String summary="心愿 "+done+"/"+rows.size()+"　离线 "+away+"　误点 "+data.getInt("delays");
        if (data.contains("poll")) summary+="　表决 "+data.getInt("voted")+"/"+rows.size();
        else summary+="　未发起 "+(rows.size()-count(rows,"started"));
        line(top+60,summary,SUB);
        if (selection!=0) {
            for (var r:rows) if (r.getInt("id")==selection) { detail(r); return; }
            selection=0;
        }
        if (tab==CASES) cases(cases); else passengers(tab==ALERTS ? alerts : rows);
    }

    private void cases(Map<String,List<CompoundTag>> cases) {
        int w=(span-4)/2,h=(bottom-top-109)/3;
        int first=paginate(cases.size(),6),i=0;
        for (var entry:cases.entrySet()) {
            int idx=i++-first;
            if (idx<0 || idx>=6) continue;
            String code=entry.getKey();
            var group=entry.getValue();
            var one=group.getFirst();
            int x=left+idx%2*(w+4),y=top+78+idx/2*h;
            int done=count(group,"done"),away=count(group,"offline");
            long alerts=group.stream().filter(HostScreen::alert).count();
            String title=code+"  "+one.getString("scene");
            int idle=one.getInt("idle");
            String status=done==group.size() ? "已收尾" : away>0 ? "离线 "+away :
                    count(group,"stalled")>0 ? "停留 "+idle+"s" : alerts>0 ? "待处理 "+alerts : "进行中";
            add(x,y,w,h-4,title,true,false,()->select(PEOPLE,code),g->{
                int bar=w-16;
                text(g,x+8,y+4,bar,title,INK);
                text(g,x+8,y+17,bar,done+"/"+group.size()+"　"+status,alerts>0 ? RUST : SEA);
                if (h>=52) {
                    String statusLine=group.stream().filter(HostScreen::alert).min(Comparator.comparingInt(HostScreen::priority))
                            .map(p->p.getString("job")+" · "+activity(p))
                            .orElse("已发起 "+count(group,"started")+" 人　未发起 "+(group.size()-count(group,"started"))+" 人");
                    text(g,x+8,y+31,bar,statusLine,SUB);
                }
                int yy=y+h-10;
                g.fill(x+8,yy,x+8+bar,yy+2,LINE);
                g.fill(x+8,yy,x+8+bar*done/group.size(),yy+2,SEA);
            });
        }
    }

    private int paginate(int size,int per) {
        pages=Math.max(1,(size+per-1)/per);
        page=Math.clamp(page,0,pages-1);
        int y=bottom-26;
        button(left,y,54,"上一页",page>0,()->{page--;refresh();});
        button(left+span-54,y,54,"下一页",page+1<pages,()->{page++;refresh();});
        String caption=page+1+" / "+pages+" 页　·　"+(tab==CASES ? "点案件查进度" : "点乘客看详情");
        if (toastTime>0) caption=toast;
        String label=caption;
        labels.add(g->text(g,left+60,y+5,span-120,label,SUB));
        return page*per;
    }

    private static String activity(CompoundTag r) {
        if (r.getBoolean("offline")) return r.getInt("grace")>0 ? "离线 · 等候 "+r.getInt("grace")+"s" : "持续缺席";
        if (r.contains("bill")) return r.getString("bill");
        if (r.contains("invite")) return r.getString("invite");
        if (r.getBoolean("transfer")) return "故交缺席 · 可转托";
        return r.getString("step");
    }

    private void passengers(List<CompoundTag> source) {
        int y=top+76;
        if (scene.isEmpty()) {
            search=new EditBox(font,left+2,y,span-57,17,Component.literal("搜索乘客"));
            search.setMaxLength(32);
            search.setHint(Component.literal("搜索案号、职业、姓名、玩家名或房号"));
            search.setValue(query);
            search.setResponder(value->{query=value;page=0;filterChanged=true;});
            addRenderableWidget(search);
            button(left+span-50,y,50,"清空",!query.isBlank(),()->search.setValue(""));
        } else {
            button(left,y,68,"返回案件",true,()->select(CASES,""));
            for (var r:rows) if (scene.equals(r.getString("case"))) {
                labels.add(g->text(g,left+76,y+5,span-78,scene+" · "+r.getString("scene")+"　停留 "+r.getInt("idle")+"s",INK));
                break;
            }
        }
        String key=query.strip().toLowerCase(Locale.ROOT);
        var visible=source.stream().filter(r->{
            if (!scene.isEmpty()) return scene.equals(r.getString("case"));
            if (key.matches("[0-9]+")) return key.equals(Integer.toString(r.getInt("room")));
            return (r.getString("job")+" "+r.getString("name")+" "+r.getString("case")+" "+
                    r.getString("player")+" "+r.getString("scene")).toLowerCase(Locale.ROOT).contains(key);
        }).toList();
        int per=Math.max(1,(bottom-top-132)/24);
        int first=paginate(visible.size(),per);
        if (visible.isEmpty()) line(y+36,key.isEmpty() && tab==ALERTS ? "目前没有需要关注的乘客。" : "没有符合条件的乘客。",SEA);
        for (int i=first;i<Math.min(first+per,visible.size());i++) {
            var r=visible.get(i);
            int yy=y+24+24*(i-first);
            String job=r.getString("case")+"  "+r.getString("job");
            int nameX=span/3;
            add(left,yy,span,22,job+" "+r.getString("player"),true,false,()->{selection=r.getInt("id");refresh();},g->{
                text(g,left+6,yy+6,nameX-8,job,INK);
                text(g,left+nameX,yy+6,span/4-6,r.getString("player"),SUB);
                text(g,left+nameX+span/4,yy+6,span-nameX-span/4-6,activity(r),alert(r) ? RUST : SEA);
            });
        }
    }

    private void detail(CompoundTag r) {
        int y=top+79;
        line(y,r.getString("case")+" · "+r.getString("scene")+"　"+r.getInt("room")+" 号房",SUB);
        line(y+16,r.getString("job")+"  "+r.getString("name")+"  /  "+r.getString("player"),INK);
        line(y+35,"行动　"+r.getString("step"),SEA);
        line(y+51,"单据　"+(r.contains("bill") ? r.getString("bill") : "无")+"　邀请　"+
                (r.contains("invite") ? r.getString("invite") : "无"),INK);
        String state=r.getBoolean("offline") ? activity(r) : "在线";
        if (r.getBoolean("transfer")) state+=" · 故交可转托";
        if (r.getBoolean("late")) state+=" · 已到末段";
        line(y+67,state+"　案件停留 "+r.getInt("idle")+"s",alert(r) ? RUST : SUB);
        if (bottom-top>=255) line(y+88,"提醒只发给本人，不代签、不代选。",SUB);
        button(left,bottom-46,span/2-2,"返回名单",true,()->{selection=0;refresh();});
        int wait=r.getInt("cooldown");
        button(left+span/2+2,bottom-46,span/2-2,r.getBoolean("offline") ? "乘客离线" : wait>0 ? "已提醒 "+wait+"s" : "提醒本人",
                !r.getBoolean("offline") && wait==0,()->send(HostDesk.REMIND,r.getInt("id")));
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0x99000000);
        g.fill(left-9,top,left+span+9,bottom,PAPER);
        g.fill(left-9,top,left+span+9,top+27,INK);
        g.fill(left-9,top,left+span+9,top+1,GOLD);
        g.renderItem(ModItems.HOST_BOOK.get().getDefaultInstance(),left+1,top+6);
        String clock=data.contains("rows") ? String.format(Locale.ROOT,"%02d:%02d",data.getInt("remaining")/60,data.getInt("remaining")%60) : "";
        String chapterTitle=data.getBoolean("lobby") ? "准备大厅" : data.getString("title");
        text(g,left+23,top+10,span-92,"主持人手册　/　"+chapterTitle,GOLD);
        text(g,left+span-60,top+10,38,clock,PAPER);
        for (var label:labels) label.accept(g);
        if (data.getBoolean("lobby") || selection!=0)
            text(g,left+3,bottom-19,span-6,toastTime>0 ? toast : "白榆线　·　仅主持人可见　·　每秒更新",SUB);
        for (var child:children()) if (child instanceof net.minecraft.client.gui.components.Renderable widget) widget.render(g,mx,my,delta);
    }
}
