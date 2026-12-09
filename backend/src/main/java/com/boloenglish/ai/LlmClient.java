package com.boloenglish.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Asks the learner's chosen model for one JSON object. */
@Component
public class LlmClient {
    private static final String JSON_ONLY = "\n\nOutput only a single JSON object, no prose before or after it.";

    private final ProviderHttp http;
    private final Json json;

    public LlmClient(ProviderHttp http, Json json) {
        this.http = http;
        this.json = json;
    }

    /**
     * @param plain true when the request must not ask for a JSON response format (OpenAI audio models reject it);
     *              the reply is still parsed as JSON
     */
    public ObjectNode chatJson(Provider provider, String model, ProviderKeys keys, List<ChatMessage> messages,
                               double temperature, boolean plain) {
        String content = provider == Provider.CLAUDE
                ? claude(model, keys, messages)
                : openAiCompatible(provider, model, keys, messages, temperature, plain);
        return json.parseModelObject(content);
    }

    // ---- Claude, through the official SDK ----

    private String claude(String model, ProviderKeys keys, List<ChatMessage> messages) {
        String key = ProviderHttp.requireKey(Provider.CLAUDE, keys);
        String system = messages.stream().filter(m -> m.role().equals("system")).map(ChatMessage::text)
                .collect(Collectors.joining("\n\n"));

        // the Messages API wants user / assistant turns starting with the user; the tutor always speaks last here,
        // so the final turn must be the user's as well (a trailing assistant turn would be a prefill)
        List<String[]> turns = new ArrayList<>();
        for (ChatMessage m : messages) {
            if (m.role().equals("system") || m.text() == null) continue;
            String role = m.role().equals("assistant") ? "assistant" : "user";
            if (!turns.isEmpty() && turns.get(turns.size() - 1)[0].equals(role))
                turns.get(turns.size() - 1)[1] += "\n\n" + m.text();
            else turns.add(new String[]{role, m.text()});
        }
        if (turns.isEmpty() || !turns.get(0)[0].equals("user")) turns.add(0, new String[]{"user", "(Session starts.)"});
        if (turns.get(turns.size() - 1)[0].equals("assistant")) turns.add(new String[]{"user", "(Continue.)"});

        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(16000L)
                .system(system + JSON_ONLY)
                // a spoken conversation needs a quick answer; low effort keeps the turn short on every current model
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build());
        for (String[] turn : turns) {
            if (turn[0].equals("user")) params.addUserMessage(turn[1]);
            else params.addAssistantMessage(turn[1]);
        }

        AnthropicClient client = AnthropicOkHttpClient.builder().apiKey(key).build();
        try {
            Message response = client.messages().create(params.build());
            if (response.stopReason().map(StopReason.REFUSAL::equals).orElse(false))
                throw new ApiException(HttpStatus.BAD_GATEWAY,
                        "Claude declined to answer that turn. Rephrase it, or switch the Claude model in ⚙ Settings.");
            return response.content().stream().flatMap(block -> block.text().stream()).map(t -> t.text())
                    .collect(Collectors.joining());
        } catch (AnthropicServiceException e) {
            throw ApiException.provider(Provider.CLAUDE.label(), e.statusCode(), claudeMessage(e));
        } catch (AnthropicIoException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Claude could not be reached. Try again in a moment.");
        } finally {
            client.close();
        }
    }

    private static String claudeMessage(AnthropicServiceException e) {
        return switch (e.statusCode()) {
            case 401 -> "the Claude API key was not accepted. Check it in ⚙ Settings.";
            case 403 -> "this Claude API key is not allowed to use that model.";
            case 404 -> "that Claude model is not available on this key. Pick another in ⚙ Settings.";
            case 429 -> "Claude rate limit or credit limit reached. Wait a moment, or check your Claude billing.";
            default -> e.getMessage() == null ? "request failed" : e.getMessage();
        };
    }

    // ---- OpenAI and Groq, over the OpenAI-compatible chat API ----

    private String openAiCompatible(Provider provider, String model, ProviderKeys keys, List<ChatMessage> messages,
                                    double temperature, boolean plain) {
        ObjectNode body = json.object();
        body.put("model", model);
        ArrayNode list = body.putArray("messages");
        for (ChatMessage m : messages) {
            ObjectNode o = list.addObject();
            o.put("role", m.role());
            if (m.parts() != null) o.set("content", m.parts());
            else o.put("content", m.text());
        }
        if (!plain) body.putObject("response_format").put("type", "json_object");
        // newer OpenAI models reject a temperature; Groq and the gpt-4 family take it
        if (provider == Provider.GROQ || model.startsWith("gpt-4")) body.put("temperature", temperature);

        String raw;
        try {
            raw = http.postJson(provider, keys, "/chat/completions", body);
        } catch (ApiException e) {
            // a model without JSON mode: ask again without it, the reply is parsed as JSON either way
            String message = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
            if (plain || !(message.contains("response_format") || message.contains("json"))) throw e;
            body.remove("response_format");
            raw = http.postJson(provider, keys, "/chat/completions", body);
        }
        JsonNode parsed = json.parseOrNull(raw);
        return parsed == null ? "" : parsed.path("choices").path(0).path("message").path("content").asText("");
    }
}
