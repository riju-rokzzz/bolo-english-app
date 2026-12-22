package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.auth.User;
import com.boloenglish.auth.UserRepository;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.boloenglish.tutor.LevelRules.Assessment;
import com.boloenglish.tutor.LevelRules.Outcome;
import com.boloenglish.tutor.LevelRules.Thresholds;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * The learner's level: where it is stored, how it changes, and the check after every finished session that moves
 * the learner up when they have outgrown their level. The rules themselves are in {@link LevelRules}.
 */
@Service
public class LevelService {
    static final String DEFAULT_LEVEL = "B1";
    private static final String TRACK_GOAL = "a Proficient track";
    static final String GREET_REASON = "Greetings practice does not count towards your level.";

    private final UserRepository users;
    private final PracticeSessionRepository sessions;
    private final LevelChangeRepository changes;
    private final Catalog catalog;
    private final Json json;

    LevelService(UserRepository users, PracticeSessionRepository sessions, LevelChangeRepository changes, Catalog catalog, Json json) {
        this.users = users;
        this.sessions = sessions;
        this.changes = changes;
        this.catalog = catalog;
        this.json = json;
    }

    /** The learner's current level code; Intermediate until one was set. */
    public String levelOf(User user) {
        String level = user.getLevel();
        return level != null && catalog.hasLevel(level) ? level : DEFAULT_LEVEL;
    }

    /** Where the learner stands: their level, what comes next and how far along the streak towards it is. */
    public ObjectNode status(User user) {
        String level = levelOf(user);
        Thresholds t = thresholds();
        ObjectNode o = json.object();
        o.put("level", level);
        o.put("levelName", name(level));
        putGoal(o, level);
        o.put("streak", LevelRules.onLadder(level) ? Math.min(t.sessions(), streakBefore(user.getId(), level, null)) : 0);
        o.put("needed", t.sessions());
        return o;
    }

    /**
     * The learner (or an accepted level check) sets the level.
     *
     * @param body "level", and optionally "source": "placement" with the "sessionId" of that level check
     */
    public ObjectNode set(User user, JsonNode body) {
        String level = Json.text(body, "level", "");
        if (!catalog.hasLevel(level)) throw ApiException.badRequest("Unknown level.");
        User fresh = users.findById(user.getId()).orElse(user);
        String from = levelOf(fresh);
        if (!level.equals(fresh.getLevel())) {
            fresh.setLevel(level);
            users.save(fresh);
        }
        if (!level.equals(from)) {
            boolean placement = LevelChange.PLACEMENT.equals(Json.text(body, "source", ""));
            Long sessionId = placement && body.path("sessionId").isIntegralNumber()
                    ? sessions.findByIdAndUserId(body.get("sessionId").asLong(), fresh.getId()).map(PracticeSession::getId).orElse(null)
                    : null;
            changes.save(new LevelChange(fresh.getId(), from, level, placement ? LevelChange.PLACEMENT : LevelChange.MANUAL, sessionId, null));
        }
        return status(fresh);
    }

    /**
     * How a session that is about to be finished counts towards the next level. Nothing is written here. A session
     * that was finished before keeps the assessment it got then: its report can be rewritten, its decision cannot.
     *
     * @param turnData the stored records of the learner's turns in the session
     */
    ObjectNode evaluate(User user, PracticeSession s, ArrayNode turnData) {
        if (!s.isActive() && json.parseOrNull(s.getLevelJson()) instanceof ObjectNode stored) return stored;
        String userLevel = levelOf(users.findById(user.getId()).orElse(user));
        Thresholds t = thresholds();
        Assessment a = LevelRules.assess(turnData, t);
        boolean climbing = s.getLevel().equals(userLevel) && LevelRules.onLadder(userLevel);
        int streak = 0;
        if (climbing && a.counted()) streak = a.strong() ? streakBefore(user.getId(), userLevel, s.getId()) + 1 : 0;
        else if (climbing) streak = streakBefore(user.getId(), userLevel, s.getId());
        // a greetings practice is a few short lines per scene: too little to judge a level by, so it never counts
        boolean greet = s.isGreet();
        if (greet) streak = climbing ? streakBefore(user.getId(), userLevel, s.getId()) : 0;
        Outcome outcome = greet ? Outcome.NOT_COUNTED : LevelRules.outcome(s.getLevel(), userLevel, a, streak, t);

        ObjectNode o = json.object();
        o.put("level", s.getLevel());
        o.put("levelName", name(s.getLevel()));
        o.put("outcome", outcome.code());
        if (greet) o.put("practice", "greet");
        o.put("counted", !greet && a.counted());
        o.put("strong", !greet && a.strong());
        o.put("turns", a.turns());
        o.put("words", a.words());
        ObjectNode scores = o.putObject("scores");
        putNumber(scores, "grammar", a.grammar());
        putNumber(scores, "vocabulary", a.vocabulary());
        putNumber(scores, "coherence", a.coherence());
        putNumber(scores, "pronunciation", a.pronunciation());
        putNumber(scores, "fluency", a.fluency());
        putNumber(scores, "core", a.core());
        o.put("streak", Math.min(t.sessions(), streak));
        o.put("needed", t.sessions());
        putGoal(o, userLevel);
        ArrayNode reasons = o.putArray("reasons");
        if (greet) {
            reasons.add(GREET_REASON);
            return o;
        }
        switch (outcome) {
            case OTHER_LEVEL -> reasons.add("This session was practised at " + name(s.getLevel()) + ", not at your current level ("
                    + name(userLevel) + "), so it does not count towards moving up.");
            case TOP -> { }
            default -> a.reasons().forEach(reasons::add);
        }
        return o;
    }

    /** The decision in one or two sentences for the model that writes the report, so its advice agrees with it. */
    String promptNote(JsonNode progress) {
        String at = progress.path("levelName").asText(), goal = progress.path("nextName").asText("");
        String count = progress.path("streak").asInt() + " of " + progress.path("needed").asInt();
        StringBuilder why = new StringBuilder();
        for (JsonNode reason : progress.path("reasons")) why.append(' ').append(reason.asText());
        if ("greet".equals(progress.path("practice").asText()))
            return "No change of level: the learner stays at " + at + ". Greetings practice never counts towards moving up; say so in one short sentence and do not ask them to speak more.";
        return switch (progress.path("outcome").asText()) {
            case "promoted" -> "The learner is PROMOTED from " + at + " to " + goal + " after " + progress.path("needed").asInt()
                    + " strong sessions in a row. Congratulate them and say in a few words what " + goal + " will expect of them.";
            case "track_ready" -> "The learner has had " + progress.path("needed").asInt() + " strong sessions in a row at " + at
                    + " and is ready for a Proficient track. Recommend ONE of Business, Academic or Orator, whichever fits how they spoke in this session, and say why.";
            case "progress" -> "The learner stays at " + at + " for now. This was a strong session: " + count
                    + " strong sessions in a row needed to move up to " + goal + ". Encourage them to repeat it.";
            case "hold" -> "The learner stays at " + at + ". This session was not strong enough to count towards moving up:" + why
                    + " Say what to improve to get there. If the session was clearly too hard for them, you may suggest trying one level down.";
            case "not_counted" -> "The learner stays at " + at + ". This session does not count towards moving up:" + why
                    + " Ask them to speak more next time.";
            case "other_level" -> "No change of level:" + why;
            default -> "The learner is on a Proficient track, the highest there is; no change of level. Say what would make them even stronger on this track.";
        };
    }

    /**
     * Carries out the decision of {@link #evaluate} once the session and its report are saved.
     *
     * @param first whether the session was finished for the first time; a repeat changes nothing
     * @return the learner's standing afterwards
     */
    ObjectNode apply(User user, PracticeSession s, JsonNode progress, boolean first) {
        User fresh = users.findById(user.getId()).orElse(user);
        String to = progress.path("next").asText("");
        if (first && Outcome.PROMOTED.code().equals(progress.path("outcome").asText()) && catalog.hasLevel(to)) {
            String from = levelOf(fresh);
            fresh.setLevel(to);
            users.save(fresh);
            changes.save(new LevelChange(fresh.getId(), from, to, LevelChange.PROMOTION, s.getId(), json.write(progress)));
        }
        return status(fresh);
    }

    /**
     * Strong sessions in a row at this level since the learner's level last changed, newest first. Sessions with
     * too little speaking are passed over; a judged session that was not strong ends the row.
     *
     * @param except a session to leave out (the one being finished), or null
     */
    private int streakBefore(Long userId, String level, Long except) {
        Instant since = changes.findFirstByUserIdOrderByCreatedAtDescIdDesc(userId).map(LevelChange::getCreatedAt).orElse(Instant.EPOCH);
        int streak = 0;
        for (PracticeSession p : sessions.findTop30ByUserIdAndKindAndStatusAndLevelAndFinishedAtAfterOrderByFinishedAtDesc(
                userId, PracticeSession.PRACTICE, PracticeSession.FINISHED, level, since)) {
            if (p.getId().equals(except)) continue;
            JsonNode assessed = json.parseOrNull(p.getLevelJson());
            if (assessed == null || !assessed.path("counted").asBoolean()) continue;
            if (!assessed.path("strong").asBoolean()) break;
            streak++;
        }
        return streak;
    }

    private Thresholds thresholds() {
        return Thresholds.of(catalog.promotion());
    }

    private String name(String level) {
        return catalog.level(level).get("name").asText();
    }

    /** "next" is the level one step up; at the top of the ladder there is none, only the choice of a track. */
    private void putGoal(ObjectNode o, String level) {
        String next = LevelRules.next(level);
        if (next != null) o.put("next", next).put("nextName", name(next));
        else {
            o.putNull("next");
            if (LevelRules.onLadder(level)) o.put("nextName", TRACK_GOAL);
            else o.putNull("nextName");
        }
    }

    private static void putNumber(ObjectNode o, String field, Double value) {
        if (value == null) o.putNull(field);
        else o.put(field, value);
    }
}
