package com.boloenglish.pronunciation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.boloenglish.pronunciation.PronunciationAssessment.Sound;
import com.boloenglish.pronunciation.PronunciationAssessment.Word;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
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

/** The sound-by-sound "say it" check through the API, with the pronunciation service replaced by a scripted answer. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:pronunciation;MODE=PostgreSQL", "app.rate-limit-per-minute=1000"})
@AutoConfigureMockMvc
class PronunciationFlowTest {
    private static final MockMultipartFile RECORDING = new MockMultipartFile("file", "speech.wav", "audio/wav", new byte[2000]);

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @MockitoBean
    PronunciationAssessor assessor;

    private String token;

    @BeforeEach
    void signIn() throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"pron" + System.nanoTime() + "@example.com\",\"password\":\"correct-horse\",\"name\":\"Asha\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        token = "Bearer " + mapper.readTree(body).get("token").asText();
    }

    @Test
    void eachWordComesBackWithItsScoreAndTheSoundsThatWentWrongInPlainLetters() throws Exception {
        when(assessor.assess(any(), eq("I think so"))).thenReturn(new PronunciationAssessment("I think so", 71, List.of(
                new Word("I", 100, true, List.of(new Sound("aɪ", "aɪ", 100, true))),
                new Word("think", 44, false, List.of(new Sound("θ", "t", 0, false), new Sound("ɪ", "ɪ", 88, true),
                        new Sound("ŋ", "ŋ", 90, true), new Sound("k", null, 0, false))),
                new Word("so", 50, false, List.of(new Sound("s", "s", 100, true), new Sound("oʊ", "ɯ", 0, false))))));

        mvc.perform(multipart("/api/speech/pronunciation").file(RECORDING).param("target", " I  think so ").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target").value("I think so"))
                .andExpect(jsonPath("$.score").value(71))
                .andExpect(jsonPath("$.match").value(false))
                .andExpect(jsonPath("$.words[0].ok").value(true))
                .andExpect(jsonPath("$.words[0].issues").isEmpty())
                .andExpect(jsonPath("$.words[1].word").value("think"))
                .andExpect(jsonPath("$.words[1].score").value(44))
                .andExpect(jsonPath("$.words[1].issues.length()").value(2))
                .andExpect(jsonPath("$.words[1].issues[0].expected").value("th (as in think)"))
                .andExpect(jsonPath("$.words[1].issues[0].heard").value("t"))
                .andExpect(jsonPath("$.words[1].issues[0].tip", Matchers.containsString("between your teeth")))
                // a sound that was left out
                .andExpect(jsonPath("$.words[1].issues[1].expected").value("k"))
                .andExpect(jsonPath("$.words[1].issues[1].heard").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.words[1].issues[1].tip", Matchers.containsString("every sound")))
                // a sound with no plainer name is shown as it is
                .andExpect(jsonPath("$.words[2].issues[0].expected").value("oh"))
                .andExpect(jsonPath("$.words[2].issues[0].heard").value("ɯ"));
    }

    @Test
    void nothingIsScoredWithoutALoginOrSomethingToCheck() throws Exception {
        mvc.perform(multipart("/api/speech/pronunciation").file(RECORDING).param("target", "think"))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/speech/pronunciation").file(RECORDING).param("target", "   ").header("Authorization", token))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/speech/pronunciation").file(new MockMultipartFile("file", "speech.wav", "audio/wav", new byte[10]))
                        .param("target", "think").header("Authorization", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("That recording was too short."));
        verify(assessor, never()).assess(any(), any());
    }
}
