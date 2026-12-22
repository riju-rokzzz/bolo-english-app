package com.boloenglish.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * The tutor's fixed data (levels, scenarios, topics, modes, tutors, model choices), held once in catalog.json.
 * The backend builds its prompts from it and the apps render their pickers from the same file.
 */
@Component
public class Catalog {
    private final JsonNode root;

    public Catalog(ObjectMapper mapper) throws IOException {
        try (InputStream in = new ClassPathResource("catalog.json").getInputStream()) {
            this.root = mapper.readTree(in);
        }
    }

    public JsonNode root() {
        return root;
    }

    public boolean hasLevel(String code) {
        for (JsonNode level : root.get("levels")) if (level.get("code").asText().equals(code)) return true;
        return false;
    }

    /** The level with that code, Intermediate when it is unknown. */
    public JsonNode level(String code) {
        for (JsonNode level : root.get("levels")) if (level.get("code").asText().equals(code)) return level;
        return level("B1");
    }

    public String scenario(String key) {
        JsonNode v = root.get("scenarios").get(key);
        return v == null ? root.get("scenarios").get("casual").asText() : v.asText();
    }

    public boolean hasScenario(String key) {
        return root.get("scenarios").has(key);
    }

    public String examTopic(String key) {
        JsonNode v = root.get("examTopics").get(key);
        return v == null ? root.get("examTopics").get("general").asText() : v.asText();
    }

    public boolean hasExamTopic(String key) {
        return root.get("examTopics").has(key);
    }

    public boolean hasMode(String mode) {
        return root.get("modes").has(mode);
    }

    public JsonNode modePreset(String mode) {
        return root.get("modes").get(mode).get("preset");
    }

    public String strict(String key) {
        JsonNode v = root.get("strict").get(key);
        return v == null ? root.get("strict").get("standard").asText() : v.asText();
    }

    /** The tutor with that id, the first tutor when it is unknown. */
    public JsonNode tutor(String id) {
        for (JsonNode tutor : root.get("tutors")) if (tutor.get("id").asText().equals(id)) return tutor;
        return root.get("tutors").get(0);
    }

    /** The English name of the learner's own language ("Bengali"), or null when they chose none or it is unknown. */
    public String language(String id) {
        if (id == null || id.equals("none")) return null;
        for (JsonNode language : root.get("languages")) if (language.get("id").asText().equals(id)) return language.get("name").asText();
        return null;
    }

    public JsonNode placement() {
        return root.get("placement");
    }

    /** What a learner has to show to be moved up a level, see {@code LevelRules}. */
    public JsonNode promotion() {
        return root.get("promotion");
    }

    public ObjectNode defaultSettings() {
        return root.get("defaultSettings").deepCopy();
    }

    // ---- debate and group discussion ----

    /** The debate motions; only the simply worded ones when {@code basicOnly}. */
    public List<JsonNode> motions(boolean basicOnly) {
        return listed(root.get("debate").get("motions"), basicOnly);
    }

    /** The motion with that id, or null. */
    public JsonNode motion(String id) {
        return byId(root.get("debate").get("motions"), id);
    }

    public List<JsonNode> gdTopics(boolean basicOnly) {
        return listed(root.get("gd").get("topics"), basicOnly);
    }

    /** The group discussion topic with that id, or null. */
    public JsonNode gdTopic(String id) {
        return byId(root.get("gd").get("topics"), id);
    }

    /** How a participant with that role behaves in a group discussion. */
    public String gdRole(String role) {
        return root.get("gd").get("roles").path(role).asText("");
    }

    /** The group discussion roles, in the order they are handed out. */
    public List<String> gdRoles() {
        List<String> roles = new ArrayList<>();
        root.get("gd").get("roles").fieldNames().forEachRemaining(roles::add);
        return roles;
    }

    /** Seconds the learner has for an opening, rebuttal or closing speech. */
    public int debateTimeLimit(String phase) {
        return root.get("debate").get("timeLimits").path(phase).asInt(60);
    }

    public int gdMinutes() {
        return root.get("gd").get("minutes").asInt(10);
    }

    public int gdMaxBeats() {
        return root.get("gd").get("maxBeats").asInt(20);
    }

    /** Greetings practice: its situations, how many scenes a session has and how long a scene may run. */
    public JsonNode greet() {
        return root.get("greet");
    }

    private static List<JsonNode> listed(JsonNode items, boolean basicOnly) {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode item : items) if (!basicOnly || item.path("basic").asBoolean()) out.add(item);
        return out;
    }

    private static JsonNode byId(JsonNode items, String id) {
        for (JsonNode item : items) if (item.get("id").asText().equals(id)) return item;
        return null;
    }

    public String speech(String key) {
        return root.get("speech").get(key).asText();
    }
}
