package com.boloenglish.pronunciation;

import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * The Python pronunciation service (python-service/ in this repository), called over HTTP with the secret
 * the two share. It is this server's own service, not a provider the learner brings a key for.
 */
@Component
public class PronunciationClient implements PronunciationAssessor {
    private static final Logger log = LoggerFactory.getLogger(PronunciationClient.class);

    private final RestClient rest;
    private final Json json;
    private final String baseUrl;
    private final String apiKey;

    public PronunciationClient(Json json, @Value("${app.pronunciation.url:}") String url,
                               @Value("${app.pronunciation.api-key:}") String apiKey) {
        this.json = json;
        this.baseUrl = baseUrl(url);
        this.apiKey = apiKey.trim();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.rest = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public boolean available() {
        return !baseUrl.isEmpty();
    }

    @Override
    public PronunciationAssessment assess(byte[] wav, String text) {
        if (!available())
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The pronunciation check is not set up on this server.");
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(wav) {
            @Override
            public String getFilename() {
                return "speech.wav";
            }
        });
        form.add("text", text);
        String raw;
        try {
            raw = rest.post().uri(baseUrl + "/v1/assessments")
                    .header("X-Api-Key", apiKey)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            throw translate(e);
        } catch (ResourceAccessException e) {
            log.warn("The pronunciation service could not be reached: {}", e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The pronunciation check could not be reached. Try again in a moment.");
        }
        try {
            return read(json.parseOrNull(raw));
        } catch (IllegalArgumentException e) {
            log.error("The pronunciation service broke its contract: {}", e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The pronunciation check gave an answer that could not be read.");
        }
    }

    /** The service's answer as an assessment; IllegalArgumentException when it is not what the service promises. */
    static PronunciationAssessment read(JsonNode body) {
        if (body == null || !body.path("words").isArray()) throw new IllegalArgumentException("no words in the answer");
        List<PronunciationAssessment.Word> words = new ArrayList<>();
        for (JsonNode word : body.get("words")) {
            List<PronunciationAssessment.Sound> sounds = new ArrayList<>();
            for (JsonNode phone : word.path("phones"))
                sounds.add(new PronunciationAssessment.Sound(phone.path("expected").asText(""),
                        phone.path("heard").isNull() ? null : phone.path("heard").asText(""),
                        score(phone), flag(phone)));
            words.add(new PronunciationAssessment.Word(word.path("word").asText(""), score(word), flag(word), sounds));
        }
        return new PronunciationAssessment(body.path("text").asText(""), score(body), words);
    }

    private static int score(JsonNode node) {
        if (!node.path("score").isInt()) throw new IllegalArgumentException("a score is missing");
        return node.get("score").asInt();
    }

    private static boolean flag(JsonNode node) {
        if (!node.path("ok").isBoolean()) throw new IllegalArgumentException("an ok flag is missing");
        return node.get("ok").asBoolean();
    }

    private ApiException translate(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        JsonNode error = json.parseOrNull(e.getResponseBodyAsString());
        String message = error == null ? "" : error.path("error").path("message").asText("");
        // the recording or the text cannot be scored: the service's message is written for the learner
        if ((status == 413 || status == 422) && !message.isBlank()) return ApiException.badRequest(message);
        if (status == 503)
            return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The pronunciation check is busy. Try again in a moment.");
        log.error("The pronunciation service answered {}: {}", status, message);
        return new ApiException(HttpStatus.BAD_GATEWAY, status == 401 || status == 403
                ? "The pronunciation check is not set up correctly on this server."
                : "The pronunciation check failed. Try again in a moment.");
    }

    /** Render hands over "host:port" for a private service; a full URL is taken as it is. */
    static String baseUrl(String configured) {
        String url = configured == null ? "" : configured.trim().replaceAll("/+$", "");
        return url.isEmpty() || url.contains("://") ? url : "http://" + url;
    }
}
