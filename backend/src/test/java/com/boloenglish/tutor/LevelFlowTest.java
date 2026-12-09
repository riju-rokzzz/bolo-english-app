package com.boloenglish.tutor;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

/** Moving up a level through the API, with the model replaced by scripted answers. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:levels;MODE=PostgreSQL", "app.rate-limit-per-minute=1000"})
@AutoConfigureMockMvc
class LevelFlowTest {
    private static final String SPEECH = "I think that working from home saves a lot of time and money for most people today";

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    LevelChangeRepository changes;
    @MockitoBean
    LlmClient llm;

    /** What the report writer was given, one entry per finished session. */
    private final List<String> reportData = new ArrayList<>();

    /** The tutor grades a turn 9 across the board, or 5 when the learner's words contain WEAK. */
    @BeforeEach
    void scriptTheModel() {
        reportData.clear();
        when(llm.chatJson(any(), any(), any(), anyList(), anyDouble(), anyBoolean())).thenAnswer(call -> {
            List<ChatMessage> conversation = call.getArgument(3);
            String system = conversation.get(0).text();
            String last = conversation.get(conversation.size() - 1).text();
            if (system.contains("end-of-session report")) {
                reportData.add(last);
                return (ObjectNode) mapper.readTree("{\"overall\":\"Fine.\",\"level_advice\":\"As decided.\"}");
            }
            int grade = last.contains("WEAK") ? 5 : 9;
            return (ObjectNode) mapper.readTree("{\"reply\":\"Tell me more?\",\"errors\":[],\"grades\":{\"grammar\":" + grade
                    + ",\"vocabulary\":" + grade + ",\"coherence\":" + grade + "}}");
        });
    }

    private String register(String email) throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse\",\"name\":\"Asha Roy\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level.level").value("B1"))
                .andExpect(jsonPath("$.level.streak").value(0))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + mapper.readTree(body).get("token").asText();
    }

    private ResultActions call(String token, String path, String json) throws Exception {
        return mvc.perform(post(path).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions setLevel(String token, String json) throws Exception {
        return mvc.perform(put("/api/me/level").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/me").header("Authorization", token));
    }

    /** One whole session of {@code turns} learner turns at a level, finished; the answer is that of finish. */
    private ResultActions practise(String token, String level, int turns, String words) throws Exception {
        String started = call(token, "/api/sessions", "{\"mode\":\"free\",\"level\":\"" + level + "\",\"scenario\":\"casual\",\"tutorId\":\"priya\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(started).get("session").get("id").asLong();
        for (int i = 0; i < turns; i++)
            call(token, "/api/sessions/" + id + "/turn", "{\"text\":\"" + words + "\"}").andExpect(status().isOk());
        return call(token, "/api/sessions/" + id + "/finish", "{}").andExpect(status().isOk());
    }

    private ResultActions strong(String token, String level) throws Exception {
        return practise(token, level, 4, SPEECH);
    }

    @Test
    void threeStrongSessionsInARowMoveTheLearnerUp() throws Exception {
        String token = register("climb@example.com");

        strong(token, "B1")
                .andExpect(jsonPath("$.progress.outcome").value("progress"))
                .andExpect(jsonPath("$.progress.strong").value(true))
                .andExpect(jsonPath("$.progress.scores.core").value(9.0))
                .andExpect(jsonPath("$.progress.words").value(68))
                .andExpect(jsonPath("$.progress.streak").value(1))
                .andExpect(jsonPath("$.progress.needed").value(3))
                .andExpect(jsonPath("$.progress.nextName").value("Upper-Intermediate"))
                .andExpect(jsonPath("$.level.level").value("B1"))
                .andExpect(jsonPath("$.level.streak").value(1));
        assertTrue(reportData.get(0).contains("LEVEL DECISION"));
        assertTrue(reportData.get(0).contains("stays at Intermediate for now"));
        assertTrue(reportData.get(0).contains("1 of 3"));

        strong(token, "B1").andExpect(jsonPath("$.progress.streak").value(2));
        me(token).andExpect(jsonPath("$.level.level").value("B1")).andExpect(jsonPath("$.level.streak").value(2));

        String finished = strong(token, "B1")
                .andExpect(jsonPath("$.progress.outcome").value("promoted"))
                .andExpect(jsonPath("$.progress.level").value("B1"))
                .andExpect(jsonPath("$.progress.next").value("B2"))
                .andExpect(jsonPath("$.progress.streak").value(3))
                // the learner's standing after the promotion: a new level and a new streak
                .andExpect(jsonPath("$.level.level").value("B2"))
                .andExpect(jsonPath("$.level.nextName").value("Advanced"))
                .andExpect(jsonPath("$.level.streak").value(0))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(finished).get("session").get("id").asLong();
        assertTrue(reportData.get(2).contains("PROMOTED from Intermediate to Upper-Intermediate"));
        me(token).andExpect(jsonPath("$.level.level").value("B2"));

        // the change and its evidence are kept
        List<LevelChange> kept = changes.findByUserIdOrderByCreatedAtAscIdAsc(userId(token));
        assertEquals(1, kept.size());
        assertEquals("B1", kept.get(0).getFromLevel());
        assertEquals("B2", kept.get(0).getToLevel());
        assertEquals(LevelChange.PROMOTION, kept.get(0).getReason());
        assertEquals(id, kept.get(0).getSessionId());
        JsonNode evidence = mapper.readTree(kept.get(0).getEvidenceJson());
        assertEquals(9.0, evidence.get("scores").get("grammar").asDouble());

        // the session remembers its assessment, and finishing it again does not promote a second time
        mvc.perform(get("/api/sessions/" + id).header("Authorization", token))
                .andExpect(jsonPath("$.progress.outcome").value("promoted"));
        call(token, "/api/sessions/" + id + "/finish", "{}")
                .andExpect(jsonPath("$.progress.outcome").value("promoted"))
                .andExpect(jsonPath("$.level.level").value("B2"));
        assertEquals(1, changes.findByUserIdOrderByCreatedAtAscIdAsc(userId(token)).size());

        // practising at the old level no longer counts
        strong(token, "B1")
                .andExpect(jsonPath("$.progress.outcome").value("other_level"))
                .andExpect(jsonPath("$.progress.reasons[0]", containsString("not at your current level (Upper-Intermediate)")))
                .andExpect(jsonPath("$.level.streak").value(0));
    }

    @Test
    void aWeakSessionEndsTheStreakAndAShortOneIsPassedOver() throws Exception {
        String token = register("streak@example.com");
        strong(token, "B1").andExpect(jsonPath("$.progress.streak").value(1));

        // one answer is too little to judge: the streak stays as it was
        practise(token, "B1", 1, SPEECH)
                .andExpect(jsonPath("$.progress.outcome").value("not_counted"))
                .andExpect(jsonPath("$.progress.counted").value(false))
                .andExpect(jsonPath("$.progress.streak").value(1))
                .andExpect(jsonPath("$.progress.reasons[0]", containsString("Too little speaking")));
        strong(token, "B1").andExpect(jsonPath("$.progress.streak").value(2));

        practise(token, "B1", 4, "WEAK " + SPEECH)
                .andExpect(jsonPath("$.progress.outcome").value("hold"))
                .andExpect(jsonPath("$.progress.streak").value(0))
                .andExpect(jsonPath("$.progress.reasons", hasSize(4)))
                .andExpect(jsonPath("$.level.level").value("B1"))
                .andExpect(jsonPath("$.level.streak").value(0));
        assertTrue(reportData.get(reportData.size() - 1).contains("not strong enough"));

        strong(token, "B1").andExpect(jsonPath("$.progress.outcome").value("progress")).andExpect(jsonPath("$.progress.streak").value(1));
        assertEquals(0, changes.findByUserIdOrderByCreatedAtAscIdAsc(userId(token)).size());
    }

    @Test
    void theLearnerCanSetTheLevelAndThatStartsANewStreak() throws Exception {
        String token = register("choose@example.com");
        setLevel(token, "{\"level\":\"Z9\"}").andExpect(status().isBadRequest());
        setLevel(token, "{\"level\":\"B2\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.level").value("B2"))
                .andExpect(jsonPath("$.levelName").value("Upper-Intermediate"))
                .andExpect(jsonPath("$.next").value("C1"));
        me(token).andExpect(jsonPath("$.level.level").value("B2"));

        strong(token, "B2");
        strong(token, "B2").andExpect(jsonPath("$.level.streak").value(2));
        // stepping away and back: what was earned before no longer counts
        setLevel(token, "{\"level\":\"B1\"}");
        setLevel(token, "{\"level\":\"B2\",\"source\":\"placement\",\"sessionId\":999999}").andExpect(jsonPath("$.streak").value(0));
        // choosing the level one already has is not a change
        setLevel(token, "{\"level\":\"B2\"}").andExpect(status().isOk());

        List<LevelChange> kept = changes.findByUserIdOrderByCreatedAtAscIdAsc(userId(token));
        assertEquals(3, kept.size());
        assertEquals(LevelChange.MANUAL, kept.get(0).getReason());
        assertEquals(LevelChange.PLACEMENT, kept.get(2).getReason());
        // a session that is not the learner's own is not recorded
        assertEquals(null, kept.get(2).getSessionId());
    }

    @Test
    void atAdvancedTheLearnerIsToldToPickATrackAndOnATrackNothingChanges() throws Exception {
        String token = register("top@example.com");
        setLevel(token, "{\"level\":\"C1\"}").andExpect(jsonPath("$.next").isEmpty()).andExpect(jsonPath("$.nextName").value("a Proficient track"));
        strong(token, "C1");
        strong(token, "C1");
        strong(token, "C1")
                .andExpect(jsonPath("$.progress.outcome").value("track_ready"))
                .andExpect(jsonPath("$.level.level").value("C1"));
        assertTrue(reportData.get(2).contains("ready for a Proficient track"));

        setLevel(token, "{\"level\":\"BUS\"}").andExpect(jsonPath("$.nextName").isEmpty());
        strong(token, "BUS")
                .andExpect(jsonPath("$.progress.outcome").value("top"))
                .andExpect(jsonPath("$.progress.reasons", hasSize(0)))
                .andExpect(jsonPath("$.level.level").value("BUS"));
    }

    private long userId(String token) throws Exception {
        return mapper.readTree(me(token).andReturn().getResponse().getContentAsString()).get("user").get("id").asLong();
    }
}
