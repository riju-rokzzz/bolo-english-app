package com.boloenglish.pronunciation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.boloenglish.common.ApiException;
import com.boloenglish.common.Json;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** The client against a stand-in for the Python service that answers what the test scripts. */
class PronunciationClientTest {
    private static final Json JSON = new Json(new ObjectMapper());
    private static final String ANSWER = """
            {"text":"think it","score":79,"words":[
              {"word":"think","score":58,"ok":false,"phones":[
                {"expected":"θ","heard":"t","score":0,"ok":false,"start":0.12,"end":0.14},
                {"expected":"k","heard":null,"score":0,"ok":false,"start":0.44,"end":0.46}]},
              {"word":"it","score":100,"ok":true,"phones":[
                {"expected":"ɪ","heard":"ɪ","score":100,"ok":true,"start":0.6,"end":0.62}]}]}""";

    private HttpServer server;
    private final AtomicReference<String> seenKey = new AtomicReference<>();
    private final AtomicReference<String> seenBody = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String body = ANSWER;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/assessments", exchange -> {
            seenKey.set(exchange.getRequestHeaders().getFirst("X-Api-Key"));
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private PronunciationClient client() {
        // host:port without a scheme, as Render hands it over
        return new PronunciationClient(JSON, "127.0.0.1:" + server.getAddress().getPort(), " secret ");
    }

    private ApiException failure() {
        return assertThrows(ApiException.class, () -> client().assess(new byte[2000], "think it"));
    }

    @Test
    void theRecordingAndTheTextAreSentWithTheSecretAndTheAnswerIsRead() {
        PronunciationAssessment result = client().assess(new byte[2000], "think it");

        assertEquals("secret", seenKey.get());
        assertTrue(seenBody.get().contains("name=\"file\"; filename=\"speech.wav\""));
        assertTrue(seenBody.get().contains("name=\"text\""));
        assertEquals(79, result.score());
        assertFalse(result.ok());
        PronunciationAssessment.Word think = result.words().get(0);
        assertEquals(new PronunciationAssessment.Sound("θ", "t", 0, false), think.sounds().get(0));
        assertNull(think.sounds().get(1).heard());
        assertTrue(result.words().get(1).ok());
    }

    @Test
    void whatTheServiceCannotScoreIsToldToTheLearnerInItsOwnWords() {
        status = 422;
        body = "{\"error\":{\"status\":422,\"message\":\"That recording was too short.\"}}";
        ApiException e = failure();
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
        assertEquals("That recording was too short.", e.getMessage());
    }

    @Test
    void aWrongSecretOrABusyServiceIsNotMistakenForAnExpiredLogin() {
        status = 401;
        body = "{\"error\":{\"status\":401,\"message\":\"Missing or wrong API key.\"}}";
        assertEquals(HttpStatus.BAD_GATEWAY, failure().getStatus());
        status = 503;
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure().getStatus());
    }

    @Test
    void anAnswerThatBreaksTheContractIsRefused() {
        for (String broken : new String[]{
                "not json",
                "{\"text\":\"think\",\"score\":50}",
                "{\"text\":\"think\",\"score\":50,\"words\":[]}",
                "{\"text\":\"think\",\"score\":500,\"words\":[{\"word\":\"think\",\"score\":50,\"ok\":true,\"phones\":[{\"expected\":\"θ\",\"heard\":\"θ\",\"score\":50,\"ok\":true}]}]}",
                "{\"text\":\"think\",\"score\":50,\"words\":[{\"word\":\"think\",\"score\":50,\"ok\":true,\"phones\":[]}]}",
                "{\"text\":\"think\",\"score\":50,\"words\":[{\"word\":\"think\",\"score\":50,\"phones\":[{\"expected\":\"θ\",\"heard\":\"θ\",\"score\":50,\"ok\":true}]}]}"}) {
            body = broken;
            ApiException e = failure();
            assertEquals(HttpStatus.BAD_GATEWAY, e.getStatus(), broken);
            assertTrue(e.getMessage().contains("could not be read"), broken);
        }
    }

    @Test
    void aServiceThatIsDownIsReportedAndOneThatIsNotConfiguredIsSwitchedOff() {
        int port = server.getAddress().getPort();
        server.stop(0);
        ApiException down = assertThrows(ApiException.class,
                () -> new PronunciationClient(JSON, "http://127.0.0.1:" + port + "/", "secret").assess(new byte[2000], "think"));
        assertEquals(HttpStatus.BAD_GATEWAY, down.getStatus());

        PronunciationClient off = new PronunciationClient(JSON, "  ", "");
        assertFalse(off.available());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ApiException.class, () -> off.assess(new byte[2000], "think")).getStatus());
    }

    @Test
    void theAddressIsTakenAsAUrlOrAsHostAndPort() {
        assertEquals("http://boloenglish-python:10000", PronunciationClient.baseUrl("boloenglish-python:10000"));
        assertEquals("https://example.com", PronunciationClient.baseUrl(" https://example.com/ "));
        assertEquals("", PronunciationClient.baseUrl(null));
    }
}
