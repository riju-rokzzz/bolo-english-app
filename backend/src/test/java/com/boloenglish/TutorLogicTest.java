package com.boloenglish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.auth.User;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.Json;
import com.boloenglish.tutor.PracticeSession;
import com.boloenglish.tutor.PromptBuilder;
import com.boloenglish.tutor.WeakTracker;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The tutor's own logic, without Spring or a model: the weak-point tracker and the prompts. */
class TutorLogicTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Json json = new Json(mapper);
    private WeakTracker tracker;
    private PromptBuilder prompts;

    @BeforeEach
    void setUp() throws Exception {
        tracker = new WeakTracker(json);
        prompts = new PromptBuilder(new Catalog(mapper));
    }

    private ObjectNode node(String text) throws Exception {
        return (ObjectNode) mapper.readTree(text);
    }

    @Test
    void repeatedMistakesBecomeAFocusAndCleanTurnsRetireThem() throws Exception {
        ObjectNode weak = tracker.load(new User());
        ObjectNode articleError = node("{\"errors\":[{\"type\":\"Article\"}],\"grades\":{\"grammar\":5}}");
        ObjectNode clean = node("{\"errors\":[],\"grades\":{\"grammar\":9}}");
        ObjectNode noExtra = json.object();

        tracker.update(weak, articleError, noExtra, null, "i went to market");
        assertEquals(1, tracker.focusList(weak, 3).size());
        assertEquals("article errors", tracker.focusList(weak, 3).get(0).label());
        assertTrue(tracker.focusPrompt(weak).contains("describe objects"));

        tracker.update(weak, articleError, noExtra, null, "i saw movie");
        for (int i = 0; i < 3; i++) tracker.update(weak, clean, noExtra, null, "I saw a movie");
        assertTrue(tracker.focusList(weak, 3).isEmpty(), "three clean turns take it off the list");
        assertEquals(List.of("article"), tracker.improvedList(weak));
    }

    @Test
    void soundsDeliveryAndEtiquetteAreTracked() throws Exception {
        ObjectNode weak = tracker.load(new User());
        ObjectNode feedback = node("{\"errors\":[],\"pronunciation_guess\":[{\"heard\":\"tree\",\"meant\":\"three\",\"sound\":\"th → t\"}],"
                + "\"etiquette\":{\"score\":3,\"area\":\"thanking\"}}");
        ObjectNode extra = node("{\"fluency\":{\"fillers\":3,\"score\":6},\"delivery\":{\"notes\":[\"quite flat / monotone – vary your pitch\"]},"
                + "\"pron\":{\"pronunciation\":6,\"issues\":[{\"word\":\"develop\",\"heard\":\"stress on 1st syllable\",\"tip\":\"di-VEL-up\"}]}}");
        tracker.update(weak, feedback, extra, null, "tree people");
        tracker.update(weak, feedback, extra, null, "tree people");

        assertTrue(weak.get("pron").has("th sound (think/this)"));
        assertTrue(weak.get("pron").has("word stress"));
        assertTrue(weak.get("delivery").has("monotone delivery"));
        assertTrue(weak.get("delivery").has("filler words (um, uh, like)"));
        assertTrue(weak.get("etiquette").has("thanking"));
        assertEquals(2, weak.get("aspects").get("fluency").size());
        assertEquals(3, tracker.focusView(weak).get("focus").size());
    }

    @Test
    void drillComparisonReportsMissedWordsOnlyWhenTheSentenceWasAttempted() {
        assertEquals(List.of("three"), WeakTracker.drillCompare("I think three things matter this week", "i think tree things matter this week"));
        assertEquals(List.of(), WeakTracker.drillCompare("I think three things matter this week", "sorry what did you say"));
    }

    @Test
    void promptsFollowTheSessionSettings() throws Exception {
        PracticeSession coach = new PracticeSession();
        coach.setKind(PracticeSession.PRACTICE);
        coach.setMode("coach");
        coach.setLevel("BUS");
        coach.setScenario("negotiation");
        coach.setTopic("Politics & current affairs");
        ObjectNode all = node("{\"strict\":\"strict\",\"allErrors\":true,\"better\":true,\"wordChoice\":true,\"construction\":true,\"newWords\":true}");
        String prompt = prompts.tutor(coach, "Arjun", all, node("{\"wpm\":120,\"notes\":[\"rushing\"]}"), "", true);
        assertTrue(prompt.contains("Your name is Arjun"));
        assertTrue(prompt.contains("Proficient · Business"));
        assertTrue(prompt.contains("salary negotiation"));
        assertTrue(prompt.contains("non-partisan"));
        assertTrue(prompt.contains("list EVERY real mistake"));
        assertTrue(prompt.contains("DRILL TURN"));
        assertTrue(prompt.contains("DELIVERY METRICS"));
        assertTrue(prompt.contains("ETIQUETTE CHECKS"));
        assertTrue(prompt.contains("BOUNDARIES"));

        PracticeSession exam = new PracticeSession();
        exam.setKind(PracticeSession.PRACTICE);
        exam.setMode("exam");
        exam.setLevel("B1");
        exam.setScenario("tech");
        exam.setExamTurn(4);
        String examPrompt = prompts.tutor(exam, "Priya", node("{\"strict\":\"strict\"}"), null, "", false);
        assertTrue(examPrompt.contains("IELTS Speaking examiner"));
        assertTrue(examPrompt.contains("technology, science and the future"));
        assertTrue(examPrompt.contains("Learner turn number so far: 4"));
        assertTrue(examPrompt.contains("at most ONE"));
        assertFalse(examPrompt.contains("ETIQUETTE CHECKS"));
        assertTrue(prompts.summary(exam, node("{\"strict\":\"strict\"}")).contains("fluency_coherence"));
        assertTrue(prompts.pronunciation("ORA", "strict").contains("List up to 5 issues"));
    }
}
