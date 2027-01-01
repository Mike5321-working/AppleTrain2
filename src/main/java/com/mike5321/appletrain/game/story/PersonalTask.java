package com.mike5321.appletrain.game.story;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;

/**
 * One server-side case, shared by its cast. Card numbers are chapter-local.
 * Rendering and executing an action use the same list of allowed transitions.
 * Only the private prompt and labels, never callbacks or the case ledger, go to the client.
 */
interface PersonalTask {
    record Choice(String key, String label, Runnable apply) {}

    final class Prompt {
        private final List<Choice> choices = new ArrayList<>();
        private String hint = "";

        void add(String key, String label, Runnable apply) {
            choices.add(new Choice(key, label, apply));
        }

        void hint(String text) { hint = text; }

        boolean empty() { return choices.isEmpty(); }

        boolean allows(String key) {
            return choices.stream().anyMatch(c -> c.key().equals(key));
        }

        boolean apply(String key) {
            for (var choice : choices) {
                if (choice.key().equals(key)) {
                    choice.apply().run();
                    return true;
                }
            }
            return false;
        }

        void write(CompoundTag view, boolean finished) {
            view.putString("next", hint);
            if (finished) return;
            view.putInt("count", choices.size());
            for (int i = 0; i < choices.size(); i++) {
                view.putString("cmd" + i, choices.get(i).key());
                view.putString("label" + i, choices.get(i).label());
            }
        }
    }

    /** Recomputed from presence after the reconnection window, never an authorisation. */
    default void absent(java.util.Set<Integer> ids) {}
    /** Operational state only. Never copy a private prompt, reply or option into a host report. */
    record Progress(boolean started, String step, boolean waitingPoll) {
        static Progress ready() { return new Progress(true,"可继续行动",false); }
        static Progress first() { return new Progress(false,"未发起",false); }
        static Progress waitFor(String text) { return new Progress(true,text,false); }
    }
    Progress progress(int card);
    boolean includes(int card);
    boolean meet(int first, int second);
    Prompt prompt(int card, boolean late);
    String outcome(int card);
    String status(int card);
    CompoundTag save();

    default boolean complete(int card) { return !outcome(card).isEmpty(); }

    default CompoundTag view(int card, boolean late, boolean finished) {
        CompoundTag view = new CompoundTag();
        view.putString("status", status(card));
        view.putString("outcome", outcome(card));
        prompt(card, late).write(view, finished);
        return view;
    }
}
