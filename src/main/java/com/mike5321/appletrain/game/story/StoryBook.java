package com.mike5321.appletrain.game.story;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Immutable narrative data. Player assignments are kept separately on the server. */
public record StoryBook(Map<String,String> actions, List<Chapter> chapters) {
    public record Card(int id, int room, int scene, String name, String job, String goal, String action,
                       int target, String task, String opening, int friend, String memory, int event, boolean delay) {}
    public record Incident(String title, String question, String slow, String go, String slowEnd, String goEnd, int speed) {}
    public record Chapter(String code, String title, String date, String trip, String route, String intro,
                          List<String> scenes, List<Card> cards, List<Incident> events) {
        public Card card(int id) { return cards.get(id - 1); }

        // Keep each case intact. 35/38/39 seats require dropping optional witnesses (no inbound first contact).
        public List<Card> deal(int count, Random rng) {
            if (count < 6 || count > 40) throw new IllegalArgumentException("Expected 6–40 players");
            if (count == 35 || count >= 38) {
                List<Card> result = new ArrayList<>(count == 35 ? deal(36, rng) : cards);
                // Trim only four-seat cases. In A, #3 has no spare witness and #1
                // needs every actor, so allow #11 to provide the second spare seat.
                for (int scene : new int[]{1, 2, 3, 11}) {
                    if (result.size() == count) break;
                    if (scene == 1 && code.equals("A")) continue;
                    result.stream().filter(c -> c.scene == scene && cards.stream().noneMatch(a -> a.target == c.id))
                            .findFirst().ifPresent(result::remove);
                }
                if (result.size() != count) throw new IllegalStateException("Missing optional witnesses");
                return result;
            }
            // The three four-person private cases and the four-person middle train case each add one seat.
            final int fourSeatCases = 0b0100_0000_0111;
            int best = Integer.MAX_VALUE;
            List<Integer> masks = new ArrayList<>();
            for (int m = 1; m < (1 << 12); m++) {
                int groups = Integer.bitCount(m);
                if (3 * groups + Integer.bitCount(m & fourSeatCases) != count) continue;
                int penalty = Math.abs(4 * Integer.bitCount(m >> 9) - groups);
                if (penalty < best) {
                    best = penalty;
                    masks.clear();
                }
                if (penalty == best) masks.add(m);
            }
            int mask = masks.get(rng.nextInt(masks.size()));
            return cards.stream().filter(c -> (mask & (1 << (c.scene - 1))) != 0).toList();
        }

        /** Deals 1-40 cards for solo/low-player test rounds. Uses normal deal for 6+, or scene 2 (+ scene 3) for 1-5. */
        public List<Card> dealPractice(int count, Random rng) {
            if (count < 1 || count > 40) throw new IllegalArgumentException("Expected 1–40 players");
            if (count >= 6) return deal(count, rng);
            List<Card> result = new ArrayList<>();
            cards.stream().filter(c -> c.scene == 2).forEach(result::add);
            if (count > result.size()) {
                cards.stream().filter(c -> c.scene == 3).limit(count - result.size()).forEach(result::add);
            }
            return List.copyOf(result.subList(0, count));
        }
    }
    public record Rehearsal(int chapter, int scene) {
        public List<Card> cast() {
            return BOOK.chapters.get(chapter).cards.stream().filter(c -> c.scene == scene).toList();
        }
        public String code() { return BOOK.chapters.get(chapter).code + (scene < 10 ? "0" : "") + scene; }
        public static Rehearsal parse(String code) {
            String normalized = code.toUpperCase(Locale.ROOT);
            if (!normalized.matches("[ABC](0[1-9]|1[0-2])")) return null;
            return new Rehearsal(normalized.charAt(0) - 'A', Integer.parseInt(normalized.substring(1)));
        }
    }

    public static final StoryBook BOOK = load();

    private static StoryBook load() {
        try (var stream = StoryBook.class.getResourceAsStream("/data/appletrain/story/baiyu.json");
             var reader = new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8)) {
            var book = new Gson().fromJson(reader, StoryBook.class);
            if (book.chapters.size() != 3) throw new IllegalStateException("Missing chapters");
            for (Chapter ch : book.chapters) {
                if (ch.cards.size()!=40 || ch.events.size()!=3 || ch.scenes.size()!=12)
                    throw new IllegalStateException(ch.code);
                for (int i = 1; i <= 40; i++) {
                    Card c = ch.card(i);
                    if (c.id != i || c.target == i || ch.card(c.target).scene != c.scene
                            || ch.card(c.friend).friend != i || ch.card(c.friend).scene == c.scene
                            || !book.actions.containsKey(c.action) || c.event < 1 || c.event > 3)
                        throw new IllegalStateException("Invalid card: " + ch.code + i);
                }
            }
            return book;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load Baiyu stories", e);
        }
    }
}
