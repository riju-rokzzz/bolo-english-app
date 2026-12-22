package com.boloenglish.speech;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.ai.Provider;
import com.boloenglish.ai.ProviderKeys;
import com.boloenglish.ai.SarvamClient;
import com.boloenglish.ai.SpeechClient;
import com.boloenglish.auth.UserService;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.boloenglish.tutor.PromptBuilder;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/speech")
public class SpeechController {
    private static final Logger log = LoggerFactory.getLogger(SpeechController.class);
    private static final int MAX_SPOKEN_TEXT = 4000;
    private static final int MAX_CHECK_TEXT = 300;

    private final SpeechClient speech;
    private final SarvamClient sarvam;
    private final UserService users;
    private final PromptBuilder prompts;
    private final Catalog catalog;
    private final Json json;

    public SpeechController(SpeechClient speech, SarvamClient sarvam, UserService users, PromptBuilder prompts, Catalog catalog, Json json) {
        this.speech = speech;
        this.sarvam = sarvam;
        this.users = users;
        this.prompts = prompts;
        this.catalog = catalog;
        this.json = json;
    }

    /**
     * Turns a recording into text and, when the learner has an OpenAI key and pronunciation grading on, has the
     * audio model listen to it at the same time. A failed pronunciation check never fails the turn: the text
     * comes back with a note saying why the check is missing.
     */
    @PostMapping(path = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ObjectNode transcribe(@AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file,
                                 @RequestParam(defaultValue = "B1") String level,
                                 @RequestParam(defaultValue = "true") boolean assess,
                                 HttpServletRequest request) throws IOException {
        ObjectNode settings = users.settings(users.current(jwt));
        ProviderKeys keys = ProviderKeys.from(request);
        byte[] wav = file.getBytes();
        if (wav.length < 1000) throw ApiException.badRequest("That recording was too short.");

        // speech-to-text: OpenAI when it is the brain; otherwise Groq Whisper (free), or OpenAI when that is the only key
        boolean openAiBrain = Provider.of(settings.path("provider").asText()) == Provider.OPENAI;
        Provider stt = openAiBrain ? Provider.OPENAI : keys.has(Provider.GROQ) ? Provider.GROQ
                : keys.has(Provider.OPENAI) ? Provider.OPENAI : Provider.GROQ;
        String levelCode = catalog.hasLevel(level) ? level : "B1";

        CompletableFuture<String> text = CompletableFuture.supplyAsync(
                () -> speech.transcribe(stt, settings.path("stt").asText(), keys, wav));
        CompletableFuture<ObjectNode> pronunciation = null;
        if (assess && settings.path("pron").asBoolean() && keys.has(Provider.OPENAI))
            pronunciation = CompletableFuture.supplyAsync(() -> speech.assessPronunciation(settings.path("audio").asText(), keys, wav,
                    prompts.pronunciation(levelCode, settings.path("strict").asText("standard"))));

        ObjectNode out = json.object();
        try {
            out.put("text", text.join());
        } catch (CompletionException e) {
            if (e.getCause() instanceof ApiException api) throw api;
            throw e;
        }
        out.putNull("pronunciation");
        if (pronunciation != null) {
            try {
                out.set("pronunciation", pronunciation.join());
            } catch (CompletionException e) {
                String message = e.getCause() == null ? "" : String.valueOf(e.getCause().getMessage());
                log.info("Pronunciation check failed: {}", message);
                out.put("pronunciationError", message.length() > 200 ? message.substring(0, 200) : message);
            }
        }
        return out;
    }

    /**
     * The "say it" check: the learner says a word or a sentence they were shown, Sarvam writes down what it
     * heard, and each word of the target comes back marked as heard or not.
     */
    @PostMapping(path = "/check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ObjectNode check(@AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file,
                            @RequestParam String target, HttpServletRequest request) throws IOException {
        users.current(jwt);
        ProviderKeys keys = ProviderKeys.from(request);
        if (keys.sarvam() == null) throw ApiException.badRequest("No Sarvam API key – open ⚙ Settings and paste it.");
        String wanted = target.replaceAll("\\s+", " ").trim();
        if (wanted.isEmpty() || wanted.length() > MAX_CHECK_TEXT) throw ApiException.badRequest("Nothing to check.");
        byte[] wav = file.getBytes();
        if (wav.length < 1000) throw ApiException.badRequest("That recording was too short.");

        String heard = sarvam.transcribe(keys.sarvam(), wav);
        SpokenCheck.Result result = SpokenCheck.compare(wanted, heard);
        ObjectNode out = json.object();
        out.put("target", wanted);
        out.put("heard", heard);
        out.put("match", result.match());
        ArrayNode words = out.putArray("words");
        for (SpokenCheck.Word word : result.words()) words.addObject().put("word", word.word()).put("ok", word.ok());
        return out;
    }

    /** The tutor's voice. Returns one audio file: MP3 from OpenAI, WAV from Groq. */
    @PostMapping("/tts")
    public ResponseEntity<byte[]> tts(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body, HttpServletRequest request) {
        ObjectNode settings = users.settings(users.current(jwt));
        ProviderKeys keys = ProviderKeys.from(request);
        String text = Json.text(body, "text", "");
        if (text.isEmpty()) throw ApiException.badRequest("Nothing to say.");
        if (text.length() > MAX_SPOKEN_TEXT) text = text.substring(0, MAX_SPOKEN_TEXT);
        boolean slow = body.path("slow").asBoolean(false);
        JsonNode tutor = catalog.tutor(Json.text(body, "tutorId", settings.path("tutor").asText()));

        SpeechClient.Audio audio = "openai".equals(Json.text(body, "source", "groq"))
                ? speech.openAiSpeech(settings.path("tts").asText(), tutor.get("voice").asText(), keys, text, slow,
                        "indian".equals(settings.path("accent").asText()))
                : speech.groqSpeech(tutor.get("gvoice").asText(), keys, text, slow);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(audio.contentType()))
                .cacheControl(CacheControl.noStore()).body(audio.bytes());
    }
}
