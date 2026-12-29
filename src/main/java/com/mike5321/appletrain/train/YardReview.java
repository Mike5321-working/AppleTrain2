package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.Objects;

/** Survey the prospective pool using the same chunk and clearance budgets as the editor. No trial writes. */
final class YardReview {
    private final YardBook book;
    private final CommandSourceStack source;
    private final String actor, id, map;
    private final int slot, revision;
    private final boolean rollback;
    private final TrainData scope = new TrainData();
    private final TrainPlan candidate;
    private final Assembly assembly;

    YardReview(YardBook book, CommandSourceStack source, String actor, String id,
               String map, int slot, int revision, boolean rollback) {
        this.book = book;
        this.source = source;
        this.actor = actor;
        this.id = id;
        this.map = map;
        this.slot = slot;
        this.revision = revision;
        this.rollback = rollback;
        candidate = book.propose(actor, id, map, slot, revision, rollback);
        var data = book.data;
        for (var position : candidate.slots()) {
            for (String car : position.candidates()) {
                var edition = book.editions.get(car);
                if (edition == null) scope.templates.put(car, data.template(car, true));
                else {
                    scope.templates.put(car, edition.snapshot.template);
                    scope.prototypes.put(car, edition.snapshot);
                }
            }
        }
        var route = candidate.route().isEmpty() ? null : data.route(candidate.route());
        if (route != null) {
            scope.routes.put(route.name(), route);
            for (var layer : route.references()) scope.templates.put(layer, data.template(layer, false));
        }
        var world = source.getServer().overworld();
        assembly = new Assembly(world, data.service.source(world), scope, candidate, Journey.Mode.PREVIEW,
                42, route, Map.of(slot, id));
        assembly.surveyAround(data.active);
    }

    void tick() {
        boolean waiting = false;
        try {
            if (source.getEntity() instanceof ServerPlayer p && (p.hasDisconnected() || !Workshop.allowed(p))) {
                throw new IllegalStateException("审核人已离线或失去权限");
            }
            if (!assembly.prepare(message -> {
                if (message.startsWith(map + " v")) source.sendSuccess(() -> Component.literal(message), false);
            })) {
                waiting = true;
                return;
            }
            for (var entry : scope.templates.entrySet()) {
                if (!entry.getKey().equals(id) && !entry.getValue().equals(book.data.templates.get(entry.getKey()))) {
                    throw new IllegalStateException("审核期间模板有变更 " + entry.getKey());
                }
            }
            if (!Objects.equals(scope.routes.get(candidate.route()), book.data.routes.get(candidate.route()))) {
                throw new IllegalStateException("审核期间线路有变更");
            }
            var p = book.approve(actor, id, map, slot, revision, rollback, assembly.versions());
            source.sendSuccess(() -> Component.literal(p.name() + " v" + p.revision() + " #" + slot + " "
                    + p.slots().get(slot - 1).candidates() + " · 在途版本不变"), false);
        } catch (RuntimeException ex) {
            if (!(ex instanceof IllegalStateException || ex instanceof IllegalArgumentException)) {
                AppleTrainMod.LOGGER.error("Player car review", ex);
            }
            source.sendFailure(Component.literal("未发布 · " + TrainControl.message(ex)));
        } finally {
            if (!waiting) {
                assembly.close();
                book.pending = null;
            }
        }
    }
}
