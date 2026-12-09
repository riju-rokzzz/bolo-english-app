package com.boloenglish.tutor;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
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
import com.boloenglish.common.ApiException;
import java.time.Instant;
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

/** Debates and group discussions through the API, with the model replaced by scripted answers. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:rooms;MODE=PostgreSQL", "app.rate-limit-per-minute=1000"})
@AutoConfigureMockMvc
class RoomFlowTest {
    private static final String GRADES = "\"errors\":[{\"type\":\"article\",\"original\":\"a\",\"corrected\":\"the\",\"why\":\"x\"}],"
            + "\"grades\":{\"grammar\":6,\"vocabulary\":7,\"coherence\":7}";

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    PracticeSessionRepository sessions;
    @MockitoBean
    LlmClient llm;

    /** The system prompt of every model call, in order. */
    private final List<String> asked = new ArrayList<>();

    @BeforeEach
    void scriptTheModel() {
        asked.clear();
        when(llm.chatJson(any(), any(), any(), anyList(), anyDouble(), anyBoolean())).thenAnswer(call -> {
            List<ChatMessage> conversation = call.getArgument(3);
            String system = conversation.get(0).text();
            String last = conversation.get(conversation.size() - 1).text();
            asked.add(system);
            return (ObjectNode) mapper.readTree(answer(system, last));
        });
    }

    private static String answer(String system, String last) {
        if (system.contains("writing the report"))
            return "{\"overall\":\"Good.\",\"debate\":{\"result\":\"learner\"},\"gd\":{\"skills\":{\"initiative\":7}},\"talk\":{\"learnerWords\":99999}}";
        if (system.contains("practice debate")) {
            if (!system.contains("\"skills\"")) return "{\"reply\":\"Welcome. Please open.\"}";
            return "{\"reply\":\"I disagree, and here is why.\",\"off_task\":" + last.contains("OFFTASK") + ",\"skills\":{\"argument\":7},"
                    + "\"argument\":{\"claims\":[\"saves time\"]}," + GRADES + "}";
        }
        if (system.contains("Only the moderator speaks"))
            return "{\"utterances\":[{\"speaker\":\"priya\",\"text\":\"Moderator speaking.\"},{\"speaker\":\"meera\",\"text\":\"Not my turn.\"}]"
                    + (system.contains("\"room_move\"") ? "," + GRADES : "") + "}";
        return "{\"utterances\":[{\"speaker\":\"meera\",\"text\":\"Offices build teams.\"},{\"speaker\":\"sofia\",\"text\":\"Perhaps a mix works.\"},"
                + "{\"speaker\":\"arjun\",\"text\":\"I see it differently.\"}],\"invites_learner\":false,"
                + (system.contains("\"room_move\"") ? "\"room_move\":{\"type\":\"new_point\"},\"skills\":{\"relevance\":8}," + GRADES : "\"x\":1") + "}";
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

    private long start(String token, String json) throws Exception {
        String body = call(token, "/api/sessions", json).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("session").get("id").asLong();
    }

    private ResultActions say(String token, long id, String text) throws Exception {
        return call(token, "/api/sessions/" + id + "/turn", "{\"text\":\"" + text + "\"}");
    }

    @Test
    void aDebateRunsFourRoundsAndEndsWithAVerdict() throws Exception {
        String token = register("debate@example.com");
        String started = call(token, "/api/sessions", "{\"mode\":\"debate\",\"level\":\"B2\",\"scenario\":\"wfh_better\",\"side\":\"for\",\"tutorId\":\"arjun\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utterances", hasSize(1)))
                .andExpect(jsonPath("$.utterances[0].speaker").value("arjun"))
                .andExpect(jsonPath("$.session.scenario").value("wfh_better"))
                .andExpect(jsonPath("$.session.room.title").value("Working from home is better than working in an office"))
                .andExpect(jsonPath("$.session.room.side").value("for"))
                .andExpect(jsonPath("$.session.room.phase").value("opening"))
                .andExpect(jsonPath("$.session.room.timeLimit").value(90))
                .andExpect(jsonPath("$.session.room.participants[0].role").value("opponent"))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(started).get("session").get("id").asLong();
        assertTrue(asked.get(0).contains("Do NOT make any argument yet"));
        assertTrue(asked.get(0).contains("The learner, Asha, argues FOR"));

        say(token, id, "Working from home saves time").andExpect(status().isOk())
                .andExpect(jsonPath("$.session.room.round").value(1))
                .andExpect(jsonPath("$.session.room.phase").value("rebuttal"))
                .andExpect(jsonPath("$.utterances[0].text").value("I disagree, and here is why."))
                .andExpect(jsonPath("$.turn.debate_phase").value("opening"))
                .andExpect(jsonPath("$.turn.skills.argument").value(7))
                .andExpect(jsonPath("$.turn.argument.claims[0]").value("saves time"))
                .andExpect(jsonPath("$.focus").exists());
        assertTrue(asked.get(1).contains("Give your own opening"));

        // a speech that was not one does not use up the round
        say(token, id, "OFFTASK what is the capital of France").andExpect(jsonPath("$.session.room.round").value(1));
        say(token, id, "My first rebuttal").andExpect(jsonPath("$.session.room.round").value(2));
        say(token, id, "My second rebuttal").andExpect(jsonPath("$.session.room.phase").value("closing"))
                .andExpect(jsonPath("$.session.room.timeLimit").value(45));
        assertTrue(asked.get(asked.size() - 1).contains("Give your closing speech"));
        say(token, id, "My closing speech").andExpect(jsonPath("$.session.room.round").value(4))
                .andExpect(jsonPath("$.session.room.finished").value(true))
                .andExpect(jsonPath("$.session.room.phase").value("done"));
        say(token, id, "One more thing").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message", containsString("debate is over")));

        // changes and silent beats belong to other kinds of session
        call(token, "/api/sessions/" + id + "/steer", "{\"kind\":\"tutor\",\"value\":\"meera\"}").andExpect(status().isBadRequest());
        call(token, "/api/sessions/" + id + "/advance", "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message", containsString("Only a group discussion")));

        call(token, "/api/sessions/" + id + "/finish", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.report.debate.result").value("learner"))
                // the talk numbers are the server's own, whatever the model wrote
                .andExpect(jsonPath("$.report.talk.learnerWords").value(21))
                .andExpect(jsonPath("$.report.talk.speakers[0].id").value("arjun"))
                .andExpect(jsonPath("$.turns", hasSize(5)))
                .andExpect(jsonPath("$.session.status").value("FINISHED"));
        mvc.perform(get("/api/sessions/" + id).header("Authorization", token))
                .andExpect(jsonPath("$.messages", hasSize(11)))
                .andExpect(jsonPath("$.messages[0].speaker").value("arjun"))
                .andExpect(jsonPath("$.messages[1].speaker").doesNotExist());
    }

    @Test
    void aSilentLearnerIsInvitedAndUnheardLinesAreDropped() throws Exception {
        String token = register("gd@example.com");
        String started = call(token, "/api/sessions", "{\"mode\":\"gd\",\"level\":\"B1\",\"scenario\":\"wfh\",\"tutorId\":\"priya\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utterances", hasSize(1)))
                .andExpect(jsonPath("$.utterances[0].speaker").value("priya"))
                .andExpect(jsonPath("$.session.room.type").value("gd"))
                .andExpect(jsonPath("$.session.room.moderator").value("priya"))
                .andExpect(jsonPath("$.session.room.participants[0].id").value("meera"))
                .andExpect(jsonPath("$.session.room.participants[2].role").value("contrarian"))
                .andExpect(jsonPath("$.session.room.phase").value("discussion"))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(started).get("session").get("id").asLong();
        String advance = "/api/sessions/" + id + "/advance";

        // two beats without the learner: the second one must ask them in
        call(token, advance, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.utterances", hasSize(3)))
                .andExpect(jsonPath("$.utterances[0].speaker").value("meera"));
        assertFalse(asked.get(asked.size() - 1).contains("invites them in"));
        call(token, advance, "{}").andExpect(status().isOk());
        assertTrue(asked.get(asked.size() - 1).contains("addressing Asha by name"));

        // moderator + two beats of three; the learner speaks during the second line of the latest beat
        call(token, "/api/sessions/" + id + "/turn", "{\"text\":\"I think a mix is best\",\"heard\":2,\"cut\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.turn.invited_entry").value(true))
                .andExpect(jsonPath("$.turn.room_move.type").value("new_point"))
                .andExpect(jsonPath("$.turn.skills.relevance").value(8))
                .andExpect(jsonPath("$.utterances", hasSize(3)));
        assertTrue(asked.get(asked.size() - 1).contains("cut in while someone was still speaking"));
        mvc.perform(get("/api/sessions/" + id).header("Authorization", token))
                .andExpect(jsonPath("$.messages", hasSize(10)))          // 1 + 3 + 2 kept + learner + 3
                .andExpect(jsonPath("$.messages[5].content", endsWith(" —")))
                .andExpect(jsonPath("$.messages[5].speaker").value("sofia"))
                .andExpect(jsonPath("$.messages[6].role").value("user"));

        // a second turn straight after a beat is the learner's own doing
        say(token, id, "And travel time matters").andExpect(jsonPath("$.turn.invited_entry").value(false));

        // someone else's session, and a session that is not a discussion
        String other = register("gd2@example.com");
        call(other, advance, "{}").andExpect(status().isNotFound());

        call(token, "/api/sessions/" + id + "/finish", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.report.gd.skills.initiative").value(7))
                .andExpect(jsonPath("$.report.talk.entries.self").value(1))
                .andExpect(jsonPath("$.report.talk.entries.invited").value(1))
                .andExpect(jsonPath("$.report.talk.summaryGiven").value(false))
                .andExpect(jsonPath("$.report.talk.speakers", hasSize(3)));
    }

    @Test
    void whenTimeIsUpTheModeratorAsksForASummaryAndCloses() throws Exception {
        String token = register("gd3@example.com");
        long id = start(token, "{\"mode\":\"gd\",\"level\":\"A2\",\"scenario\":\"ai_jobs\",\"tutorId\":\"priya\"}");
        PracticeSession stored = sessions.findById(id).orElseThrow();
        // a beginner gets one of the simply worded topics, not the advanced one that was asked for
        assertTrue(List.of("wfh", "attendance", "social_lonely", "sports_school").contains(stored.getScenario()));

        say(token, id, "I want to start").andExpect(jsonPath("$.utterances", hasSize(3)))
                .andExpect(jsonPath("$.session.room.phase").value("discussion"));
        stored = sessions.findById(id).orElseThrow();
        RoomState state = new RoomState((ObjectNode) mapper.readTree(stored.getRoomJson()));
        state.setEndsAt(Instant.now().minusSeconds(5));
        stored.setRoomJson(mapper.writeValueAsString(state.node()));
        sessions.save(stored);

        call(token, "/api/sessions/" + id + "/advance", "{\"heard\":3}").andExpect(status().isOk())
                .andExpect(jsonPath("$.utterances", hasSize(1)))
                .andExpect(jsonPath("$.utterances[0].speaker").value("priya"))
                .andExpect(jsonPath("$.session.room.phase").value("summary"));
        assertTrue(asked.get(asked.size() - 1).contains("summarise the discussion"));

        say(token, id, "To sum up we agreed on a mix").andExpect(status().isOk())
                .andExpect(jsonPath("$.turn.summary_turn").value(true))
                .andExpect(jsonPath("$.utterances[0].speaker").value("priya"))
                .andExpect(jsonPath("$.session.room.phase").value("done"))
                .andExpect(jsonPath("$.session.room.finished").value(true));
        say(token, id, "more").andExpect(status().isBadRequest());
        call(token, "/api/sessions/" + id + "/advance", "{}").andExpect(status().isBadRequest());

        call(token, "/api/sessions/" + id + "/finish", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.report.talk.summaryGiven").value(true))
                .andExpect(jsonPath("$.report.talk.entries.self").value(1));   // the summary is not an entry
    }

    @Test
    void aRoomThatCannotStartLeavesNothingBehind() throws Exception {
        String token = register("nokey@example.com");
        // doThrow, not when(): calling the scripted mock again here would run its answer
        doThrow(ApiException.badRequest("No Claude API key. Add it in ⚙ Settings."))
                .when(llm).chatJson(any(), any(), any(), anyList(), anyDouble(), anyBoolean());
        for (String mode : List.of("debate", "gd"))
            call(token, "/api/sessions", "{\"mode\":\"" + mode + "\",\"level\":\"B2\"}").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message", containsString("No Claude API key")));
        mvc.perform(get("/api/sessions").header("Authorization", token)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void aBeatWithNoUsableLineHandsTheFloorToTheLearner() throws Exception {
        String token = register("empty@example.com");
        long id = start(token, "{\"mode\":\"gd\",\"level\":\"B2\",\"scenario\":\"wfh\",\"tutorId\":\"priya\"}");
        doAnswer(call -> mapper.readTree("{\"utterances\":[{\"speaker\":\"priya\",\"text\":\"The moderator may not speak.\"}]}"))
                .when(llm).chatJson(any(), any(), any(), anyList(), anyDouble(), anyBoolean());
        JsonNode beat = mapper.readTree(call(token, "/api/sessions/" + id + "/advance", "{}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals("meera", beat.get("utterances").get(0).get("speaker").asText());
        assertEquals("What do you think, Asha?", beat.get("utterances").get(0).get("text").asText());
    }
}
