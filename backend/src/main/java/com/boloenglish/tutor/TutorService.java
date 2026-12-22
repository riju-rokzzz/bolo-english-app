package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.ai.ChatMessage;
import com.boloenglish.ai.LlmClient;
import com.boloenglish.ai.Provider;
import com.boloenglish.ai.ProviderKeys;
import com.boloenglish.auth.User;
import com.boloenglish.auth.UserRepository;
import com.boloenglish.auth.UserService;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Runs practice sessions, exams and level checks: keeps their state and talks to the learner's model.
 * Debates and group discussions are handed to {@link RoomService}.
 */
@Service
public class TutorService {
    static final Pattern NON_LATIN = Pattern.compile(
            "[\\u0980-\\u09FF\\u0900-\\u097F\\u0A00-\\u0A7F\\u0B80-\\u0BFF\\u0C00-\\u0C7F\\u0600-\\u06FF\\u4E00-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF]");
    private static final List<String> SEEDS = List.of("food", "travel", "work or study", "weekend", "technology", "family",
            "a recent purchase", "a skill", "a city", "a habit", "news", "weather and seasons", "a goal", "a memory", "entertainment");
    private static final List<String> CEFR_ORDER = List.of("A1", "A2", "B1", "B2", "C1");
    private static final double[] PLACEMENT_WEIGHTS = {1, 1, 1.5, 1.5, 2, 2}; // later, harder questions count more
    private static final List<String> OPTION_FLAGS = List.of("allErrors", "better", "wordChoice", "construction", "pronFix", "newWords", "coachCard");
    private static final int HISTORY_FOR_MODEL = 30;
    private static final int MAX_UTTERANCE = 6000;

    private final PracticeSessionRepository sessions;
    private final SessionMessageRepository messages;
    private final SessionTurnRepository turns;
    private final UserRepository users;
    private final UserService userService;
    private final Catalog catalog;
    private final PromptBuilder prompts;
    private final WeakTracker weakTracker;
    private final LlmClient llm;
    private final Json json;
    private final RoomService rooms;
    private final LevelService levels;

    public TutorService(PracticeSessionRepository sessions, SessionMessageRepository messages, SessionTurnRepository turns,
                        UserRepository users, UserService userService, Catalog catalog, PromptBuilder prompts,
                        WeakTracker weakTracker, LlmClient llm, Json json, RoomService rooms, LevelService levels) {
        this.sessions = sessions;
        this.messages = messages;
        this.turns = turns;
        this.users = users;
        this.userService = userService;
        this.catalog = catalog;
        this.prompts = prompts;
        this.weakTracker = weakTracker;
        this.llm = llm;
        this.json = json;
        this.rooms = rooms;
        this.levels = levels;
    }

    // ================= Starting =================

    public ObjectNode start(User user, JsonNode req, ProviderKeys keys) {
        boolean placement = PracticeSession.PLACEMENT.equals(Json.text(req, "kind", PracticeSession.PRACTICE));
        String mode = Json.text(req, "mode", "free");
        if (placement || !catalog.hasMode(mode)) mode = "free";
        String level = Json.text(req, "level", "B1");
        if (!catalog.hasLevel(level)) level = "B1";
        String scenario = Json.text(req, "scenario", "");
        if (mode.equals("exam")) scenario = catalog.hasExamTopic(scenario) ? scenario : "general";
        else if (mode.equals("greet")) scenario = GreetRules.option(scenario, level, catalog.greet());
        else scenario = catalog.hasScenario(scenario) ? scenario : "casual";
        String topic = Json.text(req, "topic", "Any topic");

        PracticeSession s = new PracticeSession();
        s.setUserId(user.getId());
        s.setKind(placement ? PracticeSession.PLACEMENT : PracticeSession.PRACTICE);
        s.setMode(mode);
        s.setLevel(level);
        s.setScenario(scenario);
        s.setTopic(topic.length() > 80 ? "Any topic" : topic);
        s.setTutorId(catalog.tutor(Json.text(req, "tutorId", "")).get("id").asText());
        s.setOptionsJson(json.write(options(mode, req.path("options"))));

        if (s.isRoom()) {
            // a debate or a group discussion picks its own motion or topic from the same "scenario" field
            ObjectNode out = rooms.start(user, s, req, keys);
            out.set("session", view(s));
            return out;
        }

        if (placement) {
            s.setPlacementJson("[]");
            sessions.save(s);
            String question = catalog.placement().get(0).get("q").asText();
            addMessage(s, "assistant", question);
            ObjectNode out = json.object();
            out.set("session", view(s));
            out.put("reply", question);
            return out;
        }

        if (s.isExam()) s.setExamPart(1);
        if (s.isGreet())
            s.setGreetJson(json.write(GreetRules.start(GreetRules.pick(scenario, level, catalog.greet(), ThreadLocalRandom.current()))));
        sessions.save(s);
        try {
            ObjectNode weak = weakTracker.load(user);
            weakTracker.decayForNewSession(weak);
            weakTracker.store(user, weak);
            users.save(user);

            if (s.isGreet()) {
                // the first scene: its card is in the session view; the tutor only speaks when their character opens
                String opening = openScene(user, s, keys);
                ObjectNode out = json.object();
                out.set("session", view(s));
                out.put("reply", opening);
                out.set("focus", weakTracker.focusView(weak));
                return out;
            }

            String seed = SEEDS.get(ThreadLocalRandom.current().nextInt(SEEDS.size()));
            String levelName = catalog.level(level).get("name").asText();
            ObjectNode r = chat(user, s, keys, "(The learner has just joined. Greet them briefly in character as " + tutorName(s)
                    + ", then ask ONE opening question that is clearly pitched at " + levelName
                    + " level in difficulty, vocabulary and sentence length, loosely connected to \"" + seed
                    + "\" and to the scenario. Do not use a generic question like \"what did you do recently\".)");
            String reply = r.path("reply").asText("");
            addMessage(s, "assistant", reply);
            ObjectNode out = json.object();
            out.set("session", view(s));
            out.put("reply", reply);
            out.set("focus", weakTracker.focusView(weak));
            return out;
        } catch (RuntimeException e) {
            // nothing was said yet (a missing key, a provider error): do not leave an empty session behind
            delete(s);
            throw e;
        }
    }

    // ================= Greetings practice =================

    /**
     * The first words of the scene that is now current, when the tutor's character has them: asked of the model,
     * stored and returned. Empty when the learner speaks first.
     */
    private String openScene(User user, PracticeSession s, ProviderKeys keys) {
        JsonNode scene = GreetRules.current(json.parseObject(s.getGreetJson()));
        if (scene == null || !GreetRules.TUTOR.equals(scene.path("opens").asText())) return "";
        String reply = chat(user, s, keys, "(The scene starts now. Say your character's opening line.)").path("reply").asText("").trim();
        if (!reply.isEmpty()) addMessage(s, "assistant", reply);
        return reply;
    }

    /**
     * After a learner's line in a greetings practice: counts it, and when the scene is over reports its result
     * and opens the next one.
     */
    private void greetAfterTurn(User user, PracticeSession s, JsonNode r, ObjectNode out, ProviderKeys keys) {
        JsonNode greet = catalog.greet();
        ObjectNode state = json.parseObject(s.getGreetJson());
        JsonNode played = GreetRules.current(state);
        ObjectNode result = GreetRules.advance(state, r.path("scene_done").asBoolean(false), r.path("scene_result"),
                greet.path("maxExchanges").asInt(4), messages.countBySessionId(s.getId()));
        s.setGreetJson(json.write(state));
        if (result == null) return;
        ObjectNode done = result.deepCopy();
        done.put("label", GreetRules.view(greet, played, s.getLevel()).path("label").asText());
        out.set("sceneDone", done);
        if (GreetRules.finished(state)) return;
        sessions.save(s);
        try {
            String opening = openScene(user, s, keys);
            if (!opening.isEmpty()) out.put("opening", opening);
        } catch (RuntimeException e) {
            // the learner's line is graded and saved; rather than lose it, let them open the next scene themselves
            ((ObjectNode) GreetRules.current(state)).put("opens", GreetRules.LEARNER);
            s.setGreetJson(json.write(state));
        }
    }

    private ObjectNode greetView(PracticeSession s) {
        JsonNode state = json.parseObject(s.getGreetJson());
        JsonNode scene = GreetRules.current(state);
        ObjectNode o = json.object();
        o.put("index", state.path("index").asInt());
        o.put("total", state.path("scenes").size());
        o.put("finished", GreetRules.finished(state));
        if (scene != null) o.set("scene", GreetRules.view(catalog.greet(), scene, s.getLevel()));
        return o;
    }

    /** A line that marks where a scene starts in the transcript the report is written from. */
    private String sceneHeading(PracticeSession s, JsonNode scene, int number) {
        JsonNode v = GreetRules.view(catalog.greet(), scene, s.getLevel());
        return "--- Scene " + number + ": " + v.path("label").asText() + " (" + v.path("tone").asText() + "; " + v.path("place").asText() + ", "
                + v.path("clock").asText() + "; the tutor plays " + GreetRules.role(catalog.greet(), scene) + "; the learner's goal: "
                + v.path("goal").asText() + ") ---\n";
    }

    /** The mode's preset, overridden by whatever the learner changed in Settings. */
    private ObjectNode options(String mode, JsonNode requested) {
        ObjectNode options = catalog.modePreset(mode).deepCopy();
        if (requested != null && requested.isObject()) {
            for (String flag : OPTION_FLAGS) if (requested.path(flag).isBoolean()) options.put(flag, requested.get(flag).asBoolean());
            String strict = requested.path("strict").asText("");
            if (catalog.root().get("strict").has(strict)) options.put("strict", strict);
        }
        return options;
    }

    // ================= A learner turn =================

    public ObjectNode turn(User user, PracticeSession s, JsonNode body, ProviderKeys keys) {
        if (!s.isActive()) throw ApiException.badRequest("This session has ended. Start a new one.");
        String text = Json.text(body, "text", "");
        if (text.isEmpty()) throw ApiException.badRequest("Say or type something first.");
        if (text.length() > MAX_UTTERANCE) text = text.substring(0, MAX_UTTERANCE);
        JsonNode extra = body.path("extra").isObject() ? body.get("extra") : json.object();

        if (s.isPlacement()) return placementTurn(user, s, text, extra, keys);
        if (s.isRoom()) {
            ObjectNode out = rooms.turn(user, s, text, extra, body, keys);
            out.set("session", view(s));
            return out;
        }
        if (s.isExam() && s.isExamFinished())
            throw ApiException.badRequest("The test is complete. Press Finish & report for your band scores.");
        JsonNode greetScene = s.isGreet() ? GreetRules.current(json.parseObject(s.getGreetJson())) : null;
        if (s.isGreet() && greetScene == null)
            throw ApiException.badRequest("All the scenes are done. Press Finish & report for your report.");

        String drillTarget = s.getPendingDrill();
        s.setPendingDrill(null);
        s.setLastDeliveryJson(extra.path("delivery").isObject() ? json.write(extra.get("delivery")) : null);
        addMessage(s, "user", text);
        if (s.isExam()) s.setExamTurn(s.getExamTurn() + 1);
        sessions.save(s);

        ObjectNode r = chat(user, s, keys, null);
        String reply = r.path("reply").asText("");
        addMessage(s, "assistant", reply);

        ObjectNode turn = turnRecord(json, text, r, extra);
        if (s.isExam()) turn.put("exam_part", s.getExamPart());
        if (greetScene != null) {
            turn.put("scene", greetScene.path("id").asText());
            turn.set("etiquette", orNull(r.path("etiquette")));
        }
        turns.save(new SessionTurn(s.getId(), turns.countBySessionId(s.getId()) + 1, json.write(turn)));

        ObjectNode out = json.object();
        out.put("reply", reply);
        out.set("feedback", r);
        out.set("turn", turn);
        out.put("nonEnglish", nonLatinShare(text) > 0.3);
        ArrayNode missed = out.putArray("drillMissed");
        if (drillTarget != null) WeakTracker.drillCompare(drillTarget, text).forEach(missed::add);

        if (s.isExam()) {
            if (r.path("exam_finished").asBoolean(false)) s.setExamFinished(true);
            else if (r.path("exam_part").isInt()) s.setExamPart(Math.max(1, Math.min(3, r.get("exam_part").asInt())));
        } else {
            // the tracker belongs to the learner, not the session: load it fresh so a parallel session is not lost
            User fresh = users.findById(user.getId()).orElse(user);
            ObjectNode weak = weakTracker.load(fresh);
            // in a greetings practice manners are the exercise itself: they go in the report, not in the weak points
            ObjectNode forTracker = r;
            if (s.isGreet()) {
                forTracker = r.deepCopy();
                forTracker.remove("etiquette");
            }
            weakTracker.update(weak, forTracker, extra, drillTarget, text);
            weakTracker.store(fresh, weak);
            users.save(fresh);
            out.set("focus", weakTracker.focusView(weak));
            String drill = r.path("drill").isTextual() ? r.get("drill").asText().trim() : "";
            if (!drill.isEmpty() && !s.isGreet()) s.setPendingDrill(drill);
        }
        if (s.isGreet()) greetAfterTurn(user, s, r, out, keys);
        sessions.save(s);
        out.set("session", view(s));
        return out;
    }

    /** The graded record of one learner turn: the model's grades and corrections plus the app's own measurements. */
    static ObjectNode turnRecord(Json json, String text, JsonNode r, JsonNode extra) {
        ObjectNode turn = json.object();
        turn.put("text", text);
        ObjectNode grades = r.path("grades").isObject() ? r.get("grades").deepCopy() : json.object();
        grades.set("pronunciation", orNull(extra.path("pron").path("pronunciation")));
        grades.set("fluency", orNull(extra.path("fluency").path("score")));
        turn.set("grades", grades);
        turn.set("errors", r.get("errors") instanceof ArrayNode a ? a : json.array());
        turn.set("word_choice", r.get("word_choice") instanceof ArrayNode a ? a : json.array());
        turn.set("pronunciation_issues", extra.path("pron").get("issues") instanceof ArrayNode a ? a : json.array());
        turn.set("wpm", orNull(extra.path("fluency").path("wpm")));
        turn.set("fillers", orNull(extra.path("fluency").path("fillers")));
        turn.set("duration_s", orNull(extra.path("fluency").path("duration")));
        if (extra.path("delivery").isObject()) turn.set("delivery", extra.get("delivery"));
        return turn;
    }

    /** A group discussion moves on without the learner (they stayed silent, or passed). */
    public ObjectNode advance(User user, PracticeSession s, JsonNode body, ProviderKeys keys) {
        ObjectNode out = rooms.advance(user, s, body == null ? json.object() : body, keys);
        out.set("session", view(s));
        return out;
    }

    // ================= Steering a running session =================

    /** The learner changed the level, topic, scenario or tutor mid-conversation; the tutor reacts in one reply. */
    public ObjectNode steer(User user, PracticeSession s, JsonNode body, ProviderKeys keys) {
        if (!s.isActive() || s.isPlacement()) throw ApiException.badRequest("There is no running conversation to change.");
        if (s.isRoom()) throw ApiException.badRequest("That cannot be changed during a debate or discussion.");
        if (s.isGreet()) throw ApiException.badRequest("Finish this practice first.");
        String kind = Json.text(body, "kind", "");
        String value = Json.text(body, "value", "");
        String hidden;
        switch (kind) {
            case "tutor" -> {
                s.setTutorId(catalog.tutor(value).get("id").asText());
                hidden = "(The learner switched to a new tutor named " + tutorName(s) + ". Introduce yourself in one sentence and continue.)";
            }
            case "level" -> {
                requireNotExam(s);
                if (!catalog.hasLevel(value)) throw ApiException.badRequest("Unknown level.");
                s.setLevel(value);
                hidden = "(The learner has changed their level to " + catalog.level(value).get("name").asText()
                        + ". From now on pitch your language, questions and grading at that level. Acknowledge in a few words and continue with one question at the new level.)";
            }
            case "topic" -> {
                requireNotExam(s);
                if (value.isEmpty() || value.length() > 80) throw ApiException.badRequest("Unknown topic.");
                s.setTopic(value);
                hidden = "(The learner wants to switch the conversation to the topic \"" + value
                        + "\". Acknowledge in a few words and ask them one good question on it, pitched at their level.)";
            }
            case "scenario" -> {
                requireNotExam(s);
                if (!catalog.hasScenario(value)) throw ApiException.badRequest("Unknown scenario.");
                s.setScenario(value);
                hidden = "(The learner switched the scenario to: " + catalog.scenario(value)
                        + ". Move into that role naturally in one or two sentences and ask the first question of the new scenario.)";
            }
            default -> throw ApiException.badRequest("Unknown change.");
        }
        sessions.save(s);
        ObjectNode r = chat(user, s, keys, hidden);
        String reply = r.path("reply").asText("");
        addMessage(s, "assistant", reply);
        ObjectNode out = json.object();
        out.put("reply", reply);
        out.set("session", view(s));
        return out;
    }

    private static void requireNotExam(PracticeSession s) {
        if (s.isExam()) throw ApiException.badRequest("That cannot be changed during a test.");
    }

    // ================= Level check =================

    private ObjectNode placementTurn(User user, PracticeSession s, String answer, JsonNode extra, ProviderKeys keys) {
        JsonNode questions = catalog.placement();
        JsonNode item = questions.get(s.getPlacementIndex());

        ObjectNode settings = userService.settings(user);
        ObjectNode graded = llm.chatJson(provider(settings), model(settings), keys, List.of(
                ChatMessage.system(prompts.placement(item.get("cefr").asText())),
                ChatMessage.user("Question: " + item.get("q").asText() + "\n\nLearner's answer: " + answer)), 0.2, false);
        // stored only once graded, so an answer whose grading failed can simply be given again
        addMessage(s, "user", answer);

        ArrayNode results = json.parseArray(s.getPlacementJson());
        ObjectNode result = results.addObject();
        result.put("cefr", CEFR_ORDER.contains(graded.path("cefr").asText()) ? graded.get("cefr").asText() : "A1");
        result.set("grades", orNull(graded.path("grades")));
        result.put("note", graded.path("note").asText(""));
        result.set("pron", orNull(extra.path("pron").path("pronunciation")));
        result.set("fluency", orNull(extra.path("fluency").path("score")));
        s.setPlacementJson(json.write(results));
        s.setPlacementIndex(s.getPlacementIndex() + 1);

        ObjectNode out = json.object();
        if (s.getPlacementIndex() < questions.size()) {
            String next = questions.get(s.getPlacementIndex()).get("q").asText();
            addMessage(s, "assistant", next);
            out.put("reply", next);
        } else {
            ObjectNode outcome = placementOutcome(results);
            s.setReportJson(json.write(outcome));
            s.setStatus(PracticeSession.FINISHED);
            s.setFinishedAt(Instant.now());
            out.set("placementResult", outcome);
        }
        sessions.save(s);
        out.set("session", view(s));
        return out;
    }

    /** A weighted mean of the per-answer CEFR estimates, pulled down a little by weak fluency or pronunciation. */
    private ObjectNode placementOutcome(ArrayNode results) {
        double sum = 0, weights = 0;
        for (int i = 0; i < results.size(); i++) {
            double w = PLACEMENT_WEIGHTS[Math.min(i, PLACEMENT_WEIGHTS.length - 1)];
            sum += Math.max(0, CEFR_ORDER.indexOf(results.get(i).path("cefr").asText())) * w;
            weights += w;
        }
        Double pron = average(results, "pron", null), fluency = average(results, "fluency", null);
        double score = weights == 0 ? 0 : sum / weights;
        if (fluency != null && fluency < 5) score -= 0.4;
        if (pron != null && pron < 5) score -= 0.3;
        String level = CEFR_ORDER.get((int) Math.max(0, Math.min(4, Math.round(score))));

        ObjectNode out = json.object();
        out.put("level", level);
        out.put("levelName", catalog.level(level).get("name").asText());
        putNumber(out, "grammar", average(results, "grades", "grammar"));
        putNumber(out, "vocabulary", average(results, "grades", "vocabulary"));
        putNumber(out, "coherence", average(results, "grades", "coherence"));
        putNumber(out, "pronunciation", pron);
        putNumber(out, "fluency", fluency);
        ArrayNode rows = out.putArray("questions");
        for (int i = 0; i < results.size(); i++) {
            ObjectNode row = rows.addObject();
            row.put("designedFor", catalog.placement().get(i).get("cefr").asText());
            row.put("cefr", results.get(i).path("cefr").asText());
            row.put("note", results.get(i).path("note").asText(""));
        }
        return out;
    }

    private static Double average(ArrayNode results, String field, String sub) {
        double sum = 0;
        int n = 0;
        for (JsonNode r : results) {
            JsonNode v = sub == null ? r.path(field) : r.path(field).path(sub);
            if (v.isNumber()) {
                sum += v.asDouble();
                n++;
            }
        }
        return n == 0 ? null : sum / n;
    }

    private static void putNumber(ObjectNode o, String field, Double value) {
        if (value == null) o.putNull(field);
        else o.put(field, Math.round(value * 10) / 10.0);
    }

    // ================= Finishing =================

    public ObjectNode finish(User user, PracticeSession s, ProviderKeys keys) {
        if (s.isPlacement()) throw ApiException.badRequest("A level check ends on its own after the last question.");
        if (s.isRoom()) {
            ObjectNode out = rooms.finish(user, s, keys);
            out.set("session", view(s));
            return out;
        }
        List<SessionTurn> graded = turns.findBySessionIdOrderBySeqAsc(s.getId());
        if (graded.isEmpty()) throw ApiException.badRequest("Say something first!");

        ObjectNode settings = userService.settings(user);
        JsonNode options = json.parseObject(s.getOptionsJson());
        StringBuilder transcript = new StringBuilder();
        JsonNode greetState = s.isGreet() ? json.parseObject(s.getGreetJson()) : null;
        int nextScene = 0;
        for (SessionMessage m : messages.findBySessionIdOrderBySeqAsc(s.getId())) {
            // every scene is announced before its first line
            while (greetState != null && nextScene < greetState.path("scenes").size()
                    && m.getSeq() > greetState.path("scenes").get(nextScene).path("from").asInt()) {
                transcript.append(sceneHeading(s, greetState.path("scenes").get(nextScene), nextScene + 1));
                nextScene++;
            }
            transcript.append(m.getRole().equals("user") ? "Learner: " : "Tutor: ").append(m.getContent()).append('\n');
        }
        ArrayNode turnData = json.array();
        graded.forEach(t -> turnData.add(json.parseObject(t.getDataJson())));
        ObjectNode weak = weakTracker.load(users.findById(user.getId()).orElse(user));
        List<String> improved = weakTracker.improvedList(weak);
        // decided before the report is written, so the report explains the decision instead of guessing one
        boolean first = s.isActive();
        ObjectNode progress = levels.evaluate(user, s, turnData);

        ObjectNode report = llm.chatJson(provider(settings), model(settings), keys, List.of(
                ChatMessage.system(prompts.summary(s, options)),
                ChatMessage.user("Transcript:\n" + transcript + "\nPer-turn data:\n" + json.pretty(turnData)
                        + "\n\nWeakness tracker (recency-weighted counts): " + json.write(weakTracker.summaryCounts(weak))
                        + "\nImproved this session: " + (improved.isEmpty() ? "none" : String.join(", ", improved))
                        + (greetState == null ? "" : "\n\nSCENE RESULTS (noted as each scene ended): " + json.write(greetState.path("results")))
                        + "\n\nLEVEL DECISION (made by the system from the scores; final): " + levels.promptNote(progress))), 0.4, false);

        s.setReportJson(json.write(report));
        s.setLevelJson(json.write(progress));
        s.setStatus(PracticeSession.FINISHED);
        s.setFinishedAt(Instant.now());
        sessions.save(s);
        ObjectNode out = json.object();
        out.set("report", report);
        out.set("turns", turnData);
        out.set("progress", progress);
        // only now, with the report saved, does a promotion take effect
        out.set("level", levels.apply(user, s, progress, first));
        out.set("session", view(s));
        return out;
    }

    // ================= Reading =================

    public PracticeSession require(User user, Long id) {
        return sessions.findByIdAndUserId(id, user.getId()).orElseThrow(() -> ApiException.notFound("Session not found."));
    }

    public ArrayNode history(User user) {
        ArrayNode list = json.array();
        for (PracticeSession s : sessions.findTop50ByUserIdOrderByStartedAtDesc(user.getId())) {
            ObjectNode o = view(s);
            o.put("turns", turns.countBySessionId(s.getId()));
            o.put("hasReport", s.getReportJson() != null);
            list.add(o);
        }
        return list;
    }

    public ObjectNode detail(PracticeSession s) {
        ObjectNode out = json.object();
        out.set("session", view(s));
        ArrayNode ms = out.putArray("messages");
        for (SessionMessage m : messages.findBySessionIdOrderBySeqAsc(s.getId()))
            ms.addObject().put("role", m.getRole()).put("content", m.getContent()).put("speaker", m.getSpeaker());
        ArrayNode ts = out.putArray("turns");
        turns.findBySessionIdOrderBySeqAsc(s.getId()).forEach(t -> ts.add(json.parseObject(t.getDataJson())));
        out.set("report", orNull(json.parseOrNull(s.getReportJson())));
        out.set("progress", orNull(json.parseOrNull(s.getLevelJson())));
        return out;
    }

    public void delete(PracticeSession s) {
        messages.deleteBySessionId(s.getId());
        turns.deleteBySessionId(s.getId());
        sessions.delete(s);
    }

    public ObjectNode view(PracticeSession s) {
        ObjectNode o = json.object();
        o.put("id", s.getId());
        o.put("kind", s.getKind());
        o.put("mode", s.getMode());
        o.put("level", s.getLevel());
        o.put("scenario", s.getScenario());
        o.put("topic", s.getTopic());
        o.put("tutorId", s.getTutorId());
        o.put("status", s.getStatus());
        o.set("options", json.parseObject(s.getOptionsJson()));
        if (s.isExam()) o.putObject("exam").put("part", s.getExamPart()).put("turn", s.getExamTurn()).put("finished", s.isExamFinished());
        if (s.isRoom()) o.set("room", rooms.view(s));
        if (s.isGreet()) o.set("greet", greetView(s));
        if (s.isPlacement()) o.putObject("placement").put("index", s.getPlacementIndex()).put("total", catalog.placement().size());
        o.put("startedAt", s.getStartedAt().toString());
        if (s.getFinishedAt() != null) o.put("finishedAt", s.getFinishedAt().toString());
        return o;
    }

    // ================= The model call =================

    /**
     * One tutor reply as JSON.
     *
     * @param hidden an instruction for this reply only (opening the session, a mid-session change); it is not
     *               stored in the conversation
     */
    private ObjectNode chat(User user, PracticeSession s, ProviderKeys keys, String hidden) {
        ObjectNode settings = userService.settings(user);
        JsonNode options = json.parseObject(s.getOptionsJson());
        String focus = s.isStructured() ? "" : weakTracker.focusPrompt(weakTracker.load(users.findById(user.getId()).orElse(user)));
        int turnNumber = turns.countBySessionId(s.getId()) + 1;
        boolean drillTurn = !s.isStructured() && hidden == null && turnNumber >= 4 && turnNumber % 4 == 0;
        JsonNode scene = s.isGreet() ? GreetRules.current(json.parseObject(s.getGreetJson())) : null;
        JsonNode greetState = scene == null ? null : json.parseObject(s.getGreetJson());
        String system = scene == null
                ? prompts.tutor(s, tutorName(s), options, json.parseOrNull(s.getLastDeliveryJson()), focus, drillTurn)
                : prompts.greet(s, tutorName(s), user.getName(), options, json.parseOrNull(s.getLastDeliveryJson()),
                        GreetRules.view(catalog.greet(), scene, s.getLevel()), GreetRules.role(catalog.greet(), scene),
                        greetState.path("exchange").asInt() + 1, catalog.greet().path("maxExchanges").asInt(4), hidden != null);

        List<SessionMessage> history = messages.findBySessionIdOrderBySeqAsc(s.getId());
        // a scene is a conversation of its own: what was said in earlier scenes is not part of it
        if (scene != null) {
            int from = scene.path("from").asInt();
            history = history.stream().filter(m -> m.getSeq() > from).toList();
        }
        List<ChatMessage> conversation = new ArrayList<>();
        for (SessionMessage m : history.subList(Math.max(0, history.size() - HISTORY_FOR_MODEL), history.size()))
            conversation.add(new ChatMessage(m.getRole(), m.getContent(), null));
        if (hidden != null) conversation.add(ChatMessage.user(hidden));

        Provider provider = provider(settings);
        String model = model(settings);
        double temperature = s.isExam() ? 0.5 : 0.8;
        ObjectNode r = ask(provider, model, keys, system, conversation, temperature);
        if (NON_LATIN.matcher(r.path("reply").asText("")).find()) {
            r = ask(provider, model, keys, system + "\n\nCRITICAL: your previous draft contained non-English text. Rewrite: the whole \"reply\" must be in English only, Latin script only.",
                    conversation, temperature);
            if (NON_LATIN.matcher(r.path("reply").asText("")).find())
                r.put("reply", "Let's keep this in English – it's the whole point of our practice! Could you say that again in English?");
            r.put("off_task", true);
        }
        return r;
    }

    private ObjectNode ask(Provider provider, String model, ProviderKeys keys, String system, List<ChatMessage> conversation, double temperature) {
        List<ChatMessage> all = new ArrayList<>();
        all.add(ChatMessage.system(system));
        all.addAll(conversation);
        return llm.chatJson(provider, model, keys, all, temperature, false);
    }

    public static Provider provider(JsonNode settings) {
        return Provider.of(settings.path("provider").asText());
    }

    public static String model(JsonNode settings) {
        return switch (provider(settings)) {
            case CLAUDE -> settings.path("claudeChat").asText();
            case GROQ -> settings.path("groqChat").asText();
            case OPENAI -> settings.path("chat").asText();
        };
    }

    private String tutorName(PracticeSession s) {
        return catalog.tutor(s.getTutorId()).get("name").asText();
    }

    private void addMessage(PracticeSession s, String role, String content) {
        messages.save(new SessionMessage(s.getId(), messages.countBySessionId(s.getId()) + 1, role, content));
    }

    static JsonNode orNull(JsonNode node) {
        return node == null || node.isMissingNode() ? NullNode.getInstance() : node;
    }

    static double nonLatinShare(String s) {
        int letters = 0, nonLatin = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) continue;
            letters++;
            if (NON_LATIN.matcher(new String(Character.toChars(cp))).matches()) nonLatin++;
        }
        return letters == 0 ? 0 : (double) nonLatin / letters;
    }
}
