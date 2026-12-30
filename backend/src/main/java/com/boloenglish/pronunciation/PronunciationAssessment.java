package com.boloenglish.pronunciation;

import java.util.List;

/**
 * How well a recording matched the sounds of the text the learner meant to say: a score for the whole of it,
 * for every word and for every sound. The records refuse values that make no sense, so whatever produced an
 * assessment, the rest of the backend can rely on it.
 */
public record PronunciationAssessment(String text, int score, List<Word> words) {

    public PronunciationAssessment {
        requireText(text, "text");
        requireScore(score);
        if (words == null || words.isEmpty()) throw new IllegalArgumentException("An assessment has at least one word.");
        words = List.copyOf(words);
    }

    /** Every word was said well. */
    public boolean ok() {
        return words.stream().allMatch(Word::ok);
    }

    public record Word(String word, int score, boolean ok, List<Sound> sounds) {
        public Word {
            requireText(word, "word");
            requireScore(score);
            if (sounds == null || sounds.isEmpty()) throw new IllegalArgumentException("A word has at least one sound.");
            sounds = List.copyOf(sounds);
        }
    }

    /**
     * One sound of a word, in IPA.
     *
     * @param heard the sound that was heard in its place; the expected one when it was said well, null when
     *              nothing was heard there
     */
    public record Sound(String expected, String heard, int score, boolean ok) {
        public Sound {
            requireText(expected, "expected sound");
            requireScore(score);
            if (heard != null && heard.isBlank()) throw new IllegalArgumentException("A heard sound is not blank.");
        }
    }

    private static void requireText(String value, String what) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("An assessment's " + what + " is missing.");
    }

    private static void requireScore(int score) {
        if (score < 0 || score > 100) throw new IllegalArgumentException("A score is between 0 and 100, not " + score + ".");
    }
}
