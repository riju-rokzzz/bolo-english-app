package com.boloenglish.pronunciation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** The apps learn from the catalog whether this server can check pronunciation sound by sound. */
class PronunciationFeatureTest {

    @Nested
    @SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:featureoff;MODE=PostgreSQL")
    @AutoConfigureMockMvc
    class WithoutAService {
        @Autowired
        MockMvc mvc;

        @Test
        void theCheckIsNotOffered() throws Exception {
            mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.features.pronunciation").value(false))
                    .andExpect(jsonPath("$.levels").isArray());
        }
    }

    @Nested
    @SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:featureon;MODE=PostgreSQL",
            "app.pronunciation.url=boloenglish-python:10000", "app.pronunciation.api-key=secret"})
    @AutoConfigureMockMvc
    class WithAService {
        @Autowired
        MockMvc mvc;

        @Test
        void theCheckIsOffered() throws Exception {
            mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.features.pronunciation").value(true));
        }
    }
}
