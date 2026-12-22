package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Greetings practice: which scenes a session gets and how it moves from one to the next. Pure rules over the
 * catalog's {@code greet} block and the session's stored state: no model call, no database.
 *
 * <p>The state: {@code { scenes: [{ id, time, opens, variant?, from }], index, exchange, finished, results: [] }}.
 * {@code from} is the number of messages the session had when the scene began, so each scene can be told apart
 * in the transcript.
 */
public final class GreetRules {
    public static final String MIXED = "mixed";
    public static final String FULL = "full";
    public static final String OFFICE = "office";
    static final String TUTOR = "tutor";
    static final String LEARNER = "learner";
    private static final String EITHER = "either";
    private static final String FORMAL = "formal";
    private static final List<String> LADDER = List.of("A1", "A2", "B1", "B2", "C1");
    private static final String FULL_LAST = "leave_taking";
    private static final String OFFICE_LAST = "seeing_guest_off";

    private GreetRules() {
    }

    /** One scene of a session: a situation, the time of day it plays at and who says the first word. */
    public record Scene(String id, String time, String opens, String variant) {
    }

    // ================= Choosing =================

    /**
     * Whether a learner at this level is offered the situation. On the ladder the situation's own lowest level
     * decides; on a Proficient track a situation that names tracks is only for those.
     */
    public static boolean available(JsonNode situation, String level) {
        int at = LADDER.indexOf(level);
        if (at >= 0) return at >= LADDER.indexOf(situation.path("minLevel").asText("A1"));
        JsonNode tracks = situation.path("tracks");
        if (tracks.isEmpty()) return true;
        for (JsonNode track : tracks) if (track.asText().equals(level)) return true;
        return false;
    }

    /** What the session practises: one of the three mixes, or a situation the level offers; anything else is the mixed practice. */
    public static String option(String requested, String level, JsonNode greet) {
        if (MIXED.equals(requested) || FULL.equals(requested) || OFFICE.equals(requested)) return requested;
        JsonNode situation = situation(greet, requested);
        return situation != null && available(situation, level) ? requested : MIXED;
    }

    /**
     * The scenes of a session. A mix always has a formal scene, a polite or friendly one, and one in which the
     * other person speaks first, as far as the level's situations allow. The full practice ends with a goodbye,
     * the office practice with seeing the guest off.
     */
    public static List<Scene> pick(String option, String level, JsonNode greet, Random random) {
        JsonNode single = situation(greet, option);
        if (single != null) return List.of(scene(single, TUTOR.equals(single.path("opens").asText()) || EITHER.equals(single.path("opens").asText()) && random.nextBoolean(), random));

        boolean office = OFFICE.equals(option);
        JsonNode last = FULL.equals(option) ? situation(greet, FULL_LAST) : office ? situation(greet, OFFICE_LAST) : null;
        int count = greet.path("sceneCount").path(option).asInt(3) - (last == null ? 0 : 1);
        // on the Business track a mix draws on the office as well
        Predicate<JsonNode> inSetting = s -> office == OFFICE.equals(s.path("setting").asText()) || !office && "BUS".equals(level);
        List<JsonNode> pool = new ArrayList<>(), all = new ArrayList<>();
        for (JsonNode s : greet.path("situations")) {
            if (s == last || !inSetting.test(s)) continue;
            all.add(s);
            if (available(s, level)) pool.add(s);
        }
        // a level with too few situations of its own borrows the others rather than running short
        if (pool.size() < count) pool = all;
        Collections.shuffle(pool, random);

        List<JsonNode> chosen = new ArrayList<>();
        List<Predicate<JsonNode>> wanted = List.of(
                s -> FORMAL.equals(s.path("tone").asText()),
                s -> !FORMAL.equals(s.path("tone").asText()),
                s -> !LEARNER.equals(s.path("opens").asText()));
        for (Predicate<JsonNode> want : wanted) {
            if (chosen.size() >= count || chosen.stream().anyMatch(want) || last != null && want.test(last)) continue;
            pool.stream().filter(s -> !chosen.contains(s)).filter(want).findFirst().ifPresent(chosen::add);
        }
        for (JsonNode s : pool) if (chosen.size() < count && !chosen.contains(s)) chosen.add(s);
        Collections.shuffle(chosen, random);
        if (last != null) chosen.add(last);

        // "either" becomes the other person speaking first until one scene has that, then it is a coin toss
        boolean tutorOpens = chosen.stream().anyMatch(s -> TUTOR.equals(s.path("opens").asText()));
        List<Scene> scenes = new ArrayList<>();
        for (JsonNode s : chosen) {
            String opens = s.path("opens").asText(LEARNER);
            boolean tutor = TUTOR.equals(opens);
            if (EITHER.equals(opens)) {
                tutor = !tutorOpens || random.nextBoolean();
                tutorOpens = tutorOpens || tutor;
            }
            scenes.add(scene(s, tutor, random));
        }
        return scenes;
    }

    private static Scene scene(JsonNode situation, boolean tutorOpens, Random random) {
        JsonNode times = situation.path("times"), variants = situation.path("variants");
        String time = times.isEmpty() ? "morning" : times.get(random.nextInt(times.size())).asText();
        String variant = variants.isEmpty() ? null : variants.get(random.nextInt(variants.size())).asText();
        return new Scene(situation.get("id").asText(), time, tutorOpens ? TUTOR : LEARNER, variant);
    }

    /** The situation with that id, or null. */
    public static JsonNode situation(JsonNode greet, String id) {
        for (JsonNode s : greet.path("situations")) if (s.path("id").asText().equals(id)) return s;
        return null;
    }

    // ================= The state of a session =================

    public static ObjectNode start(List<Scene> scenes) {
        ObjectNode state = JsonNodeFactory.instance.objectNode();
        ArrayNode list = state.putArray("scenes");
        for (Scene scene : scenes) {
            ObjectNode o = list.addObject().put("id", scene.id()).put("time", scene.time()).put("opens", scene.opens());
            if (scene.variant() != null) o.put("variant", scene.variant());
            o.put("from", 0);
        }
        state.put("index", 0).put("exchange", 0).put("finished", scenes.isEmpty());
        state.putArray("results");
        return state;
    }

    public static boolean finished(JsonNode state) {
        return state.path("finished").asBoolean(true);
    }

    /** The scene being played, or null once all are done. */
    public static JsonNode current(JsonNode state) {
        return finished(state) ? null : state.path("scenes").get(state.path("index").asInt());
    }

    /**
     * Counts one line of the learner. The scene ends when the model says the exchange has come to its natural
     * end, or at the longest a scene may run.
     *
     * @param sceneResult the model's verdict on the scene, when it gave one
     * @param messagesNow the number of messages the session has, where the next scene would begin
     * @return the result of the scene that has just ended, or null while it goes on
     */
    public static ObjectNode advance(ObjectNode state, boolean modelSaysDone, JsonNode sceneResult, int maxExchanges, int messagesNow) {
        if (finished(state)) return null;
        int exchange = state.path("exchange").asInt() + 1;
        if (!modelSaysDone && exchange < maxExchanges) {
            state.put("exchange", exchange);
            return null;
        }
        ArrayNode scenes = (ArrayNode) state.get("scenes");
        int index = state.path("index").asInt();
        ObjectNode result = ((ArrayNode) state.get("results")).addObject();
        result.put("id", scenes.get(index).path("id").asText());
        result.put("tone_ok", sceneResult.path("tone_ok").asBoolean(true));
        result.put("time_ok", sceneResult.path("time_ok").asBoolean(true));
        result.put("note", sceneResult.path("note").asText(""));
        result.put("better", sceneResult.path("better").asText(""));
        state.put("exchange", 0).put("index", index + 1);
        if (index + 1 >= scenes.size()) state.put("finished", true);
        else ((ObjectNode) scenes.get(index + 1)).put("from", messagesNow);
        return result;
    }

    // ================= Showing a scene =================

    /**
     * A scene as the app shows it and the prompt describes it: the situation with its time, its festival or other
     * variant filled in, and the phrases for the learner's level.
     */
    public static ObjectNode view(JsonNode greet, JsonNode scene, String level) {
        JsonNode situation = situation(greet, scene.path("id").asText());
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        if (situation == null) return o;
        String variant = scene.path("variant").asText("");
        String setting = situation.path("setting").asText(), time = scene.path("time").asText();
        o.put("id", situation.get("id").asText());
        o.put("label", fill(situation.path("label").asText(), variant));
        o.put("setting", setting);
        o.put("tone", situation.path("tone").asText());
        o.put("opens", scene.path("opens").asText(LEARNER));
        o.put("time", time);
        o.put("clock", greet.path("clocks").path(setting).path(time).asText(time));
        o.put("place", fill(situation.path("place").asText(), variant));
        o.put("who", fill(situation.path("who").asText(), variant));
        o.put("goal", fill(situation.path("goal").asText(), variant));
        ArrayNode phrases = o.putArray("phrases");
        int at = LADDER.indexOf(level);
        boolean basic = at < 0 || at <= 1 || at >= 4, more = at < 0 || at >= 2;
        if (basic) for (JsonNode p : situation.path("phrases").path("basic")) phrases.add(fill(p.asText(), variant));
        if (more) for (JsonNode p : situation.path("phrases").path("more")) phrases.add(fill(p.asText(), variant));
        return o;
    }

    /** Who the tutor plays in the scene, for the prompt. */
    public static String role(JsonNode greet, JsonNode scene) {
        JsonNode situation = situation(greet, scene.path("id").asText());
        return situation == null ? "" : fill(situation.path("role").asText(), scene.path("variant").asText(""));
    }

    private static String fill(String text, String variant) {
        return text.replace("{x}", variant);
    }
}
