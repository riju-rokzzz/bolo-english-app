package com.boloenglish.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Small helpers over Jackson trees; the tutor's data is JSON end to end, so most of the backend works on trees. */
@Component
public class Json {
    private static final Pattern OBJECT = Pattern.compile("\\{[\\s\\S]*\\}");
    private final ObjectMapper mapper;

    public Json(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public ObjectNode object() {
        return mapper.createObjectNode();
    }

    public ArrayNode array() {
        return mapper.createArrayNode();
    }

    /** The stored JSON object, or an empty one when the column is null, blank or not an object. */
    public ObjectNode parseObject(String text) {
        if (text == null || text.isBlank()) return object();
        try {
            JsonNode node = mapper.readTree(text);
            return node instanceof ObjectNode o ? o : object();
        } catch (JsonProcessingException e) {
            return object();
        }
    }

    public ArrayNode parseArray(String text) {
        if (text == null || text.isBlank()) return array();
        try {
            JsonNode node = mapper.readTree(text);
            return node instanceof ArrayNode a ? a : array();
        } catch (JsonProcessingException e) {
            return array();
        }
    }

    public JsonNode parseOrNull(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return mapper.readTree(text);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** A model's reply as a JSON object: the text itself, or the outermost {...} found inside it. */
    public ObjectNode parseModelObject(String content) {
        String text = content == null ? "" : content.trim();
        try {
            if (mapper.readTree(text) instanceof ObjectNode o) return o;
        } catch (JsonProcessingException ignored) {
            // fall through to the embedded object
        }
        Matcher m = OBJECT.matcher(text);
        if (m.find()) {
            try {
                if (mapper.readTree(m.group()) instanceof ObjectNode o) return o;
            } catch (JsonProcessingException ignored) {
                // reported below
            }
        }
        throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY,
                "The model did not return valid JSON: " + text.substring(0, Math.min(120, text.length())));
    }

    public String write(JsonNode node) {
        try {
            return mapper.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public String pretty(JsonNode node) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String text(JsonNode node, String field, String fallback) {
        JsonNode v = node == null ? null : node.get(field);
        if (v == null || v.isNull()) return fallback;
        String s = v.asText();
        return s.isBlank() ? fallback : s.trim();
    }

    public static Double number(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v != null && v.isNumber() ? v.asDouble() : null;
    }
}
