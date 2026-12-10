package com.boloenglish.dictionary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.ai.ChatMessage;
import com.boloenglish.ai.LlmClient;
import com.boloenglish.ai.ProviderKeys;
import com.boloenglish.auth.UserService;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.boloenglish.tutor.PromptBuilder;
import com.boloenglish.tutor.TutorService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The word help a learner can ask for in the middle of a conversation: how a word is said and what it means. */
@RestController
@RequestMapping("/api/dictionary")
public class DictionaryController {
    private static final int MAX_WORD = 60;
    private static final int MAX_WORDS = 5;
    private static final int MAX_CONTEXT = 300;
    /** Letters, with spaces, hyphens and apostrophes inside: a word or a short phrase. */
    private static final Pattern WORD = Pattern.compile("\\p{L}[\\p{L}'’ -]*");

    private final LlmClient llm;
    private final UserService users;
    private final PromptBuilder prompts;
    private final Catalog catalog;
    private final Json json;

    public DictionaryController(LlmClient llm, UserService users, PromptBuilder prompts, Catalog catalog, Json json) {
        this.llm = llm;
        this.users = users;
        this.prompts = prompts;
        this.catalog = catalog;
        this.json = json;
    }

    /** One dictionary entry, written by the learner's chosen model for their level. */
    @PostMapping("/lookup")
    public ObjectNode lookup(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body, HttpServletRequest request) {
        ObjectNode settings = users.settings(users.current(jwt));
        ProviderKeys keys = ProviderKeys.from(request);

        String word = Json.text(body, "word", "").replaceAll("\\s+", " ");
        if (word.isEmpty()) throw ApiException.badRequest("Type a word to look up.");
        if (word.length() > MAX_WORD || word.split(" ").length > MAX_WORDS || !WORD.matcher(word).matches())
            throw ApiException.badRequest("Look up one word or a short phrase, letters only.");
        String level = Json.text(body, "level", "B1");
        String context = clip(Json.text(body, "context", "").replaceAll("\\s+", " "), MAX_CONTEXT);

        // the learner's own language, when they chose one in Settings: the entry then carries the word in it
        String language = catalog.language(settings.path("myLang").asText());

        String question = "Word: " + word + (context.isEmpty() ? "" : "\nSentence it came from: " + context);
        ObjectNode r = llm.chatJson(TutorService.provider(settings), TutorService.model(settings), keys,
                List.of(ChatMessage.system(prompts.dictionary(catalog.hasLevel(level) ? level : "B1", language)), ChatMessage.user(question)),
                0.2, false);

        // only the known fields go back, each at a length the card can show
        ObjectNode out = json.object();
        String meaning = clip(Json.text(r, "meaning", ""), 300);
        boolean found = r.path("found").asBoolean(true) && !meaning.isEmpty();
        out.put("word", clip(Json.text(r, "word", word), MAX_WORD));
        out.put("found", found);
        if (found) {
            out.put("meaning", meaning);
            copy(r, out, "ipa", 80);
            copy(r, out, "respelling", 80);
            copy(r, out, "part", 30);
            copy(r, out, "example", 200);
            copy(r, out, "tip", 200);
            if (language != null) {
                copy(r, out, "translation", 120);
                if (out.has("translation")) out.put("translationLanguage", language);
            }
        } else {
            out.put("word", word);
            copy(r, out, "suggestion", MAX_WORD);
        }
        return out;
    }

    private static void copy(JsonNode from, ObjectNode to, String field, int max) {
        String value = Json.text(from, field, "");
        if (!value.isEmpty() && !value.equalsIgnoreCase("null")) to.put(field, clip(value, max));
    }

    private static String clip(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }
}
