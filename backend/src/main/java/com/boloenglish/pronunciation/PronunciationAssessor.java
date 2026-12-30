package com.boloenglish.pronunciation;

/**
 * Listens to a recording and scores each sound of the text the learner meant to say. The backend depends on
 * this, not on what does the listening, so the service behind it can be replaced without touching the rest.
 */
public interface PronunciationAssessor {

    /** Whether this server has something to do the listening. When false, {@link #assess} always fails. */
    boolean available();

    /**
     * @param wav  the recording: 16-bit PCM WAV
     * @param text the word or sentence the learner meant to say, not blank
     * @throws com.boloenglish.common.ApiException when the recording cannot be scored, with a message for the learner
     */
    PronunciationAssessment assess(byte[] wav, String text);
}
