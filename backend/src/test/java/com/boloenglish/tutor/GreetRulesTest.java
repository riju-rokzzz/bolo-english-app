package com.boloenglish.tutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.tutor.GreetRules.Scene;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The scenes a greetings practice gets and how it moves through them, against the real catalog. */
class GreetRulesTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static JsonNode greet;

    @BeforeAll
    static void loadCatalog() throws IOException {
        try (InputStream in = GreetRulesTest.class.getResourceAsStream("/catalog.json")) {
            greet = MAPPER.readTree(in).get("greet");
        }
    }

    private static JsonNode of(Scene scene) {
        return GreetRules.situation(greet, scene.id());
    }

    private static String setting(Scene scene) {
        return of(scene).get("setting").asText();
    }

    private static boolean formal(Scene scene) {
        return of(scene).get("tone").asText().equals("formal");
    }

    @Test
    void aMixedPracticeHasThreeVariedScenesFromSchoolAndHome() {
        for (String level : List.of("A1", "A2", "B1", "B2", "C1", "ACA", "ORA")) {
            for (int seed = 0; seed < 40; seed++) {
                List<Scene> scenes = GreetRules.pick("mixed", level, greet, new Random(seed));
                String where = level + " seed " + seed + ": " + scenes;
                assertEquals(3, scenes.size(), where);
                assertEquals(3, new HashSet<>(scenes.stream().map(Scene::id).toList()).size(), where);
                assertTrue(scenes.stream().noneMatch(s -> setting(s).equals("office")), where);
                assertTrue(scenes.stream().allMatch(s -> GreetRules.available(of(s), level)), where);
                assertTrue(scenes.stream().anyMatch(GreetRulesTest::formal), where);
                assertTrue(scenes.stream().anyMatch(s -> !formal(s)), where);
                assertTrue(scenes.stream().anyMatch(s -> s.opens().equals("tutor")), where);
                assertTrue(scenes.stream().allMatch(s -> of(s).get("times").toString().contains(s.time())), where);
            }
        }
    }

    @Test
    void aFullPracticeHasFiveScenesAndEndsWithAGoodbye() {
        for (int seed = 0; seed < 40; seed++) {
            List<Scene> scenes = GreetRules.pick("full", "B1", greet, new Random(seed));
            assertEquals(5, scenes.size());
            assertEquals(5, new HashSet<>(scenes.stream().map(Scene::id).toList()).size());
            assertEquals("leave_taking", scenes.get(4).id());
            assertTrue(scenes.stream().anyMatch(GreetRulesTest::formal));
            assertTrue(scenes.stream().anyMatch(s -> s.opens().equals("tutor")));
        }
    }

    @Test
    void anOfficePracticeStaysInTheOfficeAndEndsWithSeeingTheGuestOff() {
        // a beginner gets one too: the office has nothing below Elementary, so it borrows those situations
        for (String level : List.of("A1", "A2", "B1", "BUS")) {
            for (int seed = 0; seed < 40; seed++) {
                List<Scene> scenes = GreetRules.pick("office", level, greet, new Random(seed));
                String where = level + " seed " + seed + ": " + scenes;
                assertEquals(3, scenes.size(), where);
                assertTrue(scenes.stream().allMatch(s -> setting(s).equals("office")), where);
                assertEquals("seeing_guest_off", scenes.get(2).id(), where);
                assertTrue(scenes.stream().anyMatch(GreetRulesTest::formal), where);
                assertTrue(scenes.stream().anyMatch(s -> s.opens().equals("tutor")), where);
            }
        }
    }

    @Test
    void onTheBusinessTrackAMixedPracticeCanIncludeTheOffice() {
        boolean office = false;
        for (int seed = 0; seed < 60 && !office; seed++)
            office = GreetRules.pick("mixed", "BUS", greet, new Random(seed)).stream().anyMatch(s -> setting(s).equals("office"));
        assertTrue(office);
    }

    @Test
    void aSituationIsOfferedFromItsOwnLevelAndOnItsOwnTracks() {
        JsonNode delegation = GreetRules.situation(greet, "foreign_delegation"), teacher = GreetRules.situation(greet, "teacher_morning");
        assertFalse(GreetRules.available(delegation, "B1"));
        assertTrue(GreetRules.available(delegation, "B2"));
        assertTrue(GreetRules.available(delegation, "BUS"));
        assertFalse(GreetRules.available(delegation, "ACA"));
        assertTrue(GreetRules.available(teacher, "A1"));
        assertTrue(GreetRules.available(teacher, "ORA"));

        assertEquals("office", GreetRules.option("office", "A1", greet));
        assertEquals("teacher_morning", GreetRules.option("teacher_morning", "A1", greet));
        assertEquals("mixed", GreetRules.option("foreign_delegation", "A2", greet));
        assertEquals("mixed", GreetRules.option("no_such_thing", "B1", greet));
    }

    @Test
    void oneChosenSituationIsASessionOfOneScene() {
        List<Scene> scenes = GreetRules.pick("festival_wishes", "A1", greet, new Random(3));
        assertEquals(1, scenes.size());
        assertNotNull(scenes.get(0).variant());
        ObjectNode view = GreetRules.view(greet, GreetRules.start(scenes).get("scenes").get(0), "A1");
        assertTrue(view.get("goal").asText().contains(scenes.get(0).variant()));
        assertFalse(view.toString().contains("{x}"));
        // a beginner sees the simple phrases only; an advanced learner sees both sets
        assertEquals(3, view.get("phrases").size());
        assertEquals(6, GreetRules.view(greet, GreetRules.start(scenes).get("scenes").get(0), "C1").get("phrases").size());
    }

    @Test
    void aSceneEndsWhenTheModelSaysSoOrAtItsLongest() {
        ObjectNode state = GreetRules.start(List.of(new Scene("teacher_morning", "morning", "learner", null),
                new Scene("leave_taking", "evening", "learner", null)));
        JsonNode none = MAPPER.createObjectNode();

        // three lines without the model closing the scene, then the fourth closes it by itself
        for (int line = 1; line <= 3; line++) assertNull(GreetRules.advance(state, false, none, 4, line * 2));
        assertEquals(3, state.get("exchange").asInt());
        ObjectNode first = GreetRules.advance(state, false, none, 4, 8);
        assertNotNull(first);
        assertEquals("teacher_morning", first.get("id").asText());
        assertEquals(1, state.get("index").asInt());
        assertEquals(0, state.get("exchange").asInt());
        assertEquals(8, state.get("scenes").get(1).get("from").asInt());
        assertEquals("leave_taking", GreetRules.current(state).get("id").asText());

        // the model closes the last scene after one line, with its verdict
        ObjectNode verdict = MAPPER.createObjectNode().put("tone_ok", false).put("note", "Too casual.").put("better", "Goodbye, aunty.");
        ObjectNode second = GreetRules.advance(state, true, verdict, 4, 10);
        assertFalse(second.get("tone_ok").asBoolean());
        assertTrue(second.get("time_ok").asBoolean());
        assertEquals("Goodbye, aunty.", second.get("better").asText());
        assertTrue(GreetRules.finished(state));
        assertNull(GreetRules.current(state));
        assertEquals(2, state.get("results").size());
        assertNull(GreetRules.advance(state, true, verdict, 4, 12));
    }
}
