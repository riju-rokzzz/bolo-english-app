package com.boloenglish.tutor;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.ai.ChatMessage;
import com.boloenglish.ai.LlmClient;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** A greetings practice through the API, with the model replaced by scripted answers. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:greet;MODE=PostgreSQL", "app.rate-limit-per-minute=1000"})
@AutoConfigureMockMvc
class GreetFlowTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @MockitoBean
    LlmClient llm;

    /** Every conversation the tutor model was sent, and what the report writer was given. */
    private final List<List<ChatMessage>> tutorCalls = new ArrayList<>();
    private final List<String> reportData = new ArrayList<>();

    /**
     * The tutor opens a scene with "Hello there!", answers a learner's line with "Lovely.", and closes the scene
     * when the learner's words contain DONE.
     */
    @BeforeEach
    void scriptTheModel() {
        tutorCalls.clear();
        reportData.clear();
        when(llm.chatJson(any(), any(), any(), anyList(), anyDouble(), anyBoolean())).thenAnswer(call -> {
            List<ChatMessage> conversation = call.getArgument(3);
            String system = conversation.get(0).text();
            String last = conversation.get(conversation.size() - 1).text();
            if (system.contains("end-of-session report")) {
                reportData.add(system + "\n" + last);
                return (ObjectNode) mapper.readTree("{\"overall\":\"Polite.\",\"greet\":{\"scenes\":[{\"title\":\"x\",\"tone\":\"formal\",\"verdict\":\"good\",\"said\":\"Good morning\",\"better\":\"Good morning, ma'am.\"}]}}");
            }
            tutorCalls.add(conversation);
            if (last.contains("The scene starts now")) return (ObjectNode) mapper.readTree("{\"reply\":\"Hello there!\",\"scene_done\":false}");
            boolean done = last.contains("DONE");
            return (ObjectNode) mapper.readTree("{\"reply\":\"Lovely.\",\"scene_done\":" + done
                    + (done ? ",\"scene_result\":{\"tone_ok\":true,\"time_ok\":false,\"note\":\"Warm and clear.\",\"better\":\"Good evening, aunty.\"}" : "")
                    + ",\"errors\":[],\"grades\":{\"grammar\":9,\"vocabulary\":9,\"coherence\":9},\"etiquette\":{\"score\":4,\"area\":\"greeting\",\"note\":\"Wrong time of day.\"}}");
        });
    }

    private String register(String email) throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse\",\"name\":\"Asha Roy\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + mapper.readTree(body).get("token").asText();
    }

    private ResultActions call(String token, String path, String json) throws Exception {
        return mvc.perform(post(path).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private JsonNode start(String token, String situation) throws Exception {
        return mapper.readTree(call(token, "/api/sessions", "{\"mode\":\"greet\",\"level\":\"B1\",\"scenario\":\"" + situation + "\",\"tutorId\":\"meera\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode say(String token, long id, String words) throws Exception {
        return mapper.readTree(call(token, "/api/sessions/" + id + "/turn", "{\"text\":\"" + words + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void theCatalogOffersTheModeAndItsSituations() throws Exception {
        mvc.perform(get("/api/catalog"))
                .andExpect(jsonPath("$.modes.greet.label").value(containsString("Greetings")))
                .andExpect(jsonPath("$.greet.situations", hasSize(26)))
                .andExpect(jsonPath("$.greet.sceneCount.office").value(3));
    }

    @Test
    void theLearnerOpensASceneAndTheModelClosesIt() throws Exception {
        String token = register("greet-open@example.com");
        JsonNode started = start(token, "teacher_morning");
        long id = started.get("session").get("id").asLong();

        // the learner has the first word: nothing is said, and no model was asked
        assertEquals("", started.get("reply").asText());
        assertTrue(tutorCalls.isEmpty());
        JsonNode greet = started.get("session").get("greet");
        assertEquals(1, greet.get("total").asInt());
        assertEquals(0, greet.get("index").asInt());
        assertEquals("teacher_morning", greet.get("scene").get("id").asText());
        assertEquals("formal", greet.get("scene").get("tone").asText());
        assertEquals("learner", greet.get("scene").get("opens").asText());
        assertEquals("8:40 am", greet.get("scene").get("clock").asText());
        assertEquals(3, greet.get("scene").get("phrases").size());

        JsonNode first = say(token, id, "Good night madam");
        assertEquals("Lovely.", first.get("reply").asText());
        assertFalse(first.has("sceneDone"));
        assertEquals("teacher_morning", first.get("turn").get("scene").asText());
        assertEquals(4, first.get("turn").get("etiquette").get("score").asInt());
        assertFalse(first.get("session").get("greet").get("finished").asBoolean());
        // the brief names the scene, the learner and which line this is
        String brief = tutorCalls.get(0).get(0).text();
        assertTrue(brief.contains("School corridor, 8:40 am (morning)"));
        assertTrue(brief.contains("The learner is Asha Roy"));
        assertTrue(brief.contains("This is line 1 of at most 4"));
        // manners are the exercise here: a poor score does not become a weak point
        assertFalse(first.get("focus").toString().contains("etiquette"));

        JsonNode second = say(token, id, "I have finished my project DONE");
        assertEquals("teacher_morning", second.get("sceneDone").get("id").asText());
        assertEquals("Greeting your teacher before class", second.get("sceneDone").get("label").asText());
        assertFalse(second.get("sceneDone").get("time_ok").asBoolean());
        assertEquals("Good evening, aunty.", second.get("sceneDone").get("better").asText());
        assertTrue(second.get("session").get("greet").get("finished").asBoolean());
        assertFalse(second.get("session").get("greet").has("scene"));
        assertTrue(tutorCalls.get(1).get(0).text().contains("This is line 2 of at most 4"));

        // nothing more can be said, the tutor cannot be swapped, and the report says the level is untouched
        call(token, "/api/sessions/" + id + "/turn", "{\"text\":\"Hello again\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.message").value(containsString("All the scenes are done")));
        call(token, "/api/sessions/" + id + "/steer", "{\"kind\":\"tutor\",\"value\":\"priya\"}").andExpect(status().isBadRequest());
        call(token, "/api/sessions/" + id + "/finish", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.greet.scenes", hasSize(1)))
                .andExpect(jsonPath("$.progress.outcome").value("not_counted"))
                .andExpect(jsonPath("$.progress.counted").value(false))
                .andExpect(jsonPath("$.progress.reasons[0]").value("Greetings practice does not count towards your level."))
                .andExpect(jsonPath("$.level.streak").value(0));
        assertTrue(reportData.get(0).contains("GREETINGS PRACTICE"));
        assertTrue(reportData.get(0).contains("--- Scene 1: Greeting your teacher before class (formal; School corridor, 8:40 am"));
        assertTrue(reportData.get(0).contains("SCENE RESULTS"));
        assertTrue(reportData.get(0).contains("Greetings practice never counts"));
    }

    @Test
    void aSceneTheOtherPersonOpensStartsWithTheirLine() throws Exception {
        String token = register("greet-tutor@example.com");
        JsonNode started = start(token, "office_reception");
        assertEquals("Hello there!", started.get("reply").asText());
        assertEquals("tutor", started.get("session").get("greet").get("scene").get("opens").asText());
        assertEquals("office", started.get("session").get("greet").get("scene").get("setting").asText());
        String brief = tutorCalls.get(0).get(0).text();
        assertTrue(brief.contains("YOUR character speaks first"));
        assertTrue(brief.contains("Office reception"));

        // the learner's reply is heard together with the line it answers
        say(token, started.get("session").get("id").asLong(), "Good morning, welcome to our office");
        List<ChatMessage> conversation = tutorCalls.get(1);
        assertEquals(3, conversation.size());
        assertEquals("Hello there!", conversation.get(1).text());
    }

    @Test
    void anOfficePracticeMovesFromSceneToSceneAndKeepsThemApart() throws Exception {
        String token = register("greet-office@example.com");
        JsonNode started = start(token, "office");
        long id = started.get("session").get("id").asLong();
        assertEquals(3, started.get("session").get("greet").get("total").asInt());
        String firstScene = started.get("session").get("greet").get("scene").get("id").asText();

        JsonNode moved = say(token, id, "Welcome DONE");
        assertEquals(firstScene, moved.get("sceneDone").get("id").asText());
        JsonNode now = moved.get("session").get("greet");
        assertEquals(1, now.get("index").asInt());
        assertFalse(now.get("finished").asBoolean());
        String secondScene = now.get("scene").get("id").asText();
        assertFalse(secondScene.equals(firstScene));
        // the next scene opens with the other person's line exactly when it is theirs to open
        assertEquals(now.get("scene").get("opens").asText().equals("tutor"), moved.has("opening"));

        // what was said in the first scene is not part of the second
        say(token, id, "Hello again");
        List<ChatMessage> conversation = tutorCalls.get(tutorCalls.size() - 1);
        assertTrue(conversation.stream().noneMatch(m -> m.text().contains("Welcome DONE")));

        JsonNode last = say(token, id, "Thanks DONE");
        assertEquals("seeing_guest_off", last.get("session").get("greet").get("scene").get("id").asText());
        JsonNode over = say(token, id, "Goodbye DONE");
        assertTrue(over.get("session").get("greet").get("finished").asBoolean());

        call(token, "/api/sessions/" + id + "/finish", "{}").andExpect(status().isOk());
        String data = reportData.get(0);
        assertTrue(data.contains("--- Scene 1:") && data.contains("--- Scene 2:") && data.contains("--- Scene 3: Seeing a visitor off after a meeting"));
        assertTrue(data.indexOf("--- Scene 2:") > data.indexOf("Welcome DONE"));
        assertTrue(data.indexOf("--- Scene 2:") < data.indexOf("Hello again"));
    }
}
