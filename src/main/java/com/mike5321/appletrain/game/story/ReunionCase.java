package com.mike5321.appletrain.game.story;

import net.minecraft.nbt.CompoundTag;

/** A01–04. Meetings are bilateral, time-limited and range-checked by JourneyState.
 * Private kinship, a message to a relative, and publication permission are separate facts.
 */
final class ReunionCase implements PersonalTask {
    private static final int CLOCK = 1, SINGER = 2, LEADER = 3, EDITOR = 4;
    private enum Place { NONE, DINER, DOOR }
    private enum Route { WAITING, BROTHER, EDITOR, RELAY, REFUSED }
    private enum Answer { NONE, WINDOW, COUNTER, RETRY, VERIFIED }
    private enum Decision { PENDING, FAMILY, PEACE, REFUSE }
    private enum Service { NONE, ESCORT, DELIVERED, RELAYED, RESPECTED, CLOSED }
    private enum Notice {
        OPEN("待回复"), ORIGINAL("照登匿名启事"), SAFE("只登「人已平安」"), BLANK("撤稿留白");
        final String text;
        Notice(String text) { this.text = text; }
    }

    private java.util.Set<Integer> absent = java.util.Set.of();
    @Override public void absent(java.util.Set<Integer> ids) { absent = java.util.Set.copyOf(ids); }

    private boolean blocked(int card) {
        return switch (card) {
            case CLOCK -> absent.contains(SINGER)
                    || (!arrived && route == Route.RELAY && absent.contains(LEADER))
                    || (!arrived && route == Route.EDITOR && absent.contains(EDITOR));
            case SINGER -> absent.contains(CLOCK) || (!arrived && route == Route.EDITOR && absent.contains(EDITOR))
                    || (!arrived && route == Route.RELAY && absent.contains(LEADER));
            case LEADER -> absent.contains(SINGER) || (!arrived && absent.contains(route == Route.EDITOR ? EDITOR : CLOCK));
            case EDITOR -> absent.contains(CLOCK) || absent.contains(SINGER);
            default -> false;
        };
    }

    private Place place = Place.NONE;
    private Route route = Route.WAITING;
    private Answer answer = Answer.NONE;
    private Decision decision = Decision.PENDING;
    private Service service = Service.NONE;
    private Notice permission = Notice.OPEN, instruction = Notice.OPEN, edition = Notice.OPEN;
    private boolean offered, consulted, arrived, archived;

    @Override public boolean includes(int card) { return card >= CLOCK && card <= EDITOR; }

    // A meeting before the relevant invitation is never retroactively treated as consent.
    @Override public boolean meet(int first, int second) {
        int a = Math.min(first, second), b = Math.max(first, second);
        if (route == Route.WAITING || route == Route.REFUSED || archived) return false;
        if (!arrived && a == SINGER && b == LEADER && service == Service.NONE) {
            service = Service.ESCORT;
            return true;
        }
        if (!arrived && ((route == Route.BROTHER && a == CLOCK && b == SINGER)
                || (route == Route.EDITOR && a == SINGER && b == EDITOR)
                || (route == Route.RELAY && service == Service.ESCORT && a == CLOCK && b == LEADER))) {
            arrived = true;
            if (route == Route.RELAY) {
                service = Service.RELAYED;
                decision = Decision.PEACE;
            }
            return true;
        }
        // The singer confirms the handover with the escort after meeting the destination.
        if (arrived && a == SINGER && b == LEADER && service == Service.ESCORT) {
            service = Service.DELIVERED;
            return true;
        }
        return false;
    }

    java.util.Set<Integer> pendingMeetCards(int card) {
        if (complete(card) || archived) return java.util.Set.of();
        return switch (card) {
            case CLOCK -> !arrived && route == Route.BROTHER ? java.util.Set.of(SINGER)
                    : !arrived && route == Route.RELAY ? java.util.Set.of(LEADER)
                    : java.util.Set.of();
            case SINGER -> {
                if (route == Route.WAITING || route == Route.REFUSED) yield java.util.Set.of();
                if (!arrived) {
                    if (route == Route.RELAY) {
                        yield service == Service.NONE ? java.util.Set.of(LEADER) : java.util.Set.of();
                    }
                    int dest = route == Route.BROTHER ? CLOCK : EDITOR;
                    yield service == Service.NONE ? java.util.Set.of(LEADER, dest) : java.util.Set.of(dest);
                }
                yield service == Service.ESCORT ? java.util.Set.of(LEADER) : java.util.Set.of();
            }
            case LEADER -> {
                if (route == Route.WAITING || route == Route.REFUSED) yield java.util.Set.of();
                if (service == Service.NONE && !arrived) yield java.util.Set.of(SINGER);
                if (service == Service.ESCORT && route == Route.RELAY && !arrived) yield java.util.Set.of(CLOCK);
                if (service == Service.ESCORT && route != Route.RELAY && arrived) yield java.util.Set.of(SINGER);
                yield java.util.Set.of();
            }
            case EDITOR -> consulted && route == Route.EDITOR && !arrived ? java.util.Set.of(SINGER) : java.util.Set.of();
            default -> java.util.Set.of();
        };
    }

    @Override public Prompt prompt(int card, boolean late) {
        Prompt p = new Prompt();
        late |= blocked(card);
        switch (card) {
            case CLOCK -> clock(p, late);
            case SINGER -> singer(p, late);
            case LEADER -> leader(p, late);
            case EDITOR -> editor(p, late);
            default -> throw new IllegalArgumentException("Unknown reunion participant");
        }
        return p;
    }

    private void clock(Prompt p, boolean late) {
        if (archived) {
            p.hint("已暂停寻人，未收到的授权保持空白。");
        } else if (instruction != Notice.OPEN) {
            p.hint("已将处理意见交给编辑。亲属关系不会写上报纸。");
        } else if (place == Place.NONE) {
            p.hint("选一个约见地点，托人请歌手来。她可以拒绝，或只让领队带句话。");
            p.add("door", "约在一号房门口", () -> place = Place.DOOR);
            p.add("diner", "约在餐车", () -> place = Place.DINER);
        } else if (permission != Notice.OPEN) {
            p.hint("请尊重她的选择，向编辑提交意见。只允许缩小公开范围。");
            if (permission != Notice.BLANK)
                p.add("respect", permission.text, () -> instruction = permission);
            p.add("withdraw", "撤回寻人启事", () -> instruction = Notice.BLANK);
        } else if (route == Route.BROTHER && answer == Answer.WINDOW) {
            p.hint("她说「橱窗那只」。核对家里的记忆，再由她决定是否相认。");
            p.add("verify", "暗号吻合", () -> answer = Answer.VERIFIED);
        } else if (route == Route.BROTHER && answer == Answer.COUNTER) {
            p.hint("她说「柜台那只」。和你的记忆不符，别急着认亲。");
            p.add("retry", "请她再想一想", () -> answer = Answer.RETRY);
        } else {
            p.hint(switch (route) {
                case WAITING -> "等待歌手回复邀请。";
                case BROTHER -> !arrived ? "与歌手在约定地点互点见证，再问家里哪只钟最准。"
                        : answer != Answer.VERIFIED ? "已见到歌手，等她回答哪只钟最准。" : "暗号已核对。等她决定相认与刊登范围。";
                case EDITOR -> "她想先见编辑，等她给你答复。";
                case RELAY -> !arrived ? "等领队接到口信，与领队互点见证接收。" : "领队已转告平安，等她给报馆授权。";
                case REFUSED -> "她不愿见面，请撤回启事。";
            });
            if (late) p.add("archive", "停止追问并封存", () -> archived = true);
        }
    }

    private void refuse() {
        decision = Decision.REFUSE;
        route = Route.REFUSED;
        permission = Notice.BLANK;
    }

    private void singer(Prompt p, boolean late) {
        if (permission != Notice.OPEN) {
            p.hint("决定已送出。报馆只能按你的授权处理，永远不能刊登艺名。");
        } else if (archived && decision != Decision.PENDING) {
            p.hint("寻人启事已封存。保留私人答复，确认不公开。");
            p.add("blank", "确认保密", () -> permission = Notice.BLANK);
        } else if (archived || (place == Place.NONE && late)) {
            p.hint("这次联络未果，你可以主动保密。");
            p.add("decline", "不公开，保密", this::refuse);
        } else if (place == Place.NONE) {
            p.hint("等待钟表匠发来约见。你有权拒绝，报纸上不会出现你的艺名。");
        } else if (decision != Decision.PENDING) {
            p.hint("亲属答复和报馆授权分开。选择允许刊登的最大范围，提交后锁定。");
            p.add("safe", "仅登人已平安", () -> permission = Notice.SAFE);
            p.add("blank", "要求留白", () -> permission = Notice.BLANK);
            p.add("original", "保留匿名原文", () -> permission = Notice.ORIGINAL);
        } else if (route == Route.WAITING) {
            p.hint("决定要见谁。可先找领队互点见证，委托陪同或带话。");
            if (!absent.contains(CLOCK)) p.add("brother", "见钟表匠", () -> route = Route.BROTHER);
            if (!absent.contains(EDITOR)) p.add("editor", "先见编辑", () -> route = Route.EDITOR);
            if (service != Service.CLOSED && !absent.contains(LEADER)) p.add("relay", "托领队报平安", () -> route = Route.RELAY);
            p.add("decline", "婉拒并保密", this::refuse);
        } else {
            if (!arrived) {
                String destination = route == Route.BROTHER ? "钟表匠" : "报馆编辑";
                p.hint(route == Route.RELAY ? (service == Service.ESCORT ? "领队已接下口信，等他见钟表匠。" : "与领队互点见证，只托他转达平安。")
                        : (service == Service.ESCORT ? "领队已同行。" : "需要陪同可先和领队互点见证。")
                        + "与" + destination + "互点见证确认抵达。");
            } else if (route == Route.BROTHER && (answer == Answer.NONE || answer == Answer.RETRY)) {
                p.hint((answer == Answer.RETRY ? "答案没对上，再想一想。" : "") + "家里哪只钟最准？只有钟表匠会收到答案。");
                p.add("window", "橱窗那只", () -> answer = Answer.WINDOW);
                p.add("counter", "柜台那只", () -> answer = Answer.COUNTER);
            } else if (route == Route.EDITOR || answer == Answer.VERIFIED) {
                p.hint("选择给钟表匠的私人答复。下一步再决定报纸能写什么。");
                if (answer == Answer.VERIFIED)
                    p.add("family", "私下相认", () -> decision = Decision.FAMILY);
                p.add("peace", "只向他报平安", () -> decision = Decision.PEACE);
            } else {
                p.hint("等钟表匠核对暗号。");
            }
            if (blocked(SINGER)) p.hint("约见对象缺席。可以等候，也可停止会面并保密。");
            p.add("decline", "停止会面并保密", this::refuse);
        }
    }

    private void leader(Prompt p, boolean late) {
        if (complete(LEADER)) {
            p.hint("交接结束。请为歌手保留私人答复。");
        } else if (route == Route.REFUSED || archived || (arrived && service == Service.NONE)) {
            p.hint("她不再需要陪同。尊重她的选择，不追问来由。");
            p.add("standdown", "停止跟随，守密", () -> service = Service.RESPECTED);
        } else {
            if (!offered && service == Service.NONE)
                p.add("offer", "主动提出陪同", () -> offered = true);
            if (route == Route.WAITING) p.hint("等歌手决定去向。未获同意前不要跟随。");
            else if (service == Service.NONE) p.hint("与歌手互点见证，接下她的委托。");
            else if (route == Route.RELAY) p.hint("与钟表匠互点见证，转达「人已平安」。不要透露其他信息。");
            else if (arrived) p.hint("歌手已抵达。再和她互点见证确认安全交接。");
            else p.hint("陪她去见" + (route == Route.BROTHER ? "钟表匠" : "编辑") + "。等他们互点见证，再找她交接。");
            if (late && (offered || service == Service.ESCORT))
                p.add("close", "停止等候并守密", () -> service = Service.CLOSED);
        }
    }

    private void editor(Prompt p, boolean late) {
        if (edition != Notice.OPEN) {
            p.hint("版面已锁定，决定和理由已回告双方。");
        } else if (!consulted) {
            p.hint("向双方分别征询刊登范围。你会收到两份意见，不能查看暗号和私人答复。");
            p.add("consult", "向双方征询", () -> consulted = true);
        } else if (instruction != Notice.OPEN || archived) {
            p.hint("在双方授权范围内定稿。选择留白可保护当事人，理由随决定一并回告。");
            if (!archived && instruction == permission && permission != Notice.BLANK)
                p.add("print", permission.text, () -> edition = permission);
            p.add("hold", "保护隐私，留白", () -> edition = Notice.BLANK);
        } else {
            p.hint(route == Route.EDITOR && !arrived ? "歌手要先见你。与她互点见证，再等两人提交意见。" : "等待两份意见。缺任何一方的同意都不能刊登。");
            if (late) p.add("hold", "未获双签，留白", () -> edition = Notice.BLANK);
        }
    }

    @Override public Progress progress(int card) {
        if (complete(card)) return Progress.waitFor("心愿已收尾");
        if (blocked(card)) return Progress.waitFor("有人缺席 · 查看寻亲行动");
        // Deliberately omit the meeting place, passphrase, answer, and publication scope.
        return switch (card) {
            case CLOCK -> {
                if (place==Place.NONE) yield Progress.first();
                if (permission!=Notice.OPEN || answer==Answer.WINDOW || answer==Answer.COUNTER) yield Progress.ready();
                if (!arrived && route==Route.RELAY) yield Progress.waitFor("待会面 · 剧团领队");
                if (!arrived && route==Route.BROTHER) yield Progress.waitFor("待会面 · 歌手");
                yield Progress.waitFor("待答复 · 歌手");
            }
            case SINGER -> {
                if (place==Place.NONE && !archived) yield new Progress(false,"待邀请 · 钟表匠",false);
                if (archived || decision!=Decision.PENDING) yield Progress.ready();
                if (route==Route.WAITING) yield Progress.first();
                if (arrived) yield answer==Answer.WINDOW || answer==Answer.COUNTER
                        ? Progress.waitFor("待核对 · 钟表匠") : Progress.ready();
                yield Progress.waitFor(switch (route) {
                    case RELAY -> service==Service.ESCORT ? "待转达 · 剧团领队" : "待会面 · 剧团领队";
                    case EDITOR -> "待会面 · 报馆编辑";
                    default -> "待会面 · 钟表匠";
                });
            }
            case LEADER -> {
                if (archived || route==Route.REFUSED || (arrived && service==Service.NONE)) yield Progress.ready();
                if (!offered && service==Service.NONE) yield Progress.first();
                if (route==Route.WAITING) yield Progress.waitFor("待答复 · 歌手");
                if (service==Service.NONE || arrived) yield Progress.waitFor("待会面 · 歌手");
                yield Progress.waitFor(route==Route.RELAY ? "待会面 · 钟表匠" : "等候陪同交接");
            }
            case EDITOR -> {
                if (!consulted) yield Progress.first();
                if (archived || instruction!=Notice.OPEN) yield Progress.ready();
                if (route==Route.EDITOR && !arrived) yield Progress.waitFor("待会面 · 歌手");
                yield Progress.waitFor("等待当事人答复");
            }
            default -> throw new IllegalArgumentException("Unknown card");
        };
    }

    private String reply() {
        return switch (decision) {
            case FAMILY -> "她愿意私下相认";
            case PEACE -> "她只托一句平安";
            case REFUSE -> "她婉拒会面，要求保密";
            case PENDING -> "等候私人答复";
        };
    }

    private String proof() {
        return switch (edition) {
            case OPEN -> consulted ? "报馆正在征询" : "等待编辑征询";
            case ORIGINAL -> "照登匿名启事，沿用双方同意的原稿";
            case SAFE -> "只登「人已平安」，其余内容保密";
            case BLANK -> "本栏留白，保护当事人隐私";
        };
    }

    @Override public String outcome(int card) {
        return switch (card) {
            case CLOCK -> archived ? "停止追问，封存未决" : instruction != Notice.OPEN ? reply() + "，已答复报馆" : "";
            case SINGER -> permission != Notice.OPEN ? (decision == Decision.FAMILY ? "私下相认" :
                    decision == Decision.PEACE ? "只报平安" : "婉拒相认") + "，已锁定授权" : "";
            case LEADER -> switch (service) {
                case DELIVERED -> "已陪同并确认交接";
                case RELAYED -> "已代传平安";
                case RESPECTED -> "尊重选择，停止跟随";
                case CLOSED -> "等候未果，守密收尾";
                default -> "";
            };
            case EDITOR -> edition != Notice.OPEN ? "已定稿并回告双方" : "";
            default -> "";
        };
    }

    @Override public String status(int card) {
        String where = switch (place) {
            case NONE -> "尚未约见";
            case DOOR -> "约在一号房门口";
            case DINER -> "约在餐车";
        };
        String travel = switch (route) {
            case WAITING -> "等歌手选择";
            case BROTHER -> "去见钟表匠";
            case EDITOR -> "先见编辑";
            case RELAY -> "由领队传话";
            case REFUSED -> "已停止会面";
        };
        if (archived) travel = "寻人已暂停";
        String escort = switch (service) {
            case NONE -> offered ? "领队愿意陪同" : "可请领队陪同";
            case ESCORT -> "领队已接单";
            default -> "领队已收尾";
        };
        // The editor only receives publication instructions. The escort only sees logistics.
        if (card == EDITOR) {
            String info = consulted ? "歌手 · " + permission.text + "  /  钟表匠 · " +
                    (archived ? "已封存" : instruction.text) : "等待征询";
            if (route == Route.EDITOR) info += arrived ? "　已会面" : "　" + where;
            return info + "\n" + proof();
        }
        if (card == LEADER) return where + " · " + travel + "\n" + escort;
        String message = card == CLOCK ? reply() : "报馆授权 · " + permission.text;
        if (card == SINGER && arrived && service == Service.ESCORT)
            message = "已抵达，请再与领队互点见证交接";
        return where + " · " + travel + (card == SINGER ? " · " + escort : "") + "\n" + message + "\n" + proof();
    }

    @Override public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("place", place.name());
        tag.putString("route", route.name());
        tag.putString("answer", answer.name());
        tag.putString("decision", decision.name());
        tag.putString("service", service.name());
        tag.putString("permission", permission.name());
        tag.putString("instruction", instruction.name());
        tag.putString("edition", edition.name());
        tag.putBoolean("offered", offered);
        tag.putBoolean("consulted", consulted);
        tag.putBoolean("arrived", arrived);
        tag.putBoolean("archived", archived);
        return tag;
    }

    static ReunionCase restore(CompoundTag tag) {
        var task = new ReunionCase();
        task.place = Place.valueOf(tag.getString("place"));
        task.route = Route.valueOf(tag.getString("route"));
        task.answer = Answer.valueOf(tag.getString("answer"));
        task.decision = Decision.valueOf(tag.getString("decision"));
        task.service = Service.valueOf(tag.getString("service"));
        task.permission = Notice.valueOf(tag.getString("permission"));
        task.instruction = Notice.valueOf(tag.getString("instruction"));
        task.edition = Notice.valueOf(tag.getString("edition"));
        task.offered = tag.getBoolean("offered");
        task.consulted = tag.getBoolean("consulted");
        task.arrived = tag.getBoolean("arrived");
        task.archived = tag.getBoolean("archived");
        return task;
    }
}
