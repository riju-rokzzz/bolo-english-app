package com.boloenglish.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.boloenglish.catalog.Catalog;
import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Speech-to-text, text-to-speech and the optional listen-to-the-audio pronunciation check. */
@Component
public class SpeechClient {
    private static final Pattern SENTENCE = Pattern.compile("[^.!?]+[.!?]+[\"')\\]]?|[^.!?]+$");
    private static final int GROQ_TTS_MAX = 180; // the Groq voice model takes short inputs only

    private final ProviderHttp http;
    private final LlmClient llm;
    private final Catalog catalog;
    private final Json json;

    public SpeechClient(ProviderHttp http, LlmClient llm, Catalog catalog, Json json) {
        this.http = http;
        this.llm = llm;
        this.catalog = catalog;
        this.json = json;
    }

    public String transcribe(Provider provider, String openAiModel, ProviderKeys keys, byte[] wav) {
        String model = provider == Provider.OPENAI ? openAiModel : catalog.speech("groqStt");
        String raw = http.postAudio(provider, keys, "/audio/transcriptions", wav, "speech.wav", model, "en");
        JsonNode parsed = json.parseOrNull(raw);
        return parsed == null ? "" : parsed.path("text").asText("");
    }

    /** OpenAI audio model listening to the recording itself. */
    public ObjectNode assessPronunciation(String audioModel, ProviderKeys keys, byte[] wav, String systemPrompt) {
        ArrayNode parts = json.array();
        parts.addObject().put("type", "text").put("text", "Assess my pronunciation in this recording. Reply with JSON only.");
        ObjectNode audio = parts.addObject().put("type", "input_audio").putObject("input_audio");
        audio.put("data", Base64.getEncoder().encodeToString(wav));
        audio.put("format", "wav");
        return llm.chatJson(Provider.OPENAI, audioModel, keys,
                List.of(ChatMessage.system(systemPrompt), ChatMessage.userParts(parts)), 0.3, true);
    }

    public record Audio(byte[] bytes, String contentType) {}

    /** @param indian whether the voice should speak with an Indian English accent instead of its own */
    public Audio openAiSpeech(String model, String voice, ProviderKeys keys, String text, boolean slow, boolean indian) {
        ObjectNode body = json.object();
        body.put("model", model);
        body.put("voice", voice);
        body.put("input", text.length() > 2000 ? text.substring(0, 2000) : text);
        body.put("response_format", "mp3");
        body.put("instructions", (slow
                ? "Pronounce this slowly and very clearly, articulating every syllable with correct word stress, as a pronunciation model for a learner. Say it twice: once slowly, then at natural speed."
                : "Speak clearly and naturally, at a relaxed pace suitable for an English learner.")
                + (indian ? " Speak with a natural, educated Indian English accent, the way a well-spoken teacher from India sounds: clear and easy to follow, never exaggerated." : ""));
        return new Audio(http.postJsonForBytes(Provider.OPENAI, keys, "/audio/speech", body), "audio/mpeg");
    }

    /** Groq voice: the text is cut into sentence-sized pieces, spoken in parallel and joined into one WAV. */
    public Audio groqSpeech(String voice, ProviderKeys keys, String text, boolean slow) {
        List<String> chunks = chunks(slow ? text + " ... " + text : text);
        List<CompletableFuture<byte[]>> calls = chunks.stream().map(chunk -> CompletableFuture.supplyAsync(() -> {
            ObjectNode body = json.object();
            body.put("model", catalog.speech("groqTts"));
            body.put("voice", voice);
            body.put("input", chunk);
            body.put("response_format", "wav");
            return http.postJsonForBytes(Provider.GROQ, keys, "/audio/speech", body);
        })).toList();
        List<byte[]> wavs = new ArrayList<>();
        try {
            for (CompletableFuture<byte[]> call : calls) wavs.add(call.join());
        } catch (CompletionException e) {
            if (e.getCause() instanceof ApiException api) throw api;
            throw e;
        }
        return new Audio(joinWavs(wavs), "audio/wav");
    }

    static List<String> chunks(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = SENTENCE.matcher(text.replaceAll("\\s+", " "));
        String current = "";
        while (m.find()) {
            String s = m.group().trim();
            if (s.isEmpty()) continue;
            while (s.length() > GROQ_TTS_MAX) {
                int cut = s.lastIndexOf(' ', GROQ_TTS_MAX);
                int at = cut > 40 ? cut : GROQ_TTS_MAX;
                out.add(s.substring(0, at));
                s = s.substring(at).trim();
            }
            String joined = (current + " " + s).trim();
            if (joined.length() <= GROQ_TTS_MAX) current = joined;
            else {
                if (!current.isEmpty()) out.add(current);
                current = s;
            }
        }
        if (!current.isEmpty()) out.add(current);
        if (out.isEmpty()) out.add(text.trim());
        return out;
    }

    /** Concatenates PCM WAV files that share one format: the first file's format chunk, every file's samples. */
    static byte[] joinWavs(List<byte[]> wavs) {
        if (wavs.size() == 1) return wavs.get(0);
        byte[] format = null;
        ByteArrayOutputStream samples = new ByteArrayOutputStream();
        for (byte[] wav : wavs) {
            int pos = 12; // past "RIFF" <size> "WAVE"
            if (wav == null || wav.length < 12 || !tag(wav, 0).equals("RIFF"))
                throw new ApiException(HttpStatus.BAD_GATEWAY, "The voice service returned audio that could not be read.");
            while (pos + 8 <= wav.length) {
                String id = tag(wav, pos);
                long declared = ByteBuffer.wrap(wav, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFFL;
                int start = pos + 8;
                // a streamed WAV may declare an open-ended data size; take what is actually there
                int size = (int) Math.min(declared, wav.length - start);
                if (id.equals("fmt ") && format == null) format = java.util.Arrays.copyOfRange(wav, start, start + size);
                if (id.equals("data")) {
                    samples.write(wav, start, size);
                    break;
                }
                pos = start + size + (size & 1);
            }
        }
        if (format == null)
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The voice service returned audio that could not be read.");
        byte[] data = samples.toByteArray();
        ByteBuffer out = ByteBuffer.allocate(12 + 8 + format.length + 8 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(4 + 8 + format.length + 8 + data.length)
                .put("WAVE".getBytes(StandardCharsets.US_ASCII))
                .put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(format.length).put(format)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(data.length).put(data);
        return out.array();
    }

    private static String tag(byte[] bytes, int at) {
        return new String(bytes, at, 4, StandardCharsets.US_ASCII);
    }
}
