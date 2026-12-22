package com.boloenglish.speech;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.boloenglish.ai.SarvamClient;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The "say it" check through the API, with Sarvam's recogniser replaced by a scripted answer. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:saycheck;MODE=PostgreSQL", "app.rate-limit-per-minute=1000"})
@AutoConfigureMockMvc
class SpokenCheckFlowTest {
    private static final MockMultipartFile RECORDING = new MockMultipartFile("file", "speech.wav", "audio/wav", new byte[2000]);

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @MockitoBean
    SarvamClient sarvam;

    private String token;

    @BeforeEach
    void signIn() throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"say" + System.nanoTime() + "@example.com\",\"password\":\"correct-horse\",\"name\":\"Asha\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        token = "Bearer " + mapper.readTree(body).get("token").asText();
    }

    @Test
    void theLearnersKeyReachesSarvamAndEachWordComesBackMarked() throws Exception {
        when(sarvam.transcribe(eq("sk_test"), any())).thenReturn("A cap of coffee");
        mvc.perform(multipart("/api/speech/check").file(RECORDING).param("target", "a cup  of coffee.")
                        .header("Authorization", token).header("X-Sarvam-Key", "sk_test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target").value("a cup of coffee."))
                .andExpect(jsonPath("$.heard").value("A cap of coffee"))
                .andExpect(jsonPath("$.match").value(false))
                .andExpect(jsonPath("$.words[1].word").value("cup"))
                .andExpect(jsonPath("$.words[1].ok").value(false))
                .andExpect(jsonPath("$.words[3].word").value("coffee"))
                .andExpect(jsonPath("$.words[3].ok").value(true));
    }

    @Test
    void withoutASarvamKeyOrALoginNothingIsSent() throws Exception {
        mvc.perform(multipart("/api/speech/check").file(RECORDING).param("target", "routine").header("Authorization", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message", Matchers.containsString("Sarvam API key")));
        mvc.perform(multipart("/api/speech/check").file(RECORDING).param("target", "routine").header("X-Sarvam-Key", "sk_test"))
                .andExpect(status().isUnauthorized());
        verify(sarvam, never()).transcribe(any(), any());
    }

    @Test
    void theBrowserIsAllowedToSendTheSarvamKeyHeader() throws Exception {
        mvc.perform(options("/api/speech/check").header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,x-sarvam-key"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Headers", Matchers.containsStringIgnoringCase("x-sarvam-key")));
    }
}
