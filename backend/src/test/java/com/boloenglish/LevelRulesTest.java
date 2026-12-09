package com.boloenglish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.tutor.LevelRules;
import com.boloenglish.tutor.LevelRules.Assessment;
import com.boloenglish.tutor.LevelRules.Outcome;
import com.boloenglish.tutor.LevelRules.Thresholds;
import org.junit.jupiter.api.Test;

class LevelRulesTest {
    private static final Thresholds T = new Thresholds(3, 4, 60, 8, 7, 6);
    private static final String SPEECH = "I think that working from home saves a lot of time and money for most people today";
    private final ObjectMapper mapper = new ObjectMapper();

    /** A session of {@code n} turns that all got the same grades; a null grade was not measured. */
    private ArrayNode turns(int n, String text, Integer grammar, Integer vocabulary, Integer coherence, Integer pronunciation, Integer fluency) {
        ArrayNode turns = mapper.createArrayNode();
        for (int i = 0; i < n; i++) {
            ObjectNode turn = turns.addObject();
            turn.put("text", text);
            ObjectNode grades = turn.putObject("grades");
            grades.put("grammar", grammar).put("vocabulary", vocabulary).put("coherence", coherence);
            grades.put("pronunciation", pronunciation).put("fluency", fluency);
        }
        return turns;
    }

    @Test
    void theLadderEndsAtAdvancedAndTracksAreNotOnIt() {
        assertEquals("A2", LevelRules.next("A1"));
        assertEquals("C1", LevelRules.next("B2"));
        assertNull(LevelRules.next("C1"));
        assertNull(LevelRules.next("BUS"));
        assertTrue(LevelRules.onLadder("C1"));
        assertFalse(LevelRules.onLadder("ORA"));
    }

    @Test
    void aSessionWithTooLittleSpeakingIsNotJudged() {
        Assessment fewTurns = LevelRules.assess(turns(3, SPEECH, 9, 9, 9, null, null), T);
        assertFalse(fewTurns.counted());
        assertFalse(fewTurns.strong());
        assertTrue(fewTurns.reasons().get(0).contains("3 answers and 51 words"));

        Assessment fewWords = LevelRules.assess(turns(6, "Yes I agree", 9, 9, 9, null, null), T);
        assertFalse(fewWords.counted());
        assertEquals(18, fewWords.words());

        Assessment ungraded = LevelRules.assess(turns(6, SPEECH, null, 9, 9, null, null), T);
        assertFalse(ungraded.counted());
    }

    @Test
    void aStrongSessionIsClearlyAboveTheLevelInEveryAspect() {
        Assessment strong = LevelRules.assess(turns(4, SPEECH, 8, 9, 8, null, null), T);
        assertTrue(strong.counted());
        assertTrue(strong.strong());
        assertEquals(8.3, strong.core());
        assertNull(strong.fluency());
        assertEquals(1, strong.reasons().size());

        // delivery that was measured has to hold up too; delivery that was not measured does not block
        assertTrue(LevelRules.assess(turns(4, SPEECH, 9, 9, 9, 6, 6), T).strong());
        Assessment mumbled = LevelRules.assess(turns(4, SPEECH, 9, 9, 9, 5, 7), T);
        assertFalse(mumbled.strong());
        assertEquals("Pronunciation averaged 5/10 – 6 or more is needed.", mumbled.reasons().get(0));
    }

    @Test
    void aWeakSessionSaysWhatHeldItBack() {
        Assessment lowAverage = LevelRules.assess(turns(4, SPEECH, 7, 8, 8, null, null), T);
        assertTrue(lowAverage.counted());
        assertFalse(lowAverage.strong());
        assertEquals(7.7, lowAverage.core());
        assertTrue(lowAverage.reasons().get(0).contains("averaged 7.7/10 – 8 or more"));

        // a high average does not hide one weak aspect
        Assessment oneWeak = LevelRules.assess(turns(4, SPEECH, 6, 10, 10, null, null), T);
        assertFalse(oneWeak.strong());
        assertEquals("Grammar averaged 6/10 – 7 or more is needed.", oneWeak.reasons().get(0));
    }

    @Test
    void theOutcomeFollowsTheStreakAndTheLadder() {
        Assessment strong = LevelRules.assess(turns(4, SPEECH, 9, 9, 9, null, null), T);
        Assessment weak = LevelRules.assess(turns(4, SPEECH, 5, 5, 5, null, null), T);
        Assessment shortOne = LevelRules.assess(turns(1, SPEECH, 9, 9, 9, null, null), T);

        assertEquals(Outcome.OTHER_LEVEL, LevelRules.outcome("B2", "B1", strong, 3, T));
        assertEquals(Outcome.TOP, LevelRules.outcome("BUS", "BUS", strong, 3, T));
        assertEquals(Outcome.NOT_COUNTED, LevelRules.outcome("B1", "B1", shortOne, 2, T));
        assertEquals(Outcome.HOLD, LevelRules.outcome("B1", "B1", weak, 0, T));
        assertEquals(Outcome.PROGRESS, LevelRules.outcome("B1", "B1", strong, 2, T));
        assertEquals(Outcome.PROMOTED, LevelRules.outcome("B1", "B1", strong, 3, T));
        assertEquals(Outcome.TRACK_READY, LevelRules.outcome("C1", "C1", strong, 3, T));
        assertEquals("track_ready", Outcome.TRACK_READY.code());
    }
}
