package com.mike5321.appletrain.game.story;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.function.IntFunction;

/**
 * Server-owned player-initiated commission ledger for the Baiyu Line.
 * Supports general cooperative commissions (relay, escort, proxy, shift, repair pact),
 * server-tracked fulfillment conditions, copper-coin escrow via {@link JourneyLedger},
 * and face-to-face acceptance/verification.
 *
 * <p>Pending proposals ({@link Status#PROPOSED}) are transient and expire after 60 seconds
 * or on disconnect. Active/submitted contracts with locked escrow survive server reloads.
 */
final class JourneyCommissions {
    static final long PROPOSAL_LIFETIME_TICKS = 1200L; // 60 seconds
    static final int ESCORT_TARGET_TICKS = 160;        // 8 seconds within 6 blocks
    static final double ESCORT_TARGET_DIST = 10.0;     // or 10 blocks walked together
    static final int MAX_NOTE_LEN = 48;
    static final int MAX_OPEN_PER_ROLE = 3;

    enum Kind {
        RELAY(0, "托话", "转达口信、报平安或代致歉", "代为转达口信"),
        ESCORT(1, "护送", "陪同同行并安全抵达交接", "陪同护送安全抵达"),
        PROXY(2, "代理", "代转物品、代办事项或栽种", "代为转交或代办事项"),
        SHIFT(3, "换班", "顶岗值守、守铺替班约定", "约定时段顶岗换班"),
        REPAIR(4, "抢修", "抢修与担保协作约定", "抢修与担保协作约定");

        final int id;
        final String label;
        final String desc;
        final String defaultNote;

        Kind(int id, String label, String desc, String defaultNote) {
            this.id = id;
            this.label = label;
            this.desc = desc;
            this.defaultNote = defaultNote;
        }

        static Kind byId(int id) {
            for (Kind k : values()) {
                if (k.id == id) return k;
            }
            return RELAY;
        }
    }

    enum Condition {
        VERIFY(0, "面对面验收", "受托人完成并提交后，双方五格内面对面验收放款"),
        MEET_SUBJECT(1, "会面指定人", "受托人须与指定乘客五格内会面打卡，再返回验收"),
        ESCORT_FOLLOW(2, "同行护送", "双方六格内同行满 8 秒或 10 格路程（亦可随时面对面验收）"),
        REPAIR_PACT(3, "抢修担保", "抢修者与担保人面对面验收时联动完成抢修，追回一格误点");

        final int id;
        final String label;
        final String desc;

        Condition(int id, String label, String desc) {
            this.id = id;
            this.label = label;
            this.desc = desc;
        }

        static Condition byId(int id) {
            for (Condition c : values()) {
                if (c.id == id) return c;
            }
            return VERIFY;
        }
    }

    enum Status {
        PROPOSED(0, "待接单"),
        ACTIVE(1, "履约中"),
        SUBMITTED(2, "待验收");

        final int id;
        final String label;

        Status(int id, String label) {
            this.id = id;
            this.label = label;
        }

        static Status byId(int id) {
            for (Status s : values()) {
                if (s.id == id) return s;
            }
            return PROPOSED;
        }
    }

    static final class Commission {
        final UUID id;
        final int clientId;
        final int contractorId;
        final int subjectId;
        final Kind kind;
        final Condition condition;
        final String note;
        final int reward;
        int escrow;
        Status status;
        final long createdAt;
        long expiresAt;
        boolean conditionMet;
        boolean relayedToSubject;
        int escortTicks;
        double escortDist;
        String proofNote = "";
        boolean hasLastPos;
        double lastClientX;
        double lastClientZ;

        Commission(UUID id, int clientId, int contractorId, int subjectId, Kind kind, Condition condition,
                   String note, int reward, int escrow, Status status, long createdAt, long expiresAt) {
            this.id = id;
            this.clientId = clientId;
            this.contractorId = contractorId;
            this.subjectId = subjectId;
            this.kind = kind;
            this.condition = condition;
            this.note = note;
            this.reward = reward;
            this.escrow = escrow;
            this.status = status;
            this.createdAt = createdAt;
            this.expiresAt = expiresAt;
            this.conditionMet = (condition == Condition.VERIFY || condition == Condition.REPAIR_PACT);
        }

        boolean involves(int cardId) {
            return clientId == cardId || contractorId == cardId;
        }

        String shortTitle() {
            return kind.label + "·" + (note.length() > 12 ? note.substring(0, 12) + "…" : note);
        }
    }

    private final List<Commission> open = new ArrayList<>();
    private final Map<Integer, Deque<String>> history = new HashMap<>();

    void clear() {
        open.clear();
        history.clear();
    }

    static String sanitize(String raw, String fallback) {
        if (raw == null) return fallback;
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() > MAX_NOTE_LEN ? cleaned.substring(0, MAX_NOTE_LEN) : cleaned;
    }

    List<Commission> allOpen() {
        return List.copyOf(open);
    }

    Commission findById(String token) {
        if (token == null || token.isBlank()) return null;
        for (Commission c : open) {
            if (c.id.toString().equals(token)) return c;
        }
        return null;
    }

    int escrowedBy(int clientId) {
        int total = 0;
        for (Commission c : open) {
            if (c.clientId == clientId && c.escrow > 0) {
                total += c.escrow;
            }
        }
        return total;
    }

    long countAsClient(int clientId) {
        return open.stream().filter(c -> c.clientId == clientId).count();
    }

    long countAsContractor(int contractorId) {
        return open.stream().filter(c -> c.contractorId == contractorId).count();
    }

    boolean hasProposedBetween(int clientId, int contractorId) {
        return open.stream().anyMatch(c -> c.status == Status.PROPOSED
                && c.clientId == clientId && c.contractorId == contractorId);
    }

    void add(Commission commission) {
        open.add(commission);
    }

    void remove(Commission commission) {
        open.remove(commission);
    }

    void recordHistory(int cardId, String line) {
        var deque = history.computeIfAbsent(cardId, ignored -> new ArrayDeque<>());
        deque.addFirst(line);
        while (deque.size() > 12) {
            deque.removeLast();
        }
    }

    List<Commission> expiredProposals(long now) {
        return open.stream().filter(c -> c.status == Status.PROPOSED && now >= c.expiresAt).toList();
    }

    List<Commission> proposalsInvolving(int cardId) {
        return open.stream().filter(c -> c.status == Status.PROPOSED && c.involves(cardId)).toList();
    }

    List<Commission> activeInvolving(int cardId) {
        return open.stream().filter(c -> c.status != Status.PROPOSED && c.involves(cardId)).toList();
    }

    /**
     * Advances live condition tracking for ACTIVE commissions (escort follow &amp; 3rd-party proximity).
     * Returns the list of commissions whose {@code conditionMet} flipped from false to true this tick.
     */
    List<Commission> tickProgress(long now, IntFunction<ServerPlayer> playerLookup) {
        if (now % 10 != 0) return List.of();
        List<Commission> newlyMet = new ArrayList<>();
        for (Commission c : open) {
            if (c.status != Status.ACTIVE || c.conditionMet) continue;
            if (c.condition == Condition.ESCORT_FOLLOW) {
                ServerPlayer client = playerLookup.apply(c.clientId);
                ServerPlayer contractor = playerLookup.apply(c.contractorId);
                if (client == null || contractor == null || client.level() != contractor.level()) {
                    c.hasLastPos = false;
                    continue;
                }
                if (client.distanceToSqr(contractor) <= 36.0 && contractor.hasLineOfSight(client)) {
                    c.escortTicks += 10;
                    if (c.hasLastPos) {
                        double dx = client.getX() - c.lastClientX;
                        double dz = client.getZ() - c.lastClientZ;
                        double step = Math.hypot(dx, dz);
                        if (step <= 8.0) {
                            c.escortDist += step;
                        }
                    }
                    c.lastClientX = client.getX();
                    c.lastClientZ = client.getZ();
                    c.hasLastPos = true;
                    if (c.escortTicks >= ESCORT_TARGET_TICKS || c.escortDist >= ESCORT_TARGET_DIST) {
                        c.conditionMet = true;
                        newlyMet.add(c);
                    }
                } else {
                    c.hasLastPos = false;
                }
            } else if (c.condition == Condition.MEET_SUBJECT && c.subjectId > 0) {
                ServerPlayer contractor = playerLookup.apply(c.contractorId);
                ServerPlayer subject = playerLookup.apply(c.subjectId);
                if (contractor != null && subject != null && contractor.level() == subject.level()
                        && contractor.distanceToSqr(subject) <= 25.0
                        && contractor.hasLineOfSight(subject) && subject.hasLineOfSight(contractor)) {
                    c.conditionMet = true;
                    newlyMet.add(c);
                }
            }
        }
        return newlyMet;
    }

    /**
     * Projects only commissions owned by or assigned to {@code viewerId} into the player's private view.
     * Never exposes third-party commissions to uninvolved players.
     */
    CompoundTag project(int viewerId, IntFunction<String> displayName, IntFunction<String> uuidLookup,
                        Set<Integer> absentCards) {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (Commission c : open) {
            if (!c.involves(viewerId)) continue;
            CompoundTag row = new CompoundTag();
            row.putString("id", c.id.toString());
            row.putInt("clientId", c.clientId);
            row.putInt("contractorId", c.contractorId);
            row.putString("clientName", displayName.apply(c.clientId));
            row.putString("contractorName", displayName.apply(c.contractorId));
            String clientUuid = uuidLookup.apply(c.clientId);
            String contractorUuid = uuidLookup.apply(c.contractorId);
            if (clientUuid != null) row.putString("clientUuid", clientUuid);
            if (contractorUuid != null) row.putString("contractorUuid", contractorUuid);
            row.putBoolean("asClient", c.clientId == viewerId);
            row.putInt("kind", c.kind.id);
            row.putString("kindLabel", c.kind.label);
            row.putInt("condition", c.condition.id);
            row.putString("conditionLabel", c.condition.label);
            row.putString("conditionDesc", c.condition.desc);
            row.putInt("subjectId", c.subjectId);
            if (c.subjectId > 0) {
                row.putString("subjectName", displayName.apply(c.subjectId));
                String subjectUuid = uuidLookup.apply(c.subjectId);
                if (subjectUuid != null) row.putString("subjectUuid", subjectUuid);
            }
            row.putString("note", c.note);
            if (!c.proofNote.isEmpty()) row.putString("proofNote", c.proofNote);
            row.putInt("reward", c.reward);
            row.putInt("escrow", c.escrow);
            row.putInt("status", c.status.id);
            row.putString("statusLabel", c.status.label);
            row.putLong("expires", c.expiresAt);
            row.putBoolean("conditionMet", c.conditionMet);
            row.putBoolean("relayedToSubject", c.relayedToSubject);
            if (c.condition == Condition.ESCORT_FOLLOW) {
                row.putInt("escortTicks", c.escortTicks);
                row.putInt("escortTargetTicks", ESCORT_TARGET_TICKS);
                row.putInt("escortDist", (int) Math.floor(c.escortDist));
                row.putInt("escortTargetDist", (int) ESCORT_TARGET_DIST);
            }
            row.putBoolean("contractorAbsent", absentCards.contains(c.contractorId));
            row.putBoolean("clientAbsent", absentCards.contains(c.clientId));
            list.add(row);
        }
        root.put("items", list);
        root.putInt("escrowed", escrowedBy(viewerId));
        var hist = history.get(viewerId);
        if (hist != null && !hist.isEmpty()) {
            root.putString("history", String.join("\n", hist));
        }
        return root;
    }

    /** Persists only accepted/submitted commissions (never transient PROPOSED offers) and player logs. */
    CompoundTag save() {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (Commission c : open) {
            if (c.status == Status.PROPOSED) continue;
            CompoundTag row = new CompoundTag();
            row.putUUID("id", c.id);
            row.putInt("clientId", c.clientId);
            row.putInt("contractorId", c.contractorId);
            row.putInt("subjectId", c.subjectId);
            row.putInt("kind", c.kind.id);
            row.putInt("condition", c.condition.id);
            row.putString("note", c.note);
            row.putString("proofNote", c.proofNote);
            row.putInt("reward", c.reward);
            row.putInt("escrow", c.escrow);
            row.putInt("status", c.status.id);
            row.putLong("createdAt", c.createdAt);
            row.putBoolean("conditionMet", c.conditionMet);
            row.putBoolean("relayedToSubject", c.relayedToSubject);
            row.putInt("escortTicks", c.escortTicks);
            row.putDouble("escortDist", c.escortDist);
            list.add(row);
        }
        root.put("open", list);
        CompoundTag histTag = new CompoundTag();
        history.forEach((id, lines) -> {
            if (!lines.isEmpty()) {
                histTag.putString(Integer.toString(id), String.join("\n", lines));
            }
        });
        root.put("history", histTag);
        return root;
    }

    void restore(CompoundTag root) {
        clear();
        if (root == null || root.isEmpty()) return;
        for (Tag item : root.getList("open", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) item;
            if (!row.hasUUID("id")) continue;
            Status status = Status.byId(row.getInt("status"));
            if (status == Status.PROPOSED) continue;
            Kind kind = Kind.byId(row.getInt("kind"));
            Condition cond = Condition.byId(row.getInt("condition"));
            Commission c = new Commission(
                    row.getUUID("id"),
                    row.getInt("clientId"),
                    row.getInt("contractorId"),
                    row.getInt("subjectId"),
                    kind,
                    cond,
                    sanitize(row.getString("note"), kind.defaultNote),
                    Math.max(0, row.getInt("reward")),
                    Math.max(0, row.getInt("escrow")),
                    status,
                    row.getLong("createdAt"),
                    0L
            );
            c.proofNote = sanitize(row.getString("proofNote"), "");
            c.conditionMet = row.getBoolean("conditionMet");
            c.relayedToSubject = row.getBoolean("relayedToSubject");
            c.escortTicks = Math.max(0, row.getInt("escortTicks"));
            c.escortDist = Math.max(0.0, row.getDouble("escortDist"));
            open.add(c);
        }
        CompoundTag histTag = root.getCompound("history");
        for (int i = 1; i <= 40; i++) {
            String key = Integer.toString(i);
            if (!histTag.contains(key)) continue;
            String raw = histTag.getString(key);
            if (raw.isEmpty()) continue;
            Deque<String> deque = new ArrayDeque<>();
            Collections.addAll(deque, raw.split("\n"));
            history.put(i, deque);
        }
    }
}
