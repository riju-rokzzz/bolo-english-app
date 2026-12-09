package com.boloenglish.ai;

public enum Provider {
    CLAUDE("Claude", null),
    GROQ("Groq", "https://api.groq.com/openai/v1"),
    OPENAI("OpenAI", "https://api.openai.com/v1");

    private final String label;
    private final String baseUrl;

    Provider(String label, String baseUrl) {
        this.label = label;
        this.baseUrl = baseUrl;
    }

    public String label() {
        return label;
    }

    /** Base URL of the OpenAI-compatible HTTP API; null for Claude, which is called through its SDK. */
    public String baseUrl() {
        return baseUrl;
    }

    public static Provider of(String id) {
        return switch (id == null ? "" : id) {
            case "groq" -> GROQ;
            case "openai" -> OPENAI;
            default -> CLAUDE;
        };
    }
}
