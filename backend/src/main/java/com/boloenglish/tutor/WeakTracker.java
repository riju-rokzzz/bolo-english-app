package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.auth.User;
import com.boloenglish.common.Json;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The learner's adaptive weak-point memory. Every mistake adds to a recency-weighted score per pattern (a grammar
 * error type, a sound family, a delivery habit, an etiquette area); scores decay each turn, and a pattern that
 * stays clean for three turns drops out of the focus list and is reported as improved. The top of the list is fed
 * back into the tutor's prompt so its next question makes the learner use exactly those patterns.
 */
@Component
public class WeakTracker {
    private static final double DECAY = 0.85;
    private static final double NEW_SESSION_DECAY = 0.6;
    private static final double THRESHOLD = 0.9;
    private static final List<String> GROUPS = List.of("grammar", "pron", "delivery", "etiquette");

    private record SoundRule(Pattern pattern, String family) {}

    private static SoundRule rule(String regex, String family) {
        return new SoundRule(Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), family);
    }

    private static final List<SoundRule> SOUND_MAP = List.of(
            rule("\\bth\\b|θ|ð|\\bt(h)?\\s*(→|->|instead)|\\bd\\s*(→|->)", "th sound (think/this)"),
            rule("\\b[vw]\\b|v\\s*(→|->|/)\\s*w|w\\s*(→|->|/)\\s*v", "v / w confusion"),
            rule("stress|syllable", "word stress"),
            rule("-ed|-s\\b|ending|final|dropped|cluster", "word endings (-ed, -s)"),
            rule("vowel|\\bi:|ee\\b|\\bɪ|schwa|\\ba\\b", "vowel sounds"),
            rule("\\bz\\b|\\bs\\b|sh|zh|\\bj\\b", "s / z / sh sounds"),
            rule("\\br\\b|rolled|retroflex", "r sound"),
            rule("intonation|flat|monotone|rhythm", "intonation"),
            rule("linking|connected", "linking words together"));

    private final Json json;

    public WeakTracker(Json json) {
        this.json = json;
    }

    public record Focus(String group, String key, String label, double score, int clean) {}

    public ObjectNode load(User user) {
        ObjectNode weak = json.parseObject(user.getWeakJson());
        for (String g : GROUPS) if (!(weak.get(g) instanceof ObjectNode)) weak.putObject(g);
        if (!(weak.get("aspects") instanceof ObjectNode)) weak.putObject("aspects");
        if (!(weak.get("clean") instanceof ObjectNode)) weak.putObject("clean");
        if (!weak.path("turnsSeen").isNumber()) weak.put("turnsSeen", 0);
        return weak;
    }

    public void store(User user, ObjectNode weak) {
        user.setWeakJson(json.write(weak));
    }

    /** Old weak points fade between sessions, so a learner who comes back after a while is not held to them. */
    public void decayForNewSession(ObjectNode weak) {
        scale(weak, NEW_SESSION_DECAY);
    }

    /**
     * @param feedback    the model's feedback for the turn
     * @param extra       the app's measurements of the recording: pron (audio check), fluency, delivery
     * @param drillTarget the sentence the learner had been asked to repeat, or null
     * @param heard       what the learner said this turn
     */
    public void update(ObjectNode weak, JsonNode feedback, JsonNode extra, String drillTarget, String heard) {
        weak.put("turnsSeen", weak.path("turnsSeen").asInt() + 1);
        scale(weak, DECAY);
        Set<String> seen = new HashSet<>();

        for (JsonNode e : feedback.path("errors")) {
            String key = Json.text(e, "type", "grammar").toLowerCase();
            bump(weak, seen, "grammar", key, 1);
        }
        for (JsonNode issue : extra.path("pron").path("issues"))
            bump(weak, seen, "pron", soundFamily(issue.path("heard").asText(""), issue.path("tip").asText(""), issue.path("word").asText("")), 1);
        for (JsonNode guess : feedback.path("pronunciation_guess")) {
            String sound = guess.path("sound").asText("");
            if (sound.isBlank()) continue;
            bump(weak, seen, "pron", soundFamily(sound, sound, guess.path("meant").asText("")), 0.8);
        }
        if (drillTarget != null)
            for (String word : drillCompare(drillTarget, heard)) bump(weak, seen, "pron", "\"" + word + "\"", 0.6);
        for (JsonNode note : extra.path("delivery").path("notes")) {
            String key = deliveryHabit(note.asText(""));
            if (key != null) bump(weak, seen, "delivery", key, 1);
        }
        if (extra.path("fluency").path("fillers").asInt(0) >= 2)
            bump(weak, seen, "delivery", "filler words (um, uh, like)", 1);
        JsonNode etiquette = feedback.path("etiquette");
        if (etiquette.path("score").isNumber() && etiquette.path("score").asDouble() <= 6)
            bump(weak, seen, "etiquette", Json.text(etiquette, "area", "social phrases"), (7 - etiquette.path("score").asDouble()) / 2);

        ObjectNode aspects = (ObjectNode) weak.get("aspects");
        pushAspect(aspects, "grammar", feedback.path("grades").path("grammar"));
        pushAspect(aspects, "vocabulary", feedback.path("grades").path("vocabulary"));
        pushAspect(aspects, "coherence", feedback.path("grades").path("coherence"));
        pushAspect(aspects, "pronunciation", extra.path("pron").path("pronunciation"));
        pushAspect(aspects, "fluency", extra.path("fluency").path("score"));

        ObjectNode clean = (ObjectNode) weak.get("clean");
        List<String> keys = new ArrayList<>();
        clean.fieldNames().forEachRemaining(keys::add);
        for (String k : keys) if (!seen.contains(k)) clean.put(k, clean.path(k).asInt() + 1);
    }

    public List<Focus> focusList(ObjectNode weak, int n) {
        List<Focus> items = new ArrayList<>();
        for (String g : GROUPS) {
            for (Iterator<Map.Entry<String, JsonNode>> it = weak.get(g).fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                double score = e.getValue().asDouble();
                int clean = weak.path("clean").path(g + ":" + e.getKey()).asInt();
                if (score >= THRESHOLD && clean < 3) items.add(new Focus(g, e.getKey(), label(g, e.getKey()), score, clean));
            }
        }
        items.sort(Comparator.comparingDouble(Focus::score).reversed());
        return items.size() > n ? items.subList(0, n) : items;
    }

    public List<String> improvedList(ObjectNode weak) {
        List<String> out = new ArrayList<>();
        for (String g : GROUPS) {
            for (Iterator<Map.Entry<String, JsonNode>> it = weak.get(g).fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                if (e.getValue().asDouble() >= THRESHOLD && weak.path("clean").path(g + ":" + e.getKey()).asInt() >= 3)
                    out.add(e.getKey());
            }
        }
        return out.size() > 3 ? out.subList(0, 3) : out;
    }

    /** What the "Working on" panel shows. */
    public ObjectNode focusView(ObjectNode weak) {
        ObjectNode view = json.object();
        ArrayNode focus = view.putArray("focus");
        for (Focus f : focusList(weak, 3)) {
            ObjectNode o = focus.addObject();
            o.put("group", f.group());
            o.put("label", f.label().replaceFirst("^(pronunciation|delivery|etiquette): ", ""));
            o.put("clean", f.clean());
        }
        ArrayNode improved = view.putArray("improved");
        improvedList(weak).forEach(improved::add);
        return view;
    }

    /** The ADAPTIVE FOCUS block of the tutor prompt, empty when there is nothing to work on yet. */
    public String focusPrompt(ObjectNode weak) {
        List<Focus> focus = focusList(weak, 3);
        if (focus.isEmpty()) return "";
        StringBuilder tactics = new StringBuilder();
        for (int i = 0; i < focus.size(); i++) {
            Focus f = focus.get(i);
            if (i > 0) tactics.append('\n');
            tactics.append(i + 1).append(". ").append(f.label()).append(" (seen ").append(String.format("%.1f", f.score()))
                    .append("x recently) – ").append(tactic(f));
        }
        List<String> improved = improvedList(weak);
        return "\nADAPTIVE FOCUS – the learner's current weak points. Shape your next question so they must use or produce them; "
                + "weave it in naturally and NEVER announce that you are drilling:\n" + tactics
                + (improved.isEmpty() ? "" : "\nRecently improved (praise briefly if it stays correct): " + String.join(", ", improved) + ".");
    }

    /** The recency-weighted counts quoted in the end-of-session report prompt. */
    public ObjectNode summaryCounts(ObjectNode weak) {
        ObjectNode o = json.object();
        o.set("grammar", weak.get("grammar"));
        o.set("pronunciation", weak.get("pron"));
        o.set("delivery", weak.get("delivery"));
        o.set("etiquette", weak.get("etiquette"));
        return o;
    }

    /**
     * The words of a drill sentence that the speech recogniser did not hear back. When most of them are missing
     * the learner probably did not repeat the sentence at all, and nothing is reported.
     */
    public static List<String> drillCompare(String target, String heard) {
        List<String> t = words(target);
        Set<String> h = new HashSet<>(words(heard));
        if (t.isEmpty()) return List.of();
        List<String> missed = t.stream().filter(w -> w.length() > 2 && !h.contains(w)).toList();
        return missed.size() <= Math.max(3, t.size() * 0.5) ? missed : List.of();
    }

    private static List<String> words(String s) {
        return Arrays.stream((s == null ? "" : s).toLowerCase().replaceAll("[^a-z' ]", " ").split("\\s+"))
                .filter(w -> !w.isEmpty()).toList();
    }

    private static String soundFamily(String heard, String tip, String word) {
        String text = heard + " " + tip;
        for (SoundRule rule : SOUND_MAP) if (rule.pattern().matcher(text).find()) return rule.family();
        return "\"" + word.toLowerCase() + "\"";
    }

    private static String deliveryHabit(String note) {
        String n = note.toLowerCase();
        if (n.contains("monotone") || n.contains("flat")) return "monotone delivery";
        if (n.contains("long pause")) return "long pauses (searching for words)";
        if (n.contains("choppy") || n.contains("short pauses")) return "choppy speech";
        if (n.contains("rush")) return "rushing";
        if (n.contains("slow")) return "slow articulation";
        if (n.contains("loudness") || n.contains("stress key")) return "stressing key words";
        return null;
    }

    private static String label(String group, String key) {
        return switch (group) {
            case "grammar" -> key + " errors";
            case "pron" -> "pronunciation: " + key;
            case "delivery" -> "delivery: " + key;
            default -> "etiquette: " + key;
        };
    }

    private static String tactic(Focus f) {
        String k = f.key();
        return switch (f.group()) {
            case "grammar" -> {
                if (k.contains("tense")) yield "ask about past or future events so they must use those tenses";
                if (k.contains("article")) yield "ask them to describe objects, places and systems so articles are needed";
                if (k.contains("preposition")) yield "ask about time, place and movement (when, where, from, to)";
                if (k.contains("order") || k.contains("construction")) yield "ask questions that need longer, multi-clause answers";
                if (k.contains("agreement")) yield "ask about teams, groups and plural subjects";
                if (k.contains("register") || k.contains("politeness") || k.contains("word choice") || k.contains("collocation"))
                    yield "put them in a situation that needs careful, precise wording";
                yield "ask questions that make them produce this structure";
            }
            case "pron" -> "use several words containing this sound in your own reply and ask a question whose natural answer repeats them";
            case "delivery" -> {
                if (k.contains("monotone")) yield "ask for a story or an opinion they feel strongly about, to draw out expression";
                if (k.contains("pause") || k.contains("choppy")) yield "ask a question they can answer from experience, and praise continuous speech";
                if (k.contains("rush")) yield "ask for a step-by-step explanation that rewards a steady pace";
                if (k.contains("filler")) yield "note every filler in grade_note; ask for a short, prepared-sounding answer";
                yield "ask for a longer answer";
            }
            default -> "create another social moment that needs the same phrases (greeting, thanking, apologising, interrupting, closing)";
        };
    }

    private static void bump(ObjectNode weak, Set<String> seen, String group, String key, double amount) {
        if (key == null || key.isBlank()) return;
        ObjectNode g = (ObjectNode) weak.get(group);
        g.put(key, g.path(key).asDouble() + amount);
        ((ObjectNode) weak.get("clean")).put(group + ":" + key, 0);
        seen.add(group + ":" + key);
    }

    private static void scale(ObjectNode weak, double factor) {
        for (String group : GROUPS) {
            ObjectNode g = (ObjectNode) weak.get(group);
            List<String> keys = new ArrayList<>();
            g.fieldNames().forEachRemaining(keys::add);
            for (String k : keys) g.put(k, g.path(k).asDouble() * factor);
        }
    }

    private static void pushAspect(ObjectNode aspects, String key, JsonNode value) {
        if (!value.isNumber()) return;
        ArrayNode list = aspects.get(key) instanceof ArrayNode a ? a : aspects.putArray(key);
        list.add(value.asDouble());
        while (list.size() > 12) list.remove(0);
    }
}
