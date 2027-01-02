package com.mike5321.appletrain.game.story;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.function.IntFunction;

/** Round-local, private contacts. Pending consent and bearings never survive a reload. */
final class JourneyContacts {
    enum Kind {
        FIND("寻人"), MEET("见证"), EXTRA("案外见证"), REPAIR("抢修");
        final String label;
        Kind(String label) { this.label = label; }
    }
    record Invite(String token, int from, int to, Kind kind, long expires) {
        boolean involves(int id) { return id == from || id == to; }
        int other(int id) { return id == from ? to : from; }
    }
    private record Bearing(int angle, int distance, int height) {}
    private record Notice(String text, long until) {}
    private final List<Invite> pending = new ArrayList<>();
    private final List<Invite> guides = new ArrayList<>();
    private final Map<Integer,Bearing> bearings = new HashMap<>();
    private final Map<Integer,Notice> notices = new HashMap<>();
    private final Map<Integer,Long> nextFind = new HashMap<>();
    private final Set<Integer> dirty = new HashSet<>();

    void clear() {
        pending.clear();
        guides.clear();
        bearings.clear();
        notices.clear();
        nextFind.clear();
        dirty.clear();
    }

    void notice(int id, String text, long now) {
        notices.put(id,new Notice(text,now+100));
        dirty.add(id);
    }

    void flush(Collection<ServerPlayer> players, java.util.function.ToIntFunction<ServerPlayer> idOf) {
        if (dirty.isEmpty()) return;
        for (var p : players) if (dirty.contains(idOf.applyAsInt(p))) JourneyState.sync(p);
        dirty.clear();
    }

    Invite guide(int id) {
        return guides.stream().filter(i -> i.involves(id)).findFirst().orElse(null);
    }
    Invite incoming(int from, int to, Kind kind, long now) {
        return pending.stream().filter(i -> i.from == from && i.to == to && i.kind == kind
                && now < i.expires).findFirst().orElse(null);
    }
    Invite byToken(int id, String token, long now) {
        return pending.stream().filter(i -> i.involves(id) && i.token.equals(token) && now < i.expires)
                .findFirst().orElse(null);
    }

    String invite(int from, int to, Kind kind, long now) {
        boolean find = kind == Kind.FIND;
        if (find && (guide(from) != null || guide(to) != null)) return "已有寻人指引，请先结束或稍后再试。";
        if (find && now < nextFind.getOrDefault(from,0L)) return "请稍候再约见。";
        if (find && incoming(to,from,kind,now)!=null) return "对方已经邀请你，请打开「提醒」。";
        if (pending.stream().filter(i -> i.to==to && i.expires>now).count()>=4) return "对方待办较多，请稍后再试。";
        for (Invite i : List.copyOf(pending)) {
            if (i.from!=from || (i.kind==Kind.FIND)!=find) continue;
            if (i.expires>now && (find || i.expires>now+560)) return "已有邀请，请在「提醒」查看或撤回。";
            remove(i);
        }
        Invite i = new Invite(UUID.randomUUID().toString(),from,to,kind,now+600);
        notices.remove(from);
        notices.remove(to);
        pending.add(i);
        if (find) nextFind.put(from,now+100);
        dirty.add(from);
        dirty.add(to);
        return "";
    }

    void remove(Invite i) {
        pending.remove(i);
        if (guides.remove(i)) {
            bearings.remove(i.from);
            bearings.remove(i.to);
        }
        dirty.add(i.from);
        dirty.add(i.to);
    }

    void close(Invite i, String reason, long now) {
        remove(i);
        notice(i.from,reason,now);
        notice(i.to,reason,now);
    }

    void startGuide(Invite i, long now, IntFunction<ServerPlayer> player) {
        remove(i);
        for (Invite other : List.copyOf(pending)) {
            if (other.kind==Kind.FIND && (other.involves(i.from) || other.involves(i.to)))
                close(other,"另一方已开始寻人，本次约见已关闭。",now);
        }
        Invite guide = new Invite(i.token,i.from,i.to,Kind.FIND,now+1200);
        guides.add(guide);
        update(guide,player,now);
    }

    private void bearing(int id, ServerPlayer self, ServerPlayer peer) {
        var v = peer.position().subtract(self.position());
        // Send only a rounded bearing and range to the consenting pair, never absolute coordinates.
        Bearing b = new Bearing((int)Math.round(Math.toDegrees(Math.atan2(-v.x,v.z))),
                (int)Math.ceil(v.length()),(int)Math.round(v.y));
        if (!b.equals(bearings.put(id,b))) dirty.add(id);
    }

    private void update(Invite i, IntFunction<ServerPlayer> player, long now) {
        var a=player.apply(i.from);
        var b=player.apply(i.to);
        if (a==null || b==null || a.level()!=b.level()) {
            close(i,"乘客已离开，寻人结束。",now);
            return;
        }
        bearing(i.from,a,b);
        bearing(i.to,b,a);
    }

    void leave(int id, long now) {
        for (Invite i : List.copyOf(pending)) if (i.involves(id)) close(i,"乘客离线，邀请已撤销。",now);
        Invite guide=guide(id);
        if (guide!=null) close(guide,"乘客离线，寻人已结束。",now);
        notices.remove(id);
    }

    void tick(long now, IntFunction<ServerPlayer> player) {
        for (Invite i : List.copyOf(pending))
            if (now>=i.expires) close(i,i.kind.label+"邀请已过期。",now);
        for (Invite i : List.copyOf(guides)) {
            if (now>=i.expires) close(i,"寻人时间已到，方向共享已结束。",now);
            else if (now%10==0) update(i,player,now);
        }
    }

    Invite nextFor(int id) {
        return pending.stream().filter(i -> i.to==id).findFirst()
                .orElseGet(() -> pending.stream().filter(i -> i.from==id).findFirst().orElse(null));
    }

    void project(int id, CompoundTag view, IntFunction<String> display, IntFunction<UUID> uuidOf) {
        var list=new ListTag();
        // Incoming first, then outgoing. Only either participant can see an invitation.
        for (int pass=0;pass<2;pass++) for (Invite i : pending) {
            if (!i.involves(id) || (i.to==id)!=(pass==0)) continue;
            var row=new CompoundTag();
            row.putString("token",i.token);
            row.putLong("expires",i.expires);
            row.putString("kind",i.kind.label);
            row.putString("who",display.apply(i.other(id)));
            UUID peerUuid = uuidOf.apply(i.other(id));
            if (peerUuid != null) row.putString("peerUuid", peerUuid.toString());
            row.putBoolean("incoming",i.to==id);
            list.add(row);
        }
        view.put("invites",list);
        var i=guide(id);
        var b=bearings.get(id);
        if (i!=null && b!=null) {
            var tag=new CompoundTag();
            tag.putString("who",display.apply(i.other(id)));
            tag.putString("token",i.token);
            tag.putLong("expires",i.expires);
            tag.putInt("angle",b.angle);
            tag.putInt("distance",b.distance);
            tag.putInt("height",b.height);
            view.put("guide",tag);
        }
    }

    void toast(int id, CompoundTag view, long now) {
        Notice n=notices.get(id);
        if (n!=null && n.until>now) {
            view.putString("notice",n.text);
            view.putLong("noticeUntil",n.until);
        }
    }
}
