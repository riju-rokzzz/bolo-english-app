package com.boloenglish.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import java.net.http.HttpClient;
import java.time.Duration;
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
 * Sarvam AI's speech recognition for Indian English, called with the learner's own Sarvam key. It is the ear of
 * the "say it" check: it writes down what it heard and the app compares that with what the learner meant to say.
 */
@Component
public class SarvamClient {
    private static final String BASE_URL = "https://api.sarvam.ai";
    private static final String MODEL = "saaras:v4";

    private final RestClient rest;
    private final Json json;

    public SarvamClient(Json json) {
        this.json = json;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.rest = RestClient.builder().requestFactory(factory).build();
    }

    /** What Sarvam heard in a short WAV recording, as written text; empty when it heard no speech. */
    public String transcribe(String key, byte[] wav) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(wav) {
            @Override
            public String getFilename() {
                return "speech.wav";
            }
        });
        form.add("model", MODEL);
        form.add("language_code", "en-IN");
        // word for word as spoken, without tidying the sentence up
        form.add("mode", "verbatim");
        try {
            String raw = rest.post().uri(BASE_URL + "/speech-to-text")
                    .header("api-subscription-key", key)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve().body(String.class);
            JsonNode parsed = json.parseOrNull(raw);
            return parsed == null ? "" : parsed.path("transcript").asText("").trim();
        } catch (RestClientResponseException e) {
            throw translate(e);
        } catch (ResourceAccessException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Sarvam could not be reached. Try again in a moment.");
        }
    }

    private ApiException translate(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String message = switch (status) {
            case 401, 403 -> "the Sarvam API key was not accepted. Check it in ⚙ Settings.";
            case 402 -> "the Sarvam credit is used up. Add credit in the Sarvam dashboard.";
            case 429 -> "Sarvam rate limit or credit limit reached. Wait a moment, or check your Sarvam credit.";
            default -> {
                JsonNode error = json.parseOrNull(e.getResponseBodyAsString());
                String detail = error == null ? "" : error.path("error").path("message").asText("");
                yield detail.isBlank() ? e.getStatusText() : detail;
            }
        };
        return ApiException.provider("Sarvam", status, message);
    }
}
