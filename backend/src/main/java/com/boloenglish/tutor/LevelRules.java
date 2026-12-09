package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * When a learner is ready for the next level. Pure rules over the graded turns of a session: no model call, no
 * database. A session that shows the learner clearly above what their level expects is "strong"; enough strong
 * sessions in a row move them up.
 */
public final class LevelRules {
    /** The levels a learner climbs one by one. Above the last one come the Proficient tracks, which are a choice. */
    static final List<String> LADDER = List.of("A1", "A2", "B1", "B2", "C1");

    private LevelRules() {}

    /**
     * @param sessions strong sessions in a row needed to move up
     * @param minTurns graded turns a session needs to be judged at all
     * @param minWords words the learner must have said for the same
     * @param core     the least mean of grammar, vocabulary and coherence of a strong session
     * @param floor    the least each of those three may be
     * @param delivery the least fluency and pronunciation may be, when they were measured
     */
    public record Thresholds(int sessions, int minTurns, int minWords, double core, double floor, double delivery) {
        public static Thresholds of(JsonNode node) {
            return new Thresholds(node.path("sessions").asInt(3), node.path("minTurns").asInt(4), node.path("minWords").asInt(60),
                    node.path("core").asDouble(8), node.path("floor").asDouble(7), node.path("delivery").asDouble(6));
        }
    }

    /**
     * One session measured against the thresholds. An average is null when nothing was graded for it.
     *
     * @param counted there was enough speaking to judge the session
     * @param strong  the session counts towards moving up
     * @param reasons why, in words for the learner
     */
    public record Assessment(int turns, int words, Double grammar, Double vocabulary, Double coherence, Double pronunciation,
                             Double fluency, Double core, boolean counted, boolean strong, List<String> reasons) {}

    public enum Outcome {
        /** practised at a level that is not the learner's current one */
        OTHER_LEVEL,
        /** on a Proficient track: there is nothing above */
        TOP,
        /** too little speaking; the streak is left as it was */
        NOT_COUNTED,
        /** judged, and not strong: the streak starts again */
        HOLD,
        /** strong, more strong sessions needed */
        PROGRESS,
        /** moved up one level */
        PROMOTED,
        /** enough strong sessions at the top of the ladder: the learner picks a Proficient track */
        TRACK_READY;

        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The level one step up, or null at the top of the ladder and on a Proficient track. */
    public static String next(String level) {
        int i = LADDER.indexOf(level);
        return i < 0 || i == LADDER.size() - 1 ? null : LADDER.get(i + 1);
    }

    public static boolean onLadder(String level) {
        return LADDER.contains(level);
    }

    /** @param turns the stored records of the learner's turns (text, grades) */
    public static Assessment assess(Iterable<? extends JsonNode> turns, Thresholds t) {
        int count = 0, words = 0;
        for (JsonNode turn : turns) {
            count++;
            String text = turn.path("text").asText("").trim();
            if (!text.isEmpty()) words += text.split("\\s+").length;
        }
        Double grammar = average(turns, "grammar"), vocabulary = average(turns, "vocabulary"), coherence = average(turns, "coherence");
        Double pronunciation = average(turns, "pronunciation"), fluency = average(turns, "fluency");
        boolean graded = grammar != null && vocabulary != null && coherence != null;
        // one decimal, as the learner sees it, so a shown 8.0 never fails a threshold of 8
        Double core = graded ? round((grammar + vocabulary + coherence) / 3) : null;

        List<String> reasons = new ArrayList<>();
        if (count < t.minTurns() || words < t.minWords() || !graded) {
            reasons.add("Too little speaking to judge this session: " + count + (count == 1 ? " answer" : " answers") + " and " + words
                    + " words (at least " + t.minTurns() + " answers and " + t.minWords() + " words are needed).");
            return new Assessment(count, words, grammar, vocabulary, coherence, pronunciation, fluency, core, false, false, reasons);
        }
        if (core < t.core())
            reasons.add("Grammar, vocabulary and coherence together averaged " + show(core) + "/10 – " + show(t.core()) + " or more is needed.");
        below(reasons, "Grammar", grammar, t.floor());
        below(reasons, "Vocabulary", vocabulary, t.floor());
        below(reasons, "Coherence", coherence, t.floor());
        below(reasons, "Fluency", fluency, t.delivery());
        below(reasons, "Pronunciation", pronunciation, t.delivery());
        boolean strong = reasons.isEmpty();
        if (strong) reasons.add("Grammar, vocabulary and coherence averaged " + show(core) + "/10 – clearly above what this level expects.");
        return new Assessment(count, words, grammar, vocabulary, coherence, pronunciation, fluency, core, true, strong, reasons);
    }

    /**
     * @param sessionLevel the level the session was practised at
     * @param userLevel    the learner's current level
     * @param streak       strong sessions in a row, this one included
     */
    public static Outcome outcome(String sessionLevel, String userLevel, Assessment a, int streak, Thresholds t) {
        if (!sessionLevel.equals(userLevel)) return Outcome.OTHER_LEVEL;
        if (!onLadder(userLevel)) return Outcome.TOP;
        if (!a.counted()) return Outcome.NOT_COUNTED;
        if (!a.strong()) return Outcome.HOLD;
        if (streak < t.sessions()) return Outcome.PROGRESS;
        return next(userLevel) == null ? Outcome.TRACK_READY : Outcome.PROMOTED;
    }

    private static void below(List<String> reasons, String label, Double value, double least) {
        if (value != null && value < least) reasons.add(label + " averaged " + show(value) + "/10 – " + show(least) + " or more is needed.");
    }

    private static Double average(Iterable<? extends JsonNode> turns, String grade) {
        double sum = 0;
        int n = 0;
        for (JsonNode turn : turns) {
            JsonNode v = turn.path("grades").path(grade);
            if (v.isNumber()) {
                sum += v.asDouble();
                n++;
            }
        }
        return n == 0 ? null : round(sum / n);
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    /** 8 → "8", 6.4 → "6.4" */
    static String show(double value) {
        double rounded = round(value);
        return rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
    }
}
