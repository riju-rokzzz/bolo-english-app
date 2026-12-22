package com.boloenglish.speech;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SpokenCheckTest {

    private static List<Boolean> marks(SpokenCheck.Result r) {
        return r.words().stream().map(SpokenCheck.Word::ok).toList();
    }

    @Test
    void aWordMatchesWhateverTheCaseAndPunctuation() {
        assertTrue(SpokenCheck.compare("routine", "Routine.").match());
        assertTrue(SpokenCheck.compare("Don't", "dont").match());
        assertFalse(SpokenCheck.compare("routine", "Rotten.").match());
    }

    @Test
    void nothingHeardIsNotAMatch() {
        SpokenCheck.Result r = SpokenCheck.compare("routine", "");
        assertFalse(r.match());
        assertEquals(List.of(false), marks(r));
    }

    @Test
    void eachWordOfASentenceIsMarkedAndThePunctuationIsNotShown() {
        SpokenCheck.Result r = SpokenCheck.compare("I would like a cup of coffee, please.", "I would like a cap of coffee please");
        assertFalse(r.match());
        assertEquals(List.of(true, true, true, true, false, true, true, true), marks(r));
        assertEquals("coffee", r.words().get(6).word());
        assertEquals("please", r.words().get(7).word());
    }

    @Test
    void extraWordsAreIgnoredButTheOrderCounts() {
        assertTrue(SpokenCheck.compare("a cup of coffee", "um a cup of hot coffee").match());
        SpokenCheck.Result swapped = SpokenCheck.compare("coffee cup", "cup coffee");
        assertFalse(swapped.match());
        assertEquals(1, marks(swapped).stream().filter(ok -> ok).count());
    }

    @Test
    void aRepeatedWordHasToBeSaidAsOftenAsItIsWritten() {
        SpokenCheck.Result r = SpokenCheck.compare("very very good", "very good");
        assertFalse(r.match());
        assertEquals(2, marks(r).stream().filter(ok -> ok).count());
    }
}
