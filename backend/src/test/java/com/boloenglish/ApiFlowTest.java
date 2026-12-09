package com.boloenglish;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** The parts of the API that work without calling an AI provider: accounts, settings, the catalog, a level check start. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:flow;MODE=PostgreSQL", "app.rate-limit-per-minute=1000"})
@AutoConfigureMockMvc
class ApiFlowTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;

    private String register(String email) throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"correct-horse\",\"name\":\"Asha\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.settings.provider").value("claude"))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + mapper.readTree(body).get("token").asText();
    }

    @Test
    void catalogIsPublicAndEverythingElseNeedsALogin() throws Exception {
        mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.levels", hasSize(8)))
                .andExpect(jsonPath("$.tutors", hasSize(6)));
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/sessions")).andExpect(status().isUnauthorized());
    }

    @Test
    void registerLoginAndRejectBadCredentials() throws Exception {
        register("a@example.com");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"a@example.com\",\"password\":\"correct-horse\",\"name\":\"Asha\"}")).andExpect(status().isConflict());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"b@example.com\",\"password\":\"short\",\"name\":\"B\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"A@Example.com\",\"password\":\"correct-horse\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"a@example.com\",\"password\":\"wrong-password\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void settingsKeepOnlyKnownKeysOfTheRightType() throws Exception {
        String token = register("c@example.com");
        mvc.perform(put("/api/me/settings").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"groq\",\"allErrors\":true,\"claudeKey\":\"sk-ant-secret\",\"pron\":\"yes\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("groq"))
                .andExpect(jsonPath("$.allErrors").value(true))
                .andExpect(jsonPath("$.pron").value(true)) // a wrong type is ignored, the default stays
                .andExpect(jsonPath("$.claudeKey").doesNotExist());
    }

    @Test
    void levelCheckStartsWithoutAnAiCallAndSessionsAreOwnedByTheirUser() throws Exception {
        String token = register("d@example.com");
        String body = mvc.perform(post("/api/sessions").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"placement\",\"tutorId\":\"meera\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", containsString("Tell me your name")))
                .andExpect(jsonPath("$.session.placement.total").value(6))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(body).get("session").get("id").asLong();

        mvc.perform(get("/api/sessions").header("Authorization", token)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/sessions/" + id).header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.messages", hasSize(1)));

        String other = register("e@example.com");
        mvc.perform(get("/api/sessions/" + id).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/" + id).header("Authorization", other)).andExpect(status().isNotFound());

        mvc.perform(delete("/api/sessions/" + id).header("Authorization", token)).andExpect(status().isNoContent());
        mvc.perform(get("/api/sessions").header("Authorization", token)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void aPracticeSessionWithoutAKeyIsRefusedAndLeavesNothingBehind() throws Exception {
        String token = register("f@example.com");
        mvc.perform(post("/api/sessions").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"coach\",\"level\":\"B2\",\"scenario\":\"meeting\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message", containsString("No Claude API key")));
        mvc.perform(get("/api/sessions").header("Authorization", token)).andExpect(jsonPath("$", hasSize(0)));
    }
}
