package com.boloenglish.speech;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares what a speech recogniser heard with what the learner meant to say. A word of the target counts as
 * understood when it was heard, in order; anything else the recogniser wrote down is ignored. This says whether
 * the learner was understood, not which sound went wrong.
 */
public final class SpokenCheck {

    /** One word of the target, as the learner sees it, and whether it was heard. */
    public record Word(String word, boolean ok) {}

    public record Result(boolean match, List<Word> words) {}

    private SpokenCheck() {}

    public static Result compare(String target, String heard) {
        List<String> shown = new ArrayList<>();
        List<String> want = new ArrayList<>();
        for (String piece : target.trim().split("\\s+")) {
            String key = key(piece);
            if (key.isEmpty()) continue;
            shown.add(piece.replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", ""));
            want.add(key);
        }
        List<String> got = new ArrayList<>();
        for (String piece : heard.trim().split("\\s+")) {
            String key = key(piece);
            if (!key.isEmpty()) got.add(key);
        }

        // longest common subsequence: the target words that were heard, in the order they were meant
        int[][] lcs = new int[want.size() + 1][got.size() + 1];
        for (int i = want.size() - 1; i >= 0; i--)
            for (int j = got.size() - 1; j >= 0; j--)
                lcs[i][j] = want.get(i).equals(got.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
        boolean[] ok = new boolean[want.size()];
        for (int i = 0, j = 0; i < want.size() && j < got.size(); ) {
            if (want.get(i).equals(got.get(j))) {
                ok[i] = true;
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) i++;
            else j++;
        }

        List<Word> words = new ArrayList<>();
        boolean all = !want.isEmpty();
        for (int i = 0; i < want.size(); i++) {
            words.add(new Word(shown.get(i), ok[i]));
            all &= ok[i];
        }
        return new Result(all, words);
    }

    /** A word reduced to what is compared: lower case, letters and digits only ("Don't," and "dont" are one word). */
    static String key(String word) {
        return word.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
