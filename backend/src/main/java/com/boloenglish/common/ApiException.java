package com.boloenglish.common;

import org.springframework.http.HttpStatus;

/** An error that is reported to the client as {@code {"error": {"status", "message"}}}. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, message);
    }

    /**
     * A failure reported by an AI provider. Sent as 502 so that a provider's own 401 (a wrong API key) is never
     * mistaken by the app for an expired login; a provider rate limit stays 429.
     */
    public static ApiException provider(String label, int providerStatus, String message) {
        HttpStatus status = providerStatus == 429 ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.BAD_GATEWAY;
        return new ApiException(status, label + " " + providerStatus + ": " + message);
    }
}
