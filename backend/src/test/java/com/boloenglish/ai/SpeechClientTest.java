package com.boloenglish.ai;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpeechClientTest {

    private static byte[] wav(byte[] samples) {
        ByteBuffer b = ByteBuffer.allocate(44 + samples.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + samples.length).put("WAVE".getBytes(StandardCharsets.US_ASCII));
        b.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(24000).putInt(48000).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(samples.length).put(samples);
        return b.array();
    }

    @Test
    void wavFilesAreJoinedIntoOneWithAllSamplesInOrder() {
        byte[] joined = SpeechClient.joinWavs(List.of(wav(new byte[]{1, 2, 3, 4}), wav(new byte[]{5, 6})));
        assertEquals(44 + 6, joined.length);
        assertEquals("RIFF", new String(joined, 0, 4, StandardCharsets.US_ASCII));
        assertEquals(6, ByteBuffer.wrap(joined, 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
        assertEquals(24000, ByteBuffer.wrap(joined, 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
        assertArrayEquals(new byte[]{1, 2, 3, 4, 5, 6}, Arrays.copyOfRange(joined, 44, 50));
    }

    @Test
    void longTextIsCutIntoShortPiecesAtSentenceEndsWithoutLosingWords() {
        String text = "Good morning! " + "This is a fairly long sentence about nothing in particular that keeps going. ".repeat(6) + "Shall we begin?";
        List<String> chunks = SpeechClient.chunks(text);
        assertTrue(chunks.size() > 2);
        chunks.forEach(c -> assertTrue(c.length() <= 180, c));
        assertEquals(text.replaceAll("\\s+", " ").trim(), String.join(" ", chunks));
        assertEquals(List.of("Hello there."), SpeechClient.chunks("Hello there."));
    }
}
