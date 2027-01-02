package com.mike5321.appletrain.game.story;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.minecraft.nbt.CompoundTag;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** An ordered set of individual decisions, with explicit recipients and inter-player dependencies.
 * Only authorised text is projected into a player's view. A reference to an absent actor never
 * satisfies an authorisation check, even if their absence lets a dependent step proceed.
 */
final class ScriptedCase implements PersonalTask {
    private record Option(String label, Map<String,Integer> when, boolean unsigned) {}
    private record Step(String id, int actor, List<Integer> readers, boolean report,
                        List<Integer> meet, List<String> after, boolean witness, boolean poll,
                        String prompt, List<Option> choices) {}
    private static final Map<String,List<Step>> SCRIPTS = load();

    private static Map<String,List<Step>> load() {
        try (var input = ScriptedCase.class.getResourceAsStream("/data/appletrain/story/episodes.json");
             var reader = new InputStreamReader(Objects.requireNonNull(input), StandardCharsets.UTF_8)) {
            Map<String,List<Step>> scripts = new Gson().fromJson(reader, new TypeToken<Map<String,List<Step>>>() {});
            for (var ch : StoryBook.BOOK.chapters()) {
                for (int scene = 1; scene <= 12; scene++) {
                    String name = code(ch, scene);
                    if (name.equals("A01")) continue;
                    List<Step> script = Objects.requireNonNull(scripts.get(name), name);
                    Map<String,Step> seen = new HashMap<>();
                    for (Step s : script) {
                        if (ch.card(s.actor).scene() != scene || s.choices.isEmpty() || s.choices.size()>4
                                || !s.id.startsWith(Integer.toString(s.actor)) || seen.containsKey(s.id))
                            throw new IllegalStateException("Bad step " + name + s.id);
                        for (int other : s.meet) if (ch.card(other).scene() != scene || other == s.actor)
                            throw new IllegalStateException("Bad meeting " + name + s.id);
                        for (int other : s.readers) if (ch.card(other).scene() != scene)
                            throw new IllegalStateException("Bad recipient " + name + s.id);
                        for (String ref : s.after) {
                            Step previous = seen.get(ref);
                            if (previous == null || !previous.readers.contains(s.actor))
                                throw new IllegalStateException("Hidden prerequisite " + name + s.id + ref);
                        }
                        for (Option choice : s.choices) for (var when : choice.when.entrySet()) {
                            String key = when.getKey();
                            if (key.equals("poll") || key.equals("witness")) continue;
                            Step prior = seen.get(key);
                            if (prior == null || (prior.actor != s.actor && !s.after.contains(key))
                                    || when.getValue() < 1 || when.getValue() > prior.choices.size())
                                throw new IllegalStateException("Bad branch " + name + s.id + key);
                        }
                        seen.put(s.id,s);
                    }
                    for (var c : ch.cards()) if (c.scene() == scene && script.stream().filter(s -> s.actor == c.id()).count() < 2)
                        throw new IllegalStateException("Incomplete role " + name + c.id());
                }
            }
            return scripts;
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot load occupation scripts", ex);
        }
    }

    private static String code(StoryBook.Chapter ch, int scene) {
        return ch.code() + (scene < 10 ? "0" : "") + scene;
    }

    private final StoryBook.Chapter chapter;
    private final String code;
    private final int poll;
    private final boolean rehearsal;
    private final List<Step> script;
    private final Map<Integer,List<Step>> paths = new LinkedHashMap<>();
    private final Map<Integer,Set<Integer>> contacts = new HashMap<>();
    private final Map<String,Step> byKey = new HashMap<>();
    private final Map<String,Integer> answers = new LinkedHashMap<>();
    private final Set<Integer> pairs = new HashSet<>(), witnessed = new HashSet<>(), sealed = new HashSet<>();
    private Set<Integer> absent = Set.of();
    @Override public void absent(Set<Integer> ids) { absent = Set.copyOf(ids); }
    private int vote;

    ScriptedCase(StoryBook.Chapter ch, int scene, List<Integer> roles, boolean rehearsal) {
        this.chapter = ch;
        this.code = code(ch, scene);
        this.poll = scene >= 10 ? scene - 9 : code.equals("A02") ? 1 : 0;
        this.rehearsal = rehearsal;
        this.script = SCRIPTS.get(code);
        for (int id : roles) {
            paths.put(id, script.stream().filter(s -> s.actor == id).toList());
            contacts.put(id, new TreeSet<>());
        }
        for (Step s : script) {
            byKey.put(s.id, s);
            if (!includes(s.actor)) continue;
            for (int peer : s.meet) if (includes(peer)) {
                contacts.get(s.actor).add(peer);
                contacts.get(peer).add(s.actor);
            }
        }
    }

    @Override public boolean includes(int card) { return paths.containsKey(card); }
    private String job(int id) { return chapter.card(id).job(); }
    private static int pair(int a, int b) { return Math.min(a,b) * 100 + Math.max(a,b); }
    private boolean started(int id) { return answers.containsKey(paths.get(id).getFirst().id); }
    private Step next(int id) {
        if (sealed.contains(id)) return null;
        for (Step step : paths.get(id)) if (!answers.containsKey(step.id)) return step;
        return null;
    }

    boolean needsWitness(int id) {
        Step s = next(id);
        return s != null && !witnessed.contains(id) && (s.witness ||
                s.choices.stream().anyMatch(o -> o.when.containsKey("witness") && allowed(id,o,true)));
    }
    boolean witness(int id) { return needsWitness(id) && witnessed.add(id); }

    boolean hasStarted(int id) { return includes(id) && started(id); }
    Set<Integer> expectedContacts(int id) {
        return contacts.containsKey(id) ? Collections.unmodifiableSet(contacts.get(id)) : Set.of();
    }
    boolean hasMet(int a, int b) { return pairs.contains(pair(a, b)); }

    @Override public boolean meet(int a, int b) {
        if (!includes(a) || !includes(b) || !started(a) || !started(b)) return false;
        boolean changed = contacts.get(a).contains(b) && pairs.add(pair(a,b));
        // A small rehearsal has no passengers outside the cast. A new handshake can attest.
        if (rehearsal && !changed) changed = witness(a) | witness(b);
        return changed;
    }

    private boolean allowed(int id, Option choice, boolean assumeWitness) {
        for (var pre : choice.when.entrySet()) {
            int answer = switch (pre.getKey()) {
                case "poll" -> vote;
                case "witness" -> assumeWitness || witnessed.contains(id) ? 1 : 0;
                default -> answers.getOrDefault(pre.getKey(),0);
            };
            if (answer != pre.getValue()) return false;
        }
        return true;
    }

    @Override public Progress progress(int id) {
        Step s=next(id);
        if (s==null) return Progress.waitFor("心愿已收尾");
        if (!started(id)) return Progress.first();
        String blocker=blockedBy(s);
        if (!blocker.isEmpty()) return Progress.waitFor(blocker+" · 可备案");
        var expected=s==paths.get(id).getLast() ? contacts.get(id) : s.meet;
        List<String> missing=new ArrayList<>();
        for (int peer:expected)
            if (includes(peer) && !pairs.contains(pair(id,peer))) missing.add(job(peer));
        if (!missing.isEmpty()) return Progress.waitFor("待会面 · "+String.join("、",missing));
        for (String ref:s.after) {
            int peer=byKey.get(ref).actor;
            if (includes(peer) && !answers.containsKey(ref)) return Progress.waitFor("待答复 · "+job(peer));
        }
        if (s.witness && !witnessed.contains(id)) return Progress.waitFor(rehearsal ? "待额外见证" : "待案外见证");
        if (s.poll && vote==0) return new Progress(true,"等待行车表决",true);
        for (int i=0;i<s.choices.size();i++) {
            if (!allowed(id,s.choices.get(i),false)) continue;
            var rule=JourneyLedger.rule(code+"_"+s.id+"_"+(i+1));
            if (rule!=null && absent.contains(rule.peer())) return Progress.waitFor("交接暂停 · "+job(rule.peer())+"缺席");
        }
        return Progress.ready();
    }

    private String waiting(Step s) {
        int id = s.actor;
        // A role cannot leave while someone else's required meeting with it is outstanding.
        var expected = s == paths.get(id).getLast() ? contacts.get(id) : s.meet;
        List<String> missing = new ArrayList<>();
        for (int peer : expected) if (includes(peer) && !pairs.contains(pair(id,peer)))
            missing.add(job(peer) + (started(peer) ? "" : "（未发起）"));
        if (!missing.isEmpty()) return "双方先提交首条行动，再互点见证 · " + String.join("、",missing);
        for (String ref : s.after) {
            Step source = byKey.get(ref);
            if (includes(source.actor) && !answers.containsKey(ref)) return "等待" + job(source.actor) + "的答复。";
        }
        if (s.witness && !witnessed.contains(id)) return witnessHint();
        if (s.poll && vote == 0) return "等待「" + chapter.events().get(poll-1).title() + "」表决，结果将决定下一步。";
        return "";
    }

    private String witnessHint() {
        return rehearsal ? "试演时与同案人再互点一次见证。" : "请与一位案外乘客互点见证，不占故交名额。";
    }

    // A participant can finish their choices before somebody needs their signature.
    // Use only decisions visible to this reader, never private answers or account balances.
    private String signatureHint(int id) {
        Set<String> possible = new LinkedHashSet<>();
        for (Step step : script) {
            if (!includes(step.actor) || step.actor == id || absent.contains(step.actor)) continue;
            if (step.after.stream().anyMatch(ref -> byKey.get(ref).actor == id
                    && sealed.contains(id) && !answers.containsKey(ref))) continue;
            if (answers.containsKey(step.id)) {
                var signed = JourneyLedger.rule(code+"_"+step.id+"_"+answers.get(step.id));
                if (step.readers.contains(id) || (signed != null && signed.peer() == id)) continue;
            }
            for (int i=0; i<step.choices.size(); i++) {
                var rule = JourneyLedger.rule(code+"_"+step.id+"_"+(i+1));
                if (rule == null || rule.peer() != id) continue;
                boolean blocked = false;
                for (var pre : step.choices.get(i).when.entrySet()) {
                    String ref = pre.getKey();
                    Step source = byKey.get(ref);
                    if ("poll".equals(ref) && vote != 0 && vote != pre.getValue()) blocked = true;
                    if (source != null && (!includes(source.actor) ||
                            (source.actor == id || source.readers.contains(id)) && answers.containsKey(ref)
                                    && !answers.get(ref).equals(pre.getValue()))) blocked = true;
                }
                if (!blocked) possible.add(job(step.actor));
            }
        }
        return possible.isEmpty() ? "已收尾。往来页可回看获准分享的答复。"
                : "心愿已完成。"+String.join("、",possible)+"可能还要找你签收，请留在附近，留意「待签」。";
    }

    // Only unblock a specific missing dependency. A sealed step is never counted as an answer.
    private String blockedBy(Step step) {
        int id = step.actor;
        var expected = step == paths.get(id).getLast() ? contacts.get(id) : step.meet;
        for (int peer : expected)
            if (absent.contains(peer) && !pairs.contains(pair(id,peer))) return job(peer)+"缺席";
        for (String ref : step.after) {
            int peer = byKey.get(ref).actor;
            if (answers.containsKey(ref) || !includes(peer)) continue;
            if (absent.contains(peer)) return job(peer)+"缺席";
            if (sealed.contains(peer)) return job(peer)+"未能答复";
        }
        if (rehearsal && step.witness && !witnessed.contains(id)
                && paths.keySet().stream().allMatch(p -> p==id || absent.contains(p))) return "缺少见证人";
        return "";
    }

    @Override public Prompt prompt(int id, boolean late) {
        Prompt p = new Prompt();
        Step s = next(id);
        if (s == null) {
            p.hint(signatureHint(id));
            return p;
        }
        String wait = waiting(s);
        String prefix = code + "_" + s.id + "_";
        if (!wait.isEmpty()) {
            String blocker = blockedBy(s);
            if (started(id) && !blocker.isEmpty()) {
                p.hint(blocker+"。可等候，也可将心愿以未决收尾。提交后锁定，不转钱物。");
                p.add(prefix+"seal", "缺席备案，留存未决", () -> sealed.add(id));
                return p;
            }
            p.hint(wait);
            if (late && started(id) && !(s.poll && vote == 0))
                p.add(prefix+"seal", "留存未决，不代签", () -> sealed.add(id));
            return p;
        }
        String audience = s.report ? "行车意见可公开。" : "";
        p.hint(audience + s.prompt + (needsWitness(id) ? witnessHint() : ""));
        boolean needsCounterparty = true;
        String unavailable = "";
        for (int i=0; i<s.choices.size(); i++) {
            Option option = s.choices.get(i);
            int value = i+1;
            if (!allowed(id,option,false)) continue;
            var rule = JourneyLedger.rule(prefix+value);
            if (rule == null || rule.peer() == 0) needsCounterparty = false;
            else if (absent.contains(rule.peer()) || !includes(rule.peer())) {
                unavailable = job(rule.peer());
                continue;
            }
            p.add(prefix+value,option.label,() -> answers.put(s.id,value));
        }
        if (!unavailable.isEmpty())
            p.hint(unavailable+"缺席或未参演，相关交接暂停。可等候重连，或选择下方的收尾方式。");
        if (((late || !unavailable.isEmpty()) && needsCounterparty && started(id))
                || (p.empty() && started(id)))
            p.add(prefix+"seal", p.empty() ? "留存未决，收尾本步" : "对方未签，留存未决", () -> sealed.add(id));
        return p;
    }

    record LockedTrade(String key, JourneyLedger.Rule rule, String label, String reason) {}

    /**
     * Returns P2P money trades on this player's current step that are not yet actionable,
     * using only already-authorised status text so private answers are never disclosed.
     */
    List<LockedTrade> lockedP2pTrades(int id) {
        Step s = next(id);
        if (s == null) return List.of();
        String wait = waiting(s);
        String prefix = code + "_" + s.id + "_";
        List<LockedTrade> out = new ArrayList<>();
        for (int i = 0; i < s.choices.size(); i++) {
            Option option = s.choices.get(i);
            String key = prefix + (i + 1);
            var rule = JourneyLedger.rule(key);
            if (rule == null || !rule.isP2pTrade() || !includes(rule.peer())) continue;
            if (absent.contains(rule.peer())) {
                out.add(new LockedTrade(key, rule, option.label, job(rule.peer()) + "已缺席，相关交易暂停。"));
                continue;
            }
            if (!wait.isEmpty()) {
                out.add(new LockedTrade(key, rule, option.label, wait));
                continue;
            }
            if (!allowed(id, option, false)) {
                String reason = option.when.containsKey("witness") && !witnessed.contains(id) && allowed(id, option, true)
                        ? witnessHint()
                        : "前置条件尚未满足，请先按人物卡核对当前进度。";
                out.add(new LockedTrade(key, rule, option.label, reason));
            }
        }
        return out;
    }

    private String label(Step step) { return step.choices.get(answers.get(step.id)-1).label; }

    @Override public String outcome(int id) {
        if (sealed.contains(id)) return "留存未决，未替他人授权";
        Step end = paths.get(id).getLast();
        return answers.containsKey(end.id) ? label(end) : "";
    }

    private String voteLine() {
        if (vote == 0) return "";
        var ev = chapter.events().get(poll-1);
        return ev.title()+" · "+(vote == 1 ? ev.slow() : ev.go());
    }
    private List<String> history(int id) {
        List<String> lines = new ArrayList<>();
        for (String key : answers.keySet()) {
            Step s = byKey.get(key);
            if (s.actor != id && !s.readers.contains(id)) continue;
            Option choice = s.choices.get(answers.get(key)-1);
            String sender = s.actor == id ? "我" : choice.unsigned ? "未署名" : job(s.actor);
            lines.add(sender + " · " + choice.label);
        }
        if (witnessed.contains(id)) lines.add("已取得额外见证");
        if (vote != 0) lines.add(voteLine());
        return lines;
    }
    @Override public String status(int id) {
        List<Step> actions = paths.get(id);
        long done = actions.stream().filter(s -> answers.containsKey(s.id)).count();
        var lines = history(id);
        String recent = lines.isEmpty() ? "先选自己的行动，再与指定乘客见证。"
                : String.join("\n",lines.subList(Math.max(0,lines.size()-2),lines.size()));
        return "行动 " + done + "/" + actions.size() + "　" + code + "\n" + recent;
    }

    @Override public CompoundTag view(int id, boolean late, boolean finished) {
        CompoundTag view = PersonalTask.super.view(id,late,finished);
        view.putString("page","职业行动");
        var log = history(id);
        for (int peer : contacts.get(id)) {
            if (pairs.contains(pair(id,peer))) log.add("已会面 · " + job(peer));
        }
        view.putString("meetings",String.join("　",contacts.get(id).stream()
                .map(peer -> (pairs.contains(pair(id,peer)) ? "✓ " : "○ ") + job(peer)).toList()));
        view.putString("history",String.join("\n",log));
        Step step = next(id);
        if (step != null && !finished) {
            String audience = String.join("、",step.readers.stream().filter(this::includes).map(this::job).toList());
            view.putString("readers", step.report ? "行车建议 · 可公开" :
                    audience.isEmpty() ? "收件人缺席 · 仅自存" : "告知 · " + audience);
        }
        return view;
    }

    int poll() { return poll; }
    void resolve(int number, boolean slow) { if (number == poll && vote == 0) vote = slow ? 1 : 2; }
    boolean readyToVote() {
        // The apprentice waits for the photographer's vote-dependent decision (A02).
        // Followers of that decision must not themselves be required to reach a poll.
        return poll > 0 && paths.keySet().stream().allMatch(id -> absent.contains(id) || started(id))
                && script.stream().filter(s -> s.report && includes(s.actor) && !absent.contains(s.actor)
                        && !sealed.contains(s.actor)).allMatch(s -> answers.containsKey(s.id))
                && paths.keySet().stream().filter(id -> !absent.contains(id)).map(this::next)
                        .anyMatch(s -> s != null && s.poll);
    }
    String reports() {
        List<String> lines = new ArrayList<>();
        for (Step step : script) if (step.report && answers.containsKey(step.id))
            lines.add(job(step.actor)+" · "+label(step));
        return String.join("\n",lines);
    }

    @Override public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("vote",vote);
        tag.putIntArray("pairs",new ArrayList<>(pairs));
        tag.putIntArray("witnessed",new ArrayList<>(witnessed));
        tag.putIntArray("sealed",new ArrayList<>(sealed));
        // The key list preserves delivery order for the private history.
        tag.putString("order",String.join(",",answers.keySet()));
        answers.forEach(tag::putInt);
        return tag;
    }

    void restore(CompoundTag tag) {
        vote = tag.getInt("vote");
        for (int i : tag.getIntArray("pairs")) pairs.add(i);
        for (int i : tag.getIntArray("witnessed")) witnessed.add(i);
        for (int i : tag.getIntArray("sealed")) sealed.add(i);
        for (String key : tag.getString("order").split(",")) {
            Step s = byKey.get(key);
            int value = tag.getInt(key);
            if (s != null && includes(s.actor) && value > 0 && value <= s.choices.size()) answers.put(key,value);
        }
    }
}
