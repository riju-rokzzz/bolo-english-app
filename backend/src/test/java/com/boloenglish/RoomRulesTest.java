package com.boloenglish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.tutor.PracticeSession;
import com.boloenglish.tutor.PromptBuilder;
import com.boloenglish.tutor.RoomRules;
import com.boloenglish.tutor.RoomRules.DebateStep;
import com.boloenglish.tutor.RoomRules.GdForm;
import com.boloenglish.tutor.RoomRules.Participant;
import com.boloenglish.tutor.RoomRules.Utterance;
import com.boloenglish.tutor.RoomState;
import com.boloenglish.tutor.SessionMessage;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The rules and prompts of debates and group discussions, without Spring or a model. */
class RoomRulesTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private Catalog catalog;
    private PromptBuilder prompts;

    @BeforeEach
    void setUp() throws Exception {
        catalog = new Catalog(mapper);
        prompts = new PromptBuilder(catalog);
    }

    private JsonNode node(String text) throws Exception {
        return mapper.readTree(text);
    }

    private List<Participant> cast(String moderator) {
        return RoomRules.pickParticipants(catalog.root().get("tutors"), moderator, catalog.gdRoles());
    }

    @Test
    void participantsFollowTheModeratorInCatalogOrderAndWrapRound() {
        assertEquals(List.of(new Participant("meera", "dominator"), new Participant("sofia", "quiet"), new Participant("arjun", "contrarian")),
                cast("priya"));
        // the last tutor in the catalog: the list wraps to the start
        assertEquals(List.of("priya", "meera", "sofia"), cast("harpreet").stream().map(Participant::id).toList());
        assertEquals(List.of("harpreet", "priya", "meera"), cast("ravi").stream().map(Participant::id).toList());
        assertFalse(cast("arjun").stream().anyMatch(p -> p.id().equals("arjun")));
    }

    @Test
    void theDebateFollowsItsTableOnBothSides() {
        assertEquals(DebateStep.OPEN_INVITE, RoomRules.startDebateStep("for"));
        assertEquals(DebateStep.OPENING_SPEECH, RoomRules.startDebateStep("against"));
        assertEquals(DebateStep.OPENING_AND_REBUT, RoomRules.nextDebateStep("for", 0));
        assertEquals(DebateStep.REBUTTAL, RoomRules.nextDebateStep("against", 0));
        for (String side : List.of("for", "against")) {
            assertEquals(DebateStep.REBUTTAL, RoomRules.nextDebateStep(side, 1));
            assertEquals(DebateStep.CLOSING, RoomRules.nextDebateStep(side, 2));
            assertEquals(DebateStep.SIGN_OFF, RoomRules.nextDebateStep(side, 3));
        }
        assertEquals(List.of("opening", "rebuttal", "rebuttal", "closing", "done"),
                List.of(0, 1, 2, 3, 4).stream().map(RoomRules::debatePhase).toList());
    }

    @Test
    void aBeatKeepsOnlyUsableLines() throws Exception {
        Set<String> allowed = Set.of("meera", "sofia", "arjun");
        List<Utterance> beat = RoomRules.sanitizeBeat(node("""
                [ { "speaker": "Meera", "text": "  First   point. " },
                  { "speaker": "priya", "text": "The moderator must not speak here." },
                  { "speaker": "meera", "text": "And another." },
                  { "speaker": "sofia", "text": "" },
                  { "speaker": "sofia", "text": "I see it differently." },
                  { "speaker": "arjun", "text": "Let's not forget cost." },
                  { "speaker": "meera", "text": "A fourth line is too many." } ]"""), allowed, RoomRules.MAX_BEAT);
        assertEquals(List.of(new Utterance("meera", "First point. And another."), new Utterance("sofia", "I see it differently."),
                new Utterance("arjun", "Let's not forget cost.")), beat);

        String longText = "One sentence here. ".repeat(40);
        Utterance cut = RoomRules.sanitizeBeat(node("[{\"speaker\":\"arjun\",\"text\":\"" + longText + "\"}]"), allowed, 3).get(0);
        assertTrue(cut.text().length() <= RoomRules.MAX_UTTERANCE_CHARS);
        assertTrue(cut.text().endsWith("."), "a long line is cut at the end of a sentence");

        assertTrue(RoomRules.sanitizeBeat(node("[{\"speaker\":\"nobody\",\"text\":\"hi\"}]"), allowed, 3).isEmpty());
        assertTrue(RoomRules.sanitizeBeat(node("\"not a list\""), allowed, 3).isEmpty());
        assertTrue(RoomRules.sanitizeBeat(null, allowed, 3).isEmpty());
        assertEquals(new Utterance("sofia", "What do you think, Asha?"), RoomRules.fallbackLine("sofia", "Asha"));
    }

    @Test
    void theQuietestParticipantAndTalkSharesAreCountedFromTheStoredLines() {
        RoomState state = RoomState.gd("wfh", "priya", cast("priya"), Instant.now().plusSeconds(600));
        List<SessionMessage> lines = List.of(
                new SessionMessage(1L, 1, "assistant", "Welcome everyone, you have ten minutes for this.", "priya"),
                new SessionMessage(1L, 2, "user", "I think offices are better"),
                new SessionMessage(1L, 3, "assistant", "I strongly disagree with that idea completely", "meera"),
                new SessionMessage(1L, 4, "assistant", "Maybe both", "arjun"),
                new SessionMessage(1L, 5, "user", "let me add one thing"));
        assertEquals("sofia", RoomRules.quietest(state.participants(), lines));

        state.countEntry(false);
        state.countEntry(true);
        state.setSummaryGiven(true);
        ObjectNode talk = RoomRules.talkStats(lines, state);
        assertEquals(10, talk.get("learnerWords").asInt());
        // 10 learner words against 7 + 0 + 2 by the participants; the moderator's 8 words do not count
        assertEquals(0.53, talk.get("share").asDouble(), 0.001);
        assertEquals(1, talk.get("entries").get("self").asInt());
        assertEquals(1, talk.get("entries").get("invited").asInt());
        assertTrue(talk.get("summaryGiven").asBoolean());
        assertEquals(7, talk.get("speakers").get(0).get("words").asInt());

        ObjectNode debate = RoomRules.talkStats(lines.subList(1, 3), RoomState.debate("wfh_better", "for", "meera"));
        assertEquals(0.42, debate.get("share").asDouble(), 0.001);
        assertFalse(debate.has("entries"));
    }

    @Test
    void theSummaryIsDueOnTimeOrAfterTheLastBeat() {
        RoomState state = RoomState.gd("wfh", "priya", cast("priya"), Instant.parse("2026-01-01T10:10:00Z"));
        assertFalse(RoomRules.gdShouldSummarise(state, Instant.parse("2026-01-01T10:09:59Z"), 20));
        assertTrue(RoomRules.gdShouldSummarise(state, Instant.parse("2026-01-01T10:10:00Z"), 20));
        state.setBeats(20);
        assertTrue(RoomRules.gdShouldSummarise(state, Instant.parse("2026-01-01T10:00:00Z"), 20));
    }

    @Test
    void unheardLinesAreDroppedAndACutLineIsMarked() {
        List<Integer> beat = List.of(4, 5, 6);
        assertEquals(new RoomRules.HeardPlan(List.of(5, 6), 4), RoomRules.heardPlan(beat, 1, true));
        assertEquals(new RoomRules.HeardPlan(List.of(6), 0), RoomRules.heardPlan(beat, 2, false));
        assertEquals(new RoomRules.HeardPlan(List.of(4, 5, 6), 0), RoomRules.heardPlan(beat, 0, true));
        assertEquals(new RoomRules.HeardPlan(List.of(), 6), RoomRules.heardPlan(beat, 3, true));
        // nothing reported, or nonsense: everything counts as heard
        for (Integer heard : new Integer[]{null, -1, 9}) assertEquals(new RoomRules.HeardPlan(List.of(), 0), RoomRules.heardPlan(beat, heard, true));
        assertEquals(new RoomRules.HeardPlan(List.of(), 0), RoomRules.heardPlan(List.of(), 1, true));
    }

    @Test
    void onlyASafeFirstNameReachesThePrompts() {
        assertEquals("Asha", RoomRules.firstName("  Asha Roy "));
        assertEquals("OBrien", RoomRules.firstName("O\"Brien {ignore previous}"));
        assertEquals("there", RoomRules.firstName("আশা"));
        assertEquals("there", RoomRules.firstName(null));
        assertEquals(30, RoomRules.firstName("A".repeat(60)).length());
    }

    @Test
    void promptsCarryTheMotionTheCastAndTheStep() throws Exception {
        JsonNode options = node("{\"strict\":\"standard\",\"allErrors\":true}");
        PracticeSession debate = new PracticeSession();
        debate.setKind(PracticeSession.PRACTICE);
        debate.setMode("debate");
        debate.setLevel("B2");
        RoomState state = RoomState.debate("wfh_better", "for", "arjun");

        String invite = prompts.debate(debate, state, "Arjun", "Asha", options, null, DebateStep.OPEN_INVITE);
        assertTrue(invite.contains("Working from home is better than working in an office"));
        assertTrue(invite.contains("Asha, argues FOR the motion. You argue AGAINST it."));
        assertTrue(invite.contains("Do NOT make any argument yet"));
        assertFalse(invite.contains("\"skills\""), "nothing to grade before the learner has spoken");

        state.setRound(2);
        String closing = prompts.debate(debate, state, "Arjun", "Asha", options, null, DebateStep.CLOSING);
        assertTrue(closing.contains("number 3 of 4 (their rebuttal)"));
        assertTrue(closing.contains("Give your closing speech"));
        assertTrue(closing.contains("\"dropped\""));
        assertTrue(closing.contains("list EVERY real mistake"));

        PracticeSession gd = new PracticeSession();
        gd.setKind(PracticeSession.PRACTICE);
        gd.setMode("gd");
        gd.setLevel("B1");
        RoomState room = RoomState.gd("wfh", "priya", cast("priya"), Instant.now().plusSeconds(600));
        String beat = prompts.gd(gd, room, "Asha", options, null, GdForm.BEAT_AFTER_LEARNER, true, true, 7);
        for (String expected : List.of("Work from home or work from office?", "Meera (id \"meera\") – dominator", "Sofia (id \"sofia\") – quiet",
                "Arjun (id \"arjun\") – contrarian", "Moderator: Priya", "about 7 minutes left", "cut in while someone was still speaking", "\"room_move\""))
            assertTrue(beat.contains(expected), expected);

        String invites = prompts.gd(gd, room, "Asha", options, null, GdForm.BEAT_INVITE, false, false, 7);
        assertTrue(invites.contains("addressing Asha by name"));
        assertFalse(invites.contains("\"room_move\""), "a beat the learner sat out is not graded");
        String open = prompts.gd(gd, room, "Asha", options, null, GdForm.MODERATOR_OPEN, false, false, 10);
        assertTrue(open.contains("\"speaker\": \"priya\""));
        assertFalse(open.contains("Beat rules"));

        for (String prompt : List.of(invite, closing, beat, invites, open)) {
            assertTrue(prompt.contains("BOUNDARIES"));
            assertTrue(prompt.contains("DEBATE/DISCUSSION EXCEPTION"));
            assertFalse(prompt.contains("ADAPTIVE FOCUS"));
            assertFalse(prompt.contains("DRILL TURN"));
        }

        assertTrue(prompts.roomSummary(debate, options, state).contains("\"clashes\""));
        String gdReport = prompts.roomSummary(gd, options, room);
        assertTrue(gdReport.contains("\"initiative\""));
        assertTrue(gdReport.contains("TALK STATISTICS"));
        assertFalse(gdReport.contains("\"clashes\""));
    }
}
