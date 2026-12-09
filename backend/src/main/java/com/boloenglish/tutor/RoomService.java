package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.ai.ChatMessage;
import com.boloenglish.ai.LlmClient;
import com.boloenglish.ai.ProviderKeys;
import com.boloenglish.auth.User;
import com.boloenglish.auth.UserRepository;
import com.boloenglish.auth.UserService;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.boloenglish.tutor.RoomRules.DebateStep;
import com.boloenglish.tutor.RoomRules.GdForm;
import com.boloenglish.tutor.RoomRules.Participant;
import com.boloenglish.tutor.RoomRules.Utterance;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

/**
 * Runs debates and group discussions: sessions in which the learner talks with one or several AI voices in a
 * fixed structure. {@link TutorService} hands these sessions over at the top of start, turn and finish; the
 * session view is added to every answer there.
 */
@Service
class RoomService {
    /** A beat is up to three lines, so a room needs a longer window than a one-to-one chat to cover the same time. */
    private static final int HISTORY_FOR_MODEL = 40;
    private static final String ENGLISH_ONLY = "\n\nCRITICAL: your previous draft contained non-English text. Rewrite: every spoken line must be in English only, Latin script only.";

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
    private final LevelService levels;

    RoomService(PracticeSessionRepository sessions, SessionMessageRepository messages, SessionTurnRepository turns,
                UserRepository users, UserService userService, Catalog catalog, PromptBuilder prompts,
                WeakTracker weakTracker, LlmClient llm, Json json, LevelService levels) {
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
        this.levels = levels;
    }

    /** The lines of one beat and the model's whole answer (which also carries the grading of a learner turn). */
    private record Beat(ObjectNode answer, List<Utterance> utterances) {}

    // ================= Starting =================

    /**
     * @param s   a new session with its owner, mode, level, tutor and options set, not saved yet
     * @param req the start request: "scenario" is a motion or topic id (anything else picks one at random),
     *            "side" is for | against | random in a debate
     */
    ObjectNode start(User user, PracticeSession s, JsonNode req, ProviderKeys keys) {
        boolean basicOnly = s.getLevel().equals("A1") || s.getLevel().equals("A2");
        String wanted = Json.text(req, "scenario", "");
        RoomState state;
        if (s.isDebate()) {
            JsonNode motion = catalog.motion(wanted);
            if (motion == null || (basicOnly && !motion.path("basic").asBoolean())) motion = random(catalog.motions(basicOnly));
            String side = Json.text(req, "side", "random");
            if (!side.equals("for") && !side.equals("against")) side = ThreadLocalRandom.current().nextBoolean() ? "for" : "against";
            state = RoomState.debate(motion.get("id").asText(), side, s.getTutorId());
            s.setScenario(state.motion());
        } else {
            JsonNode topic = catalog.gdTopic(wanted);
            if (topic == null || (basicOnly && !topic.path("basic").asBoolean())) topic = random(catalog.gdTopics(basicOnly));
            List<Participant> cast = RoomRules.pickParticipants(catalog.root().get("tutors"), s.getTutorId(), catalog.gdRoles());
            state = RoomState.gd(topic.get("id").asText(), s.getTutorId(), cast, Instant.now().plus(Duration.ofMinutes(catalog.gdMinutes())));
            s.setScenario(state.topic());
        }
        s.setTopic("Any topic");
        s.setRoomJson(json.write(state.node()));
        sessions.save(s);

        try {
            ObjectNode weak = weakTracker.load(user);
            weakTracker.decayForNewSession(weak);
            weakTracker.store(user, weak);
            users.save(user);

            String learner = RoomRules.firstName(user.getName());
            List<Utterance> opening;
            if (s.isDebate()) {
                DebateStep step = RoomRules.startDebateStep(state.side());
                ObjectNode r = ask(user, keys, prompts.debate(s, state, name(state.opponent()), learner, options(s), null, step),
                        conversation(s, state, learner, "(The debate begins now.)"));
                String reply = r.path("reply").asText("").trim();
                if (reply.isEmpty() || nonLatin(reply)) reply = debateOpening(state, learner);
                opening = List.of(new Utterance(state.opponent(), reply));
                store(s, state, opening, false);
            } else {
                opening = gdBeat(user, s, state, keys, learner, GdForm.MODERATOR_OPEN, false, false, "(The discussion begins now.)").utterances();
            }
            save(s, state);

            ObjectNode out = json.object();
            out.put("reply", opening.get(0).text());
            out.set("utterances", utterancesJson(opening));
            out.set("focus", weakTracker.focusView(weak));
            return out;
        } catch (RuntimeException e) {
            // nothing was said yet (a missing key, a provider error): do not leave an empty session behind
            messages.deleteBySessionId(s.getId());
            sessions.delete(s);
            throw e;
        }
    }

    private static JsonNode random(List<JsonNode> items) {
        return items.get(ThreadLocalRandom.current().nextInt(items.size()));
    }

    /** The opponent's first words when the model gave none: enough to get the debate going. */
    private String debateOpening(RoomState state, String learner) {
        String motion = catalog.motion(state.motion()).get("text").asText();
        return "for".equals(state.side())
                ? "Welcome, " + learner + ". Today's motion is: " + motion + ". I will argue against it. Please begin with your opening speech."
                : "Welcome, " + learner + ". Today's motion is: " + motion + ". I will argue for it, and I believe the case is clear. Please give your opening speech against the motion.";
    }

    // ================= A learner turn =================

    ObjectNode turn(User user, PracticeSession s, String text, JsonNode extra, JsonNode body, ProviderKeys keys) {
        RoomState state = state(s);
        if (state.finished())
            throw ApiException.badRequest(s.isDebate() ? "The debate is over. Press Finish & report for the verdict."
                    : "The discussion is over. Press Finish & report for your scorecard.");
        String learner = RoomRules.firstName(user.getName());
        s.setLastDeliveryJson(extra.path("delivery").isObject() ? json.write(extra.get("delivery")) : null);

        ObjectNode turn;
        Beat beat;
        if (s.isDebate()) {
            int round = state.round();
            addMessage(s, "user", text, null);
            DebateStep step = RoomRules.nextDebateStep(state.side(), round);
            ObjectNode r = ask(user, keys, prompts.debate(s, state, name(state.opponent()), learner, options(s), delivery(s), step),
                    conversation(s, state, learner, null));
            String reply = r.path("reply").asText("").trim();
            if (nonLatin(reply)) {
                reply = "Let's keep this debate in English. Please make that speech again in English.";
                r.put("off_task", true);
            } else if (reply.isEmpty()) {
                reply = step == DebateStep.SIGN_OFF ? "Thank you for the debate, " + learner + "." : "Thank you. Over to you for your next speech.";
            }
            r.put("reply", reply);
            beat = new Beat(r, List.of(new Utterance(state.opponent(), reply)));
            store(s, state, beat.utterances(), false);

            turn = TutorService.turnRecord(json, text, r, extra);
            turn.put("debate_round", round);
            turn.put("debate_phase", RoomRules.debatePhase(round));
            turn.set("argument", TutorService.orNull(r.path("argument")));
            // a speech that was not one (a question, another language) is made again: the round stays
            if (!r.path("off_task").asBoolean(false)) {
                state.setRound(round + 1);
                if (round + 1 >= RoomRules.LEARNER_SPEECHES) state.setFinished(true);
            }
        } else {
            boolean cutIn = applyHeard(s, state, body);
            boolean summaryTurn = RoomState.SUMMARY.equals(state.phase());
            boolean invitedEntry = state.invited();
            addMessage(s, "user", text, null);
            if (!summaryTurn) state.countEntry(invitedEntry);
            state.setInvited(false);
            state.setSilentBeats(0);

            GdForm form;
            if (summaryTurn) {
                state.setSummaryGiven(true);
                form = GdForm.MODERATOR_CLOSE;
            } else if (RoomRules.gdShouldSummarise(state, Instant.now(), catalog.gdMaxBeats())) form = GdForm.SUMMARY_REQUEST;
            else form = GdForm.BEAT_AFTER_LEARNER;
            beat = gdBeat(user, s, state, keys, learner, form, true, cutIn, null);

            ObjectNode r = beat.answer();
            r.put("reply", joined(beat.utterances()));
            turn = TutorService.turnRecord(json, text, r, extra);
            turn.set("room_move", TutorService.orNull(r.path("room_move")));
            turn.put("invited_entry", invitedEntry && !summaryTurn);
            if (summaryTurn) turn.put("summary_turn", true);
        }
        turn.set("skills", TutorService.orNull(beat.answer().path("skills")));
        turns.save(new SessionTurn(s.getId(), turns.countBySessionId(s.getId()) + 1, json.write(turn)));

        // mistakes made here count towards the learner's weak points like anywhere else; there is no drill
        User fresh = users.findById(user.getId()).orElse(user);
        ObjectNode weak = weakTracker.load(fresh);
        weakTracker.update(weak, beat.answer(), extra, null, text);
        weakTracker.store(fresh, weak);
        users.save(fresh);
        save(s, state);

        ObjectNode out = json.object();
        out.put("reply", joined(beat.utterances()));
        out.set("utterances", utterancesJson(beat.utterances()));
        out.set("feedback", beat.answer());
        out.set("turn", turn);
        out.put("nonEnglish", TutorService.nonLatinShare(text) > 0.3);
        out.putArray("drillMissed");
        out.set("focus", weakTracker.focusView(weak));
        return out;
    }

    // ================= A beat the learner sat out =================

    /** The discussion moves on without the learner: they stayed silent after a beat, or pressed Pass. */
    ObjectNode advance(User user, PracticeSession s, JsonNode body, ProviderKeys keys) {
        if (!s.isGd()) throw ApiException.badRequest("Only a group discussion can move on without you.");
        if (!s.isActive()) throw ApiException.badRequest("This session has ended. Start a new one.");
        RoomState state = state(s);
        if (state.finished()) throw ApiException.badRequest("The discussion is over. Press Finish & report for your scorecard.");
        String learner = RoomRules.firstName(user.getName());
        applyHeard(s, state, body);

        GdForm form;
        String cue;
        if (RoomState.SUMMARY.equals(state.phase())) {
            state.setSummaryGiven(false);
            form = GdForm.MODERATOR_CLOSE;
            cue = "(The learner did not give a summary. The moderator closes the discussion.)";
        } else {
            state.setSilentBeats(state.silentBeats() + 1);
            if (RoomRules.gdShouldSummarise(state, Instant.now(), catalog.gdMaxBeats())) {
                form = GdForm.SUMMARY_REQUEST;
                cue = "(Time is up.)";
            } else {
                // every second beat without the learner, somebody asks them in by name
                form = state.silentBeats() % 2 == 0 ? GdForm.BEAT_INVITE : GdForm.BEAT_SILENT;
                cue = "(The learner stays silent. The discussion continues.)";
            }
        }
        Beat beat = gdBeat(user, s, state, keys, learner, form, false, false, cue);
        save(s, state);

        ObjectNode out = json.object();
        out.put("reply", joined(beat.utterances()));
        out.set("utterances", utterancesJson(beat.utterances()));
        return out;
    }

    // ================= Group discussion beats =================

    /**
     * One model call of a group discussion, turned into stored lines; moves the state on (beat count, phase,
     * whether the learner was invited).
     *
     * @param graded whether the learner has just spoken, so the same call grades their turn
     * @param cue    an instruction for this call only, when the learner did not speak; it is not stored
     */
    private Beat gdBeat(User user, PracticeSession s, RoomState state, ProviderKeys keys, String learner, GdForm form,
                        boolean graded, boolean cutIn, String cue) {
        boolean moderatorOnly = form == GdForm.MODERATOR_OPEN || form == GdForm.SUMMARY_REQUEST || form == GdForm.MODERATOR_CLOSE;
        long minutesLeft = Duration.between(Instant.now(), state.endsAt()).toMinutes();
        ObjectNode r = ask(user, keys, prompts.gd(s, state, learner, options(s), graded ? delivery(s) : null, form, graded, cutIn, minutesLeft),
                conversation(s, state, learner, cue));

        Set<String> allowed = new HashSet<>();
        if (moderatorOnly) allowed.add(state.moderator());
        else state.participants().forEach(p -> allowed.add(p.id()));
        List<Utterance> lines = RoomRules.sanitizeBeat(r.get("utterances"), allowed, moderatorOnly ? 1 : RoomRules.MAX_BEAT);
        lines.removeIf(u -> nonLatin(u.text()));

        boolean invites = form == GdForm.BEAT_INVITE || r.path("invites_learner").asBoolean(false);
        if (lines.isEmpty()) {
            if (moderatorOnly) lines.add(new Utterance(state.moderator(), moderatorLine(form, state, learner)));
            else {
                lines.add(RoomRules.fallbackLine(RoomRules.quietest(state.participants(), messages.findBySessionIdOrderBySeqAsc(s.getId())), learner));
                invites = true;
            }
        }
        store(s, state, lines, !moderatorOnly);

        switch (form) {
            case MODERATOR_OPEN -> state.setInvited(false);
            case SUMMARY_REQUEST -> {
                state.setPhase(RoomState.SUMMARY);
                state.setInvited(false);
            }
            case MODERATOR_CLOSE -> state.setPhase(RoomState.DONE);
            default -> {
                state.setBeats(state.beats() + 1);
                state.setInvited(invites);
            }
        }
        return new Beat(r, lines);
    }

    /** What the moderator says when the model gave nothing usable. */
    private String moderatorLine(GdForm form, RoomState state, String learner) {
        return switch (form) {
            case MODERATOR_OPEN -> "Welcome, everyone. Today's topic is: " + catalog.gdTopic(state.topic()).get("text").asText()
                    + " You have " + catalog.gdMinutes() + " minutes. Whoever is ready may begin.";
            case SUMMARY_REQUEST -> "Time's up. " + learner + ", could you summarise the discussion for us?";
            default -> "Thank you, everyone. That brings our discussion to a close.";
        };
    }

    /**
     * The learner spoke (or passed) while the previous beat was still playing: lines they never heard are dropped
     * from the conversation, and a line that was cut off is marked. Only a group discussion beat can be cut short.
     *
     * @return whether the learner cut somebody off
     */
    private boolean applyHeard(PracticeSession s, RoomState state, JsonNode body) {
        List<Integer> lastBeat = state.lastBeat();
        state.setLastBeat(List.of());
        Integer heard = body.path("heard").isInt() ? body.get("heard").asInt() : null;
        RoomRules.HeardPlan plan = RoomRules.heardPlan(lastBeat, heard, body.path("cut").asBoolean(false));
        if (!plan.delete().isEmpty()) messages.deleteBySessionIdAndSeqIn(s.getId(), plan.delete());
        if (plan.cutSeq() == 0) return false;
        for (SessionMessage m : messages.findBySessionIdAndSeqIn(s.getId(), List.of(plan.cutSeq()))) {
            m.setContent(m.getContent() + " —");
            messages.save(m);
        }
        return true;
    }

    // ================= Finishing =================

    ObjectNode finish(User user, PracticeSession s, ProviderKeys keys) {
        List<SessionTurn> graded = turns.findBySessionIdOrderBySeqAsc(s.getId());
        if (graded.isEmpty()) throw ApiException.badRequest("Say something first!");
        RoomState state = state(s);
        String learner = RoomRules.firstName(user.getName());

        List<SessionMessage> all = messages.findBySessionIdOrderBySeqAsc(s.getId());
        StringBuilder transcript = new StringBuilder();
        for (SessionMessage m : all) transcript.append(label(m, state, learner)).append(": ").append(m.getContent()).append('\n');
        ArrayNode turnData = json.array();
        graded.forEach(t -> turnData.add(json.parseObject(t.getDataJson())));
        ObjectNode talk = RoomRules.talkStats(all, state);
        ObjectNode weak = weakTracker.load(users.findById(user.getId()).orElse(user));
        List<String> improved = weakTracker.improvedList(weak);
        boolean first = s.isActive();
        ObjectNode progress = levels.evaluate(user, s, turnData);

        ObjectNode settings = userService.settings(user);
        ObjectNode report = llm.chatJson(TutorService.provider(settings), TutorService.model(settings), keys, List.of(
                ChatMessage.system(prompts.roomSummary(s, options(s), state)),
                ChatMessage.user("Transcript:\n" + transcript + "\nPer-turn data:\n" + json.pretty(turnData)
                        + "\n\nTALK STATISTICS (counted by the system, words and entries): " + json.write(talk)
                        + "\n\nWeakness tracker (recency-weighted counts): " + json.write(weakTracker.summaryCounts(weak))
                        + "\nImproved this session: " + (improved.isEmpty() ? "none" : String.join(", ", improved))
                        + "\n\nLEVEL DECISION (made by the system from the scores; final): " + levels.promptNote(progress))), 0.4, false);
        // the numbers are the system's own count, whatever the model wrote
        report.set("talk", talk);

        s.setReportJson(json.write(report));
        s.setLevelJson(json.write(progress));
        s.setStatus(PracticeSession.FINISHED);
        s.setFinishedAt(Instant.now());
        sessions.save(s);
        ObjectNode out = json.object();
        out.set("report", report);
        out.set("turns", turnData);
        out.set("progress", progress);
        out.set("level", levels.apply(user, s, progress, first));
        return out;
    }

    // ================= Reading =================

    /** The part of the session view that describes the room: who is in it and where it stands. */
    ObjectNode view(PracticeSession s) {
        RoomState state = state(s);
        ObjectNode room = json.object();
        room.put("type", s.isDebate() ? RoomState.DEBATE : RoomState.GD);
        ArrayNode cast = json.array();
        if (s.isDebate()) {
            JsonNode motion = catalog.motion(state.motion());
            String phase = state.finished() ? RoomState.DONE : RoomRules.debatePhase(state.round());
            room.put("title", motion == null ? state.motion() : motion.get("text").asText());
            room.put("side", state.side());
            room.put("round", state.round());
            room.put("phase", phase);
            if (!state.finished()) room.put("timeLimit", catalog.debateTimeLimit(phase));
            cast.addObject().put("id", state.opponent()).put("role", "opponent");
        } else {
            JsonNode topic = catalog.gdTopic(state.topic());
            room.put("title", topic == null ? state.topic() : topic.get("text").asText());
            room.put("phase", state.phase());
            room.put("endsAt", state.endsAt().toString());
            room.put("moderator", state.moderator());
            state.participants().forEach(p -> cast.addObject().put("id", p.id()).put("role", p.role()));
        }
        room.set("participants", cast);
        room.put("finished", state.finished());
        return room;
    }

    // ================= Helpers =================

    private RoomState state(PracticeSession s) {
        return new RoomState(json.parseObject(s.getRoomJson()));
    }

    private void save(PracticeSession s, RoomState state) {
        s.setRoomJson(json.write(state.node()));
        sessions.save(s);
    }

    private JsonNode options(PracticeSession s) {
        return json.parseObject(s.getOptionsJson());
    }

    private JsonNode delivery(PracticeSession s) {
        return json.parseOrNull(s.getLastDeliveryJson());
    }

    private String name(String tutorId) {
        return catalog.tutor(tutorId).get("name").asText();
    }

    private SessionMessage addMessage(PracticeSession s, String role, String content, String speaker) {
        return messages.save(new SessionMessage(s.getId(), messages.countBySessionId(s.getId()) + 1, role, content, speaker));
    }

    /**
     * Stores the lines of a beat.
     *
     * @param trimmable whether the lines may be dropped again when the learner speaks before hearing them
     */
    private void store(PracticeSession s, RoomState state, List<Utterance> lines, boolean trimmable) {
        List<Integer> seqs = new ArrayList<>();
        for (Utterance u : lines) seqs.add(addMessage(s, "assistant", u.text(), u.speaker()).getSeq());
        state.setLastBeat(trimmable ? seqs : List.of());
    }

    /** "Meera (dominator)", "Asha (learner)": who said a line, as the model and the report see it. */
    private String label(SessionMessage m, RoomState state, String learner) {
        if (m.getRole().equals("user")) return learner + " (learner)";
        String speaker = m.getSpeaker() == null ? state.moderator() : m.getSpeaker();
        String role = "moderator";
        if (state.isDebate()) role = "opponent";
        else for (Participant p : state.participants()) if (p.id().equals(speaker)) role = p.role();
        return name(speaker) + " (" + role + ")";
    }

    /**
     * The conversation so far with every line marked with its speaker, so the model can tell the voices apart.
     *
     * @param cue an instruction for this call only, or null when the learner's own line is the last one
     */
    private List<ChatMessage> conversation(PracticeSession s, RoomState state, String learner, String cue) {
        List<SessionMessage> history = messages.findBySessionIdOrderBySeqAsc(s.getId());
        List<ChatMessage> conversation = new ArrayList<>();
        for (SessionMessage m : history.subList(Math.max(0, history.size() - HISTORY_FOR_MODEL), history.size()))
            conversation.add(new ChatMessage(m.getRole(), label(m, state, learner) + ": " + m.getContent(), null));
        if (cue != null) conversation.add(ChatMessage.user(cue));
        return conversation;
    }

    /** One model answer; asked a second time when any spoken line came back in another script. */
    private ObjectNode ask(User user, ProviderKeys keys, String system, List<ChatMessage> conversation) {
        ObjectNode settings = userService.settings(user);
        ObjectNode r = call(settings, keys, system, conversation);
        if (nonLatin(spoken(r))) r = call(settings, keys, system + ENGLISH_ONLY, conversation);
        return r;
    }

    private ObjectNode call(JsonNode settings, ProviderKeys keys, String system, List<ChatMessage> conversation) {
        List<ChatMessage> all = new ArrayList<>();
        all.add(ChatMessage.system(system));
        all.addAll(conversation);
        return llm.chatJson(TutorService.provider(settings), TutorService.model(settings), keys, all, 0.8, false);
    }

    private static String spoken(JsonNode r) {
        StringBuilder text = new StringBuilder(r.path("reply").asText(""));
        for (JsonNode u : r.path("utterances")) text.append(' ').append(u.path("text").asText(""));
        return text.toString();
    }

    private static boolean nonLatin(String text) {
        return TutorService.NON_LATIN.matcher(text).find();
    }

    private static String joined(List<Utterance> lines) {
        StringBuilder text = new StringBuilder();
        for (Utterance u : lines) text.append(text.isEmpty() ? "" : " ").append(u.text());
        return text.toString();
    }

    private ArrayNode utterancesJson(List<Utterance> lines) {
        ArrayNode list = json.array();
        for (Utterance u : lines) list.addObject().put("speaker", u.speaker()).put("text", u.text());
        return list;
    }
}
