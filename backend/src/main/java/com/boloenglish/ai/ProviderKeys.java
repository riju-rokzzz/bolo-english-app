package com.boloenglish.ai;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The learner's own API keys, read from the request headers of one call and passed straight to the provider.
 * They are never written to the database or to a log.
 */
public record ProviderKeys(String claude, String groq, String openai, String sarvam) {

    public static ProviderKeys from(HttpServletRequest request) {
        return new ProviderKeys(clean(request.getHeader("X-Claude-Key")), clean(request.getHeader("X-Groq-Key")),
                clean(request.getHeader("X-OpenAI-Key")), clean(request.getHeader("X-Sarvam-Key")));
    }

    public String of(Provider provider) {
        return switch (provider) {
            case CLAUDE -> claude;
            case GROQ -> groq;
            case OPENAI -> openai;
        };
    }

    public boolean has(Provider provider) {
        return of(provider) != null;
    }

    private static String clean(String value) {
        if (value == null) return null;
        String v = value.trim();
        return v.isEmpty() || v.length() > 400 ? null : v;
    }

    @Override
    public String toString() {
        return "ProviderKeys[redacted]";
    }
}
