package com.mike5321.appletrain.journey;

import com.mike5321.appletrain.journey.PersonalCard.Goal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Server-owned facts for one trip. The bag and the final verdict read the same projection. */
public final class DoctorRound {
    public enum Story { FAMILY, DEBT }
    public enum Outcome { OPEN, ARRIVED, TIMEOUT, ABORTED }
    public enum Action { GREET, CONSULT, REVIEW, RECOGNIZE, WATCH }
    public enum Reply { NONE, REQUEST, DONE, WAIT, TAKEN, FRONT }
    private record Request(UUID target, Action action, long expires) {}
    public static final int CONFIRM_SECONDS = 15;
    public static final int REVIEW_SECONDS = 10;
    public static final int KNIFE_SAVE_PERCENT = 25;

    private static final class Passenger {
        final String name;
        boolean met;
        boolean halfway;
        boolean dead;
        Passenger(String name) { this.name = name; }
    }

    private final Map<UUID, Passenger> roster = new LinkedHashMap<>();
    private final Map<UUID, Request> requests = new HashMap<>();
    private UUID doctor;
    // Always a real second participant. Sister OR owner of a single virtual watch.
    private UUID counterpart;
    private Story story;
    private Outcome outcome = Outcome.OPEN;
    private @Nullable UUID patient;
    private long reviewAt;
    private boolean recognized;
    private boolean protectedOnce;
    private boolean rescued;
    private boolean reviewed;
    private boolean watchTaken;

    public void clear() {
        roster.clear();
        requests.clear();
        doctor = counterpart = patient = null;
        story = null;
        outcome = Outcome.OPEN;
        reviewAt = 0;
        recognized = protectedOnce = rescued = reviewed = watchTaken = false;
    }

    public void deal(Map<UUID, String> people, Random random) {
        if (people.size() < 2) throw new IllegalArgumentException("需要两名不同的旅客");
        clear();
        people.forEach((id, name) -> roster.put(id, new Passenger(name)));
        var ids = new ArrayList<>(people.keySet());
        Collections.shuffle(ids, random);
        doctor = ids.getFirst();
        counterpart = ids.get(1);
        story = random.nextBoolean() ? Story.FAMILY : Story.DEBT;
    }

    public UUID doctor() { return doctor; }
    public UUID counterpart() { return counterpart; }
    public Story story() { return story; }
    public Outcome outcome() { return outcome; }
    public Set<UUID> people() { return Collections.unmodifiableSet(roster.keySet()); }
    private String name(UUID id) { return roster.get(id).name; }
    private boolean alive(UUID id) { return roster.containsKey(id) && !roster.get(id).dead; }
    private boolean doctorPair(UUID a, UUID b, UUID other) {
        return a.equals(doctor) && b.equals(other) || b.equals(doctor) && a.equals(other);
    }

    public void disconnect(UUID id) {
        requests.remove(id);
        requests.values().removeIf(request -> request.target.equals(id));
    }

    public void eliminate(UUID id) {
        if (outcome != Outcome.OPEN || !alive(id)) return;
        roster.get(id).dead = true;
        disconnect(id);
    }

    public void halfway(UUID id) {
        if (outcome == Outcome.OPEN && alive(id)) roster.get(id).halfway = true;
    }

    public void finish(Outcome result) {
        if (outcome != Outcome.OPEN) return;
        outcome = result;
        requests.clear();
    }

    /** Only called at a completed rescue. An attack staged by the doctor cannot earn credit. */
    public boolean rescue(UUID actor, UUID victim, @Nullable UUID attacker) {
        if (outcome != Outcome.OPEN || !alive(actor) || !alive(victim) || !actor.equals(doctor)
                || actor.equals(victim) || actor.equals(attacker) || rescued) return false;
        rescued = true;
        return true;
    }

    public boolean preventKnife(UUID victim, @Nullable UUID attacker, int roll) {
        if (outcome != Outcome.OPEN || !alive(victim)) return false;
        if (victim.equals(doctor)) return roll < KNIFE_SAVE_PERCENT;
        if (!victim.equals(patient) || protectedOnce || doctor.equals(attacker)) return false;
        protectedOnce = true;
        return true;
    }

    /** Shift actions never double as a consultation, even for a sister who is also the patient. */
    public @Nullable Action action(UUID actor, UUID target, boolean shift) {
        if (outcome != Outcome.OPEN || !alive(actor) || !alive(target) || actor.equals(target)) return null;
        if (shift) {
            if (story == Story.FAMILY && doctorPair(actor, target, counterpart) && !recognized) return Action.RECOGNIZE;
            if (story == Story.DEBT && actor.equals(doctor) && target.equals(counterpart)
                    && !watchTaken && !reviewed) return Action.WATCH;
            return null;
        }
        if (actor.equals(doctor) || target.equals(doctor)) {
            if (patient == null || !alive(patient) && !protectedOnce) return Action.CONSULT;
            if (story == Story.DEBT && doctorPair(actor, target, patient) && !reviewed && !watchTaken) {
                return Action.REVIEW;
            }
        }
        return roster.get(actor).met && roster.get(target).met ? null : Action.GREET;
    }

    public Reply interact(UUID actor, UUID target, boolean shift, boolean behind, long now) {
        Action action = action(actor, target, shift);
        if (action == null) return Reply.NONE;
        if (action == Action.WATCH) {
            if (!behind) return Reply.FRONT;
            watchTaken = true;
            return Reply.TAKEN;
        }
        if (action == Action.REVIEW && now < reviewAt) return Reply.WAIT;
        Request other = requests.get(target);
        if (other == null || !other.target.equals(actor) || other.action != action || now > other.expires) {
            requests.put(actor, new Request(target, action, now + CONFIRM_SECONDS * 20L));
            return Reply.REQUEST;
        }
        disconnect(actor);
        disconnect(target);
        switch (action) {
            case RECOGNIZE -> recognized = true;
            case CONSULT -> {
                patient = doctor.equals(actor) ? target : actor;
                reviewAt = now + REVIEW_SECONDS * 20L;
            }
            case REVIEW -> reviewed = true;
            default -> { }
        }
        if (action != Action.RECOGNIZE) {
            roster.get(actor).met = true;
            roster.get(target).met = true;
        }
        return Reply.DONE;
    }

    public @Nullable PersonalCard card(UUID id) {
        Passenger self = roster.get(id);
        if (self == null) return null;
        boolean arrived = outcome == Outcome.ARRIVED;
        boolean isDoctor = id.equals(doctor);
        boolean sibling = story == Story.FAMILY && (isDoctor || id.equals(counterpart));
        String title = isDoctor ? (sibling ? "医生 · 寻亲" : "医生 · 负债") : sibling ? "旅客 · 医生的妹妹" : "旅客";
        String note = "与旅客互相空手右键。";
        List<Goal> goals = new ArrayList<>();
        if (isDoctor) {
            note = "刀伤时有" + KNIFE_SAVE_PERCENT + "%概率不倒地。\n";
            note += patient == null || !alive(patient) && !protectedOnce
                    ? "互相空手右键，给一人戴止血带。" : "止血带 · " + name(patient) + (protectedOnce ? "（已用）" : "（防一次刀伤）");
            goals.add(new Goal("接诊一人或按 F 成功救起伤员", patient != null || rescued, 20));
            goals.add(new Goal("止血带生效、病人活到站或救援成功", protectedOnce || rescued || arrived && alive(patient), 20));
            if (story == Story.DEBT) {
                goals.add(new Goal("用初诊或救援诊金抵债", patient != null || rescued, 20));
                String last = reviewed ? "复诊结清余债" : watchTaken ? "已用怀表抵债"
                        : "接诊 " + REVIEW_SECONDS + " 秒后互相右键复诊\n或从 " + name(counterpart) + " 背后潜行空手右键取表";
                goals.add(new Goal(last, reviewed || watchTaken, 40));
            }
        } else {
            if (id.equals(patient)) note = protectedOnce ? "止血带已替你挡下刀伤。" : "佩戴止血带，可挡一次刀伤。";
            if (story == Story.DEBT && id.equals(counterpart)) note += watchTaken ? "你的怀表不见了。" : "你带着一枚怀表。";
            goals.add(new Goal("与一名旅客互相空手右键致意", self.met, sibling ? 20 : 40));
            goals.add(new Goal("过半程后身在车内", self.halfway, sibling ? 20 : 30));
            if (!sibling) goals.add(new Goal("活着到达终点", arrived && !self.dead, 30));
        }
        if (sibling) {
            UUID relative = isDoctor ? counterpart : doctor;
            String who = (isDoctor ? "妹妹 " : "医生哥哥 ") + name(relative);
            goals.add(new Goal("与" + who + " 相认\n面对面潜行，空手互相右键", recognized, 30));
            goals.add(new Goal("相认后亲人存活" + (alive(relative) ? "（死亡扣回）" : "（已故）"),
                    recognized && alive(relative), 30));
        }
        return new PersonalCard(isDoctor, title, note, goals, !self.dead, arrived);
    }

    /** Disk only. A reconnect never replays an unfinished request. */
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (doctor == null) return tag;
        tag.putUUID("Doctor", doctor);
        tag.putUUID("Counterpart", counterpart);
        tag.putString("Story", story.name());
        tag.putString("Outcome", outcome.name());
        if (patient != null) tag.putUUID("Patient", patient);
        tag.putLong("ReviewAt", reviewAt);
        tag.putBoolean("Recognized", recognized);
        tag.putBoolean("Protected", protectedOnce);
        tag.putBoolean("Rescued", rescued);
        tag.putBoolean("Reviewed", reviewed);
        tag.putBoolean("Watch", watchTaken);
        ListTag list = new ListTag();
        roster.forEach((id, p) -> {
            var person = new CompoundTag();
            person.putUUID("Id", id);
            person.putString("Name", p.name);
            person.putBoolean("Met", p.met);
            person.putBoolean("Halfway", p.halfway);
            person.putBoolean("Dead", p.dead);
            list.add(person);
        });
        tag.put("People", list);
        return tag;
    }

    public void load(CompoundTag tag) {
        clear();
        if (!tag.hasUUID("Doctor")) return;
        doctor = tag.getUUID("Doctor");
        counterpart = tag.getUUID("Counterpart");
        story = Story.valueOf(tag.getString("Story"));
        outcome = Outcome.valueOf(tag.getString("Outcome"));
        if (tag.hasUUID("Patient")) patient = tag.getUUID("Patient");
        reviewAt = tag.getLong("ReviewAt");
        recognized = tag.getBoolean("Recognized");
        protectedOnce = tag.getBoolean("Protected");
        rescued = tag.getBoolean("Rescued");
        reviewed = tag.getBoolean("Reviewed");
        watchTaken = tag.getBoolean("Watch");
        for (Tag entry : tag.getList("People", Tag.TAG_COMPOUND)) {
            var data = (CompoundTag) entry;
            var person = new Passenger(data.getString("Name"));
            person.met = data.getBoolean("Met");
            person.halfway = data.getBoolean("Halfway");
            person.dead = data.getBoolean("Dead");
            roster.put(data.getUUID("Id"), person);
        }
    }
}
