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

/** HTTP access to the OpenAI-compatible providers (OpenAI and Groq) with the learner's key. */
@Component
public class ProviderHttp {
    private final RestClient rest;
    private final Json json;

    public ProviderHttp(Json json) {
        this.json = json;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(120));
        this.rest = RestClient.builder().requestFactory(factory).build();
    }

    public String postJson(Provider provider, ProviderKeys keys, String path, JsonNode body) {
        String key = requireKey(provider, keys);
        try {
            return rest.post().uri(provider.baseUrl() + path)
                    .header("Authorization", "Bearer " + key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.write(body))
                    .retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            throw translate(provider, e);
        } catch (ResourceAccessException e) {
            throw unreachable(provider);
        }
    }

    public byte[] postJsonForBytes(Provider provider, ProviderKeys keys, String path, JsonNode body) {
        String key = requireKey(provider, keys);
        try {
            return rest.post().uri(provider.baseUrl() + path)
                    .header("Authorization", "Bearer " + key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.write(body))
                    .retrieve().body(byte[].class);
        } catch (RestClientResponseException e) {
            throw translate(provider, e);
        } catch (ResourceAccessException e) {
            throw unreachable(provider);
        }
    }

    /** A multipart upload of one audio file plus plain form fields (speech-to-text). */
    public String postAudio(Provider provider, ProviderKeys keys, String path, byte[] audio, String filename,
                            String model, String language) {
        String key = requireKey(provider, keys);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        form.add("model", model);
        form.add("language", language);
        try {
            return rest.post().uri(provider.baseUrl() + path)
                    .header("Authorization", "Bearer " + key)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            throw translate(provider, e);
        } catch (ResourceAccessException e) {
            throw unreachable(provider);
        }
    }

    public static String requireKey(Provider provider, ProviderKeys keys) {
        String key = keys.of(provider);
        if (key == null)
            throw ApiException.badRequest("No " + provider.label() + " API key – open ⚙ Settings and paste it.");
        return key;
    }

    private ApiException translate(Provider provider, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String message = "";
        JsonNode error = json.parseOrNull(e.getResponseBodyAsString());
        if (error != null) message = error.path("error").path("message").asText("");
        if (message.isBlank()) message = e.getStatusText();
        if (status == 429)
            message = (provider == Provider.GROQ ? "Groq free-tier limit reached – wait a minute and try again. "
                    : "OpenAI quota or rate limit reached. ") + message;
        return ApiException.provider(provider.label(), status, message);
    }

    private static ApiException unreachable(Provider provider) {
        return new ApiException(HttpStatus.BAD_GATEWAY, provider.label() + " could not be reached. Try again in a moment.");
    }
}
