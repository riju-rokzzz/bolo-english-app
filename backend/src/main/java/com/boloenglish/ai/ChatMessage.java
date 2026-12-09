package com.boloenglish.ai;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One message of a model conversation. {@code content} is plain text, or - for an OpenAI audio request only -
 * the JSON array of content parts.
 */
public record ChatMessage(String role, String text, JsonNode parts) {

    public static ChatMessage system(String text) {
        return new ChatMessage("system", text, null);
    }

    public static ChatMessage user(String text) {
        return new ChatMessage("user", text, null);
    }

    public static ChatMessage assistant(String text) {
        return new ChatMessage("assistant", text, null);
    }

    public static ChatMessage userParts(JsonNode parts) {
        return new ChatMessage("user", null, parts);
    }
}
