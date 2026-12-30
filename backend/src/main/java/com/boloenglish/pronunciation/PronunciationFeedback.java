package com.boloenglish.pronunciation;

import com.boloenglish.common.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Turns an assessment into what the learner is shown: each word with its score and, for every sound that went
 * wrong, the sound in plain letters, what it sounded like and how to make it. The names and the tips are in
 * pronunciation-sounds.json.
 */
@Component
public class PronunciationFeedback {
    private final JsonNode names;
    private final JsonNode tips;
    private final String notHeard;
    private final Json json;

    public PronunciationFeedback(ObjectMapper mapper, Json json) throws IOException {
        this.json = json;
        try (InputStream in = new ClassPathResource("pronunciation-sounds.json").getInputStream()) {
            JsonNode root = mapper.readTree(in);
            this.names = root.get("names");
            this.tips = root.get("tips");
            this.notHeard = root.get("notHeard").asText();
        }
    }

    public ObjectNode describe(PronunciationAssessment assessment) {
        ObjectNode out = json.object();
        out.put("target", assessment.text());
        out.put("score", assessment.score());
        out.put("match", assessment.ok());
        ArrayNode words = out.putArray("words");
        for (PronunciationAssessment.Word word : assessment.words()) {
            ObjectNode w = words.addObject().put("word", word.word()).put("score", word.score()).put("ok", word.ok());
            ArrayNode issues = w.putArray("issues");
            for (PronunciationAssessment.Sound sound : word.sounds()) if (!sound.ok()) issues.add(issue(sound));
        }
        return out;
    }

    private ObjectNode issue(PronunciationAssessment.Sound sound) {
        ObjectNode issue = json.object().put("expected", name(sound.expected()));
        if (sound.heard() == null) return issue.putNull("heard").put("tip", notHeard);
        issue.put("heard", name(sound.heard()));
        JsonNode tip = tips.get(sound.expected());
        return tip == null ? issue.putNull("tip") : issue.put("tip", tip.asText());
    }

    /** The sound in letters a learner can read; the IPA symbol itself when it has no plainer name. */
    private String name(String sound) {
        JsonNode name = names.get(sound);
        return name == null ? sound : name.asText();
    }
}
