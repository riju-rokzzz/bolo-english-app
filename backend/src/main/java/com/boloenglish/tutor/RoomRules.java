package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The fixed rules of debates and group discussions. Pure functions: no database, no model. */
public final class RoomRules {
    public static final int MAX_BEAT = 3;
    public static final int MAX_UTTERANCE_CHARS = 400;
    public static final int LEARNER_SPEECHES = 4;

    private RoomRules() {}

    /** One AI voice in a room and the part it plays (opponent, dominator, quiet, contrarian). */
    public record Participant(String id, String role) {}

    /** One spoken line of a beat. */
    public record Utterance(String speaker, String text) {}

    /** What the opponent does at a point of the debate. */
    public enum DebateStep { OPEN_INVITE, OPENING_SPEECH, OPENING_AND_REBUT, REBUTTAL, CLOSING, SIGN_OFF }

    /** What one model call of a group discussion has to produce. */
    public enum GdForm { MODERATOR_OPEN, BEAT_AFTER_LEARNER, BEAT_SILENT, BEAT_INVITE, SUMMARY_REQUEST, MODERATOR_CLOSE }

    /** Which lines of the previous beat to drop, and which one was cut off part-way (0 when none). */
    public record HeardPlan(List<Integer> delete, int cutSeq) {}

    // ---- group discussion ----

    /**
     * The three participants of a discussion: the tutors that follow the moderator in catalog order, wrapping
     * round, with the roles handed out in the given order.
     */
    public static List<Participant> pickParticipants(JsonNode tutors, String moderatorId, List<String> roles) {
        List<String> ids = new ArrayList<>();
        for (JsonNode t : tutors) ids.add(t.path("id").asText());
        int start = Math.max(0, ids.indexOf(moderatorId));
        List<Participant> out = new ArrayList<>();
        for (int i = 1; i < ids.size() && out.size() < roles.size(); i++)
            out.add(new Participant(ids.get((start + i) % ids.size()), roles.get(out.size())));
        return out;
    }

    /** Whether it is time for the moderator to ask for the summary. */
    public static boolean gdShouldSummarise(RoomState state, Instant now, int maxBeats) {
        return !now.isBefore(state.endsAt()) || state.beats() >= maxBeats;
    }

    /**
     * The usable lines of a beat as the model returned it: known speakers only, no empty lines, lines that are too
     * long cut at a sentence end, two lines in a row by one speaker joined, and at most {@code max} lines.
     * May come back empty; the caller then falls back to {@link #fallbackLine}.
     */
    public static List<Utterance> sanitizeBeat(JsonNode utterances, Set<String> allowedSpeakers, int max) {
        List<Utterance> out = new ArrayList<>();
        if (utterances == null || !utterances.isArray()) return out;
        for (JsonNode u : utterances) {
            String speaker = u.path("speaker").asText("").trim().toLowerCase();
            String text = u.path("text").asText("").replaceAll("\\s+", " ").trim();
            if (!allowedSpeakers.contains(speaker) || text.isEmpty()) continue;
            if (!out.isEmpty() && out.get(out.size() - 1).speaker().equals(speaker)) {
                Utterance last = out.remove(out.size() - 1);
                out.add(new Utterance(speaker, clip(last.text() + " " + text)));
            } else if (out.size() < max) {
                out.add(new Utterance(speaker, clip(text)));
            } else break;
        }
        return out;
    }

    /** At most {@link #MAX_UTTERANCE_CHARS} characters, ending on a sentence when there is one to end on. */
    static String clip(String text) {
        if (text.length() <= MAX_UTTERANCE_CHARS) return text;
        String cut = text.substring(0, MAX_UTTERANCE_CHARS);
        int end = Math.max(cut.lastIndexOf(". "), Math.max(cut.lastIndexOf("? "), cut.lastIndexOf("! ")));
        if (end >= MAX_UTTERANCE_CHARS / 2) return cut.substring(0, end + 1);
        int space = cut.lastIndexOf(' ');
        return (space > 0 ? cut.substring(0, space) : cut) + "…";
    }

    /** What a participant says when the model gave nothing usable: it hands the floor to the learner. */
    public static Utterance fallbackLine(String speaker, String learnerName) {
        return new Utterance(speaker, "What do you think, " + learnerName + "?");
    }

    /** The participant who has said the least so far (the first one when nobody has spoken). */
    public static String quietest(List<Participant> participants, List<SessionMessage> messages) {
        Map<String, Integer> words = new LinkedHashMap<>();
        for (Participant p : participants) words.put(p.id(), 0);
        for (SessionMessage m : messages)
            if (m.getSpeaker() != null && words.containsKey(m.getSpeaker())) words.merge(m.getSpeaker(), countWords(m.getContent()), Integer::sum);
        String best = null;
        for (Map.Entry<String, Integer> e : words.entrySet()) if (best == null || e.getValue() < words.get(best)) best = e.getKey();
        return best;
    }

    // ---- debate ----

    /** How the opponent opens: the side arguing for the motion speaks first. */
    public static DebateStep startDebateStep(String learnerSide) {
        return "for".equals(learnerSide) ? DebateStep.OPEN_INVITE : DebateStep.OPENING_SPEECH;
    }

    /**
     * What the opponent does after the learner's speech number {@code round} (0 opening, 1-2 rebuttals, 3 closing).
     * The learner always has the last word.
     */
    public static DebateStep nextDebateStep(String learnerSide, int round) {
        if (round <= 0) return "for".equals(learnerSide) ? DebateStep.OPENING_AND_REBUT : DebateStep.REBUTTAL;
        if (round == 1) return DebateStep.REBUTTAL;
        if (round == 2) return DebateStep.CLOSING;
        return DebateStep.SIGN_OFF;
    }

    /** The name of the learner's speech number {@code round}: opening, rebuttal, closing, or done after the last. */
    public static String debatePhase(int round) {
        if (round <= 0) return "opening";
        if (round <= 2) return "rebuttal";
        return round == 3 ? "closing" : RoomState.DONE;
    }

    // ---- both ----

    /**
     * The learner started speaking while a beat was still playing.
     *
     * @param lastBeat the message numbers of that beat, in order
     * @param heard    how many of its lines had started playing; null or out of range means all of them
     * @param cut      whether the last line that started was stopped before its end
     */
    public static HeardPlan heardPlan(List<Integer> lastBeat, Integer heard, boolean cut) {
        if (lastBeat.isEmpty() || heard == null || heard < 0 || heard > lastBeat.size()) return new HeardPlan(List.of(), 0);
        List<Integer> delete = new ArrayList<>(lastBeat.subList(heard, lastBeat.size()));
        return new HeardPlan(delete, cut && heard > 0 ? lastBeat.get(heard - 1) : 0);
    }

    /**
     * How much everyone talked, counted from the stored lines; these numbers go into the report as they are.
     * The moderator is left out of the learner's share.
     */
    public static ObjectNode talkStats(List<SessionMessage> messages, RoomState state) {
        Map<String, Integer> speakers = new LinkedHashMap<>();
        if (state.isGd()) state.participants().forEach(p -> speakers.put(p.id(), 0));
        else speakers.put(state.opponent(), 0);
        int learner = 0;
        for (SessionMessage m : messages) {
            int words = countWords(m.getContent());
            if (m.getRole().equals("user")) learner += words;
            else if (m.getSpeaker() != null && speakers.containsKey(m.getSpeaker())) speakers.merge(m.getSpeaker(), words, Integer::sum);
        }
        int others = speakers.values().stream().mapToInt(Integer::intValue).sum();

        ObjectNode talk = JsonNodeFactory.instance.objectNode();
        talk.put("learnerWords", learner);
        talk.put("share", learner + others == 0 ? 0 : Math.round(100.0 * learner / (learner + others)) / 100.0);
        ArrayNode list = talk.putArray("speakers");
        speakers.forEach((id, words) -> list.addObject().put("id", id).put("words", words));
        if (state.isGd()) {
            talk.putObject("entries").put("self", state.selfEntries()).put("invited", state.invitedEntries());
            talk.put("summaryGiven", state.summaryGiven());
        }
        return talk;
    }

    static int countWords(String text) {
        String t = text == null ? "" : text.trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    /**
     * The learner's first name as it may appear in a prompt: Latin letters and simple punctuation only (the AI
     * voices speak English and must not write another script), 30 characters at most.
     */
    public static String firstName(String name) {
        String clean = name == null ? "" : name.replaceAll("[^\\p{IsLatin} .'-]", "").trim();
        if (!clean.isEmpty()) clean = clean.split("\\s+")[0];
        if (clean.length() > 30) clean = clean.substring(0, 30);
        return clean.matches(".*\\p{IsLatin}.*") ? clean : "there";
    }
}
