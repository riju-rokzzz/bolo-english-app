import pytest

from pronunciation.domain.assessor import PronunciationAssessor
from pronunciation.domain.errors import UnscorableText
from pronunciation.domain.scoring import PhoneScorer, ScoringRules
from tests.fakes import SILENCE, FakeModel, FakePhonemizer

WORDS = {"think": ("θ", "ɪ", "ŋ", "k"), "it": ("ɪ", "t"), "very": ("v", "ɪ", "ɹ", "ɪ"), "sick": ("s", "ɪ", "kʰ")}


def assess(text: str, heard: list[str | None], confidence: float = 0.9):
    assessor = PronunciationAssessor(FakePhonemizer(WORDS), FakeModel(heard, confidence), PhoneScorer(ScoringRules()))
    return assessor.assess(SILENCE, text)


def test_a_word_said_well_scores_full_marks():
    result = assess("think", ["θ", "ɪ", "ŋ", "k"])
    assert result.score == 100
    assert [(w.word, w.ok) for w in result.words] == [("think", True)]
    assert all(p.ok and p.heard == p.expected for p in result.words[0].phones)


def test_a_replaced_sound_is_named_and_marks_its_word_only():
    result = assess("think it", ["t", "ɪ", "ŋ", "k", "ɪ", "t"])
    think, it = result.words
    th = think.phones[0]
    assert (th.expected, th.heard, th.ok, th.score) == ("θ", "t", False, 0)
    assert not think.ok and think.score == 75
    assert it.ok and it.score == 100
    assert result.score == 83  # five of the six sounds


def test_a_sound_that_was_left_out_is_reported_as_not_heard():
    result = assess("think", ["θ", "ɪ", "ŋ", None])
    k = result.words[0].phones[3]
    assert (k.heard, k.ok, k.score) == (None, False, 0)


def test_an_accent_variant_is_not_a_mistake_but_a_different_sound_is():
    rolled = assess("very", ["v", "ɪ", "r", "ɪ"])  # a rolled r for the American one
    assert rolled.words[0].ok and rolled.score == 100
    swapped = assess("very", ["w", "ɪ", "ɹ", "ɪ"])
    assert [p.heard for p in swapped.words[0].phones] == ["w", "ɪ", "ɹ", "ɪ"]
    assert not swapped.words[0].ok


def test_a_weaker_but_present_sound_scores_in_between():
    # the model heard mostly "t" but "θ" was there too, a third as strong
    import numpy as np

    from tests.fakes import LABELS, spoken

    emissions = spoken(["t", "ɪ", "ŋ", "k"])
    probs = np.exp(emissions.log_probs)
    frame = int(probs[:, LABELS.index("t")].argmax())
    probs[frame, LABELS.index("θ")] = probs[frame, LABELS.index("t")] / 3
    probs /= probs.sum(axis=1, keepdims=True)

    class Scripted(FakeModel):
        def _emissions(self, samples):
            return type(emissions)(np.log(probs), emissions.labels, emissions.blank, emissions.frame_seconds)

    result = PronunciationAssessor(FakePhonemizer(WORDS), Scripted([]), PhoneScorer(ScoringRules())).assess(
        SILENCE, "think"
    )
    th = result.words[0].phones[0]
    assert 60 <= th.score < 100 and th.ok


def test_times_are_in_seconds_and_in_order():
    phones = assess("think", ["θ", "ɪ", "ŋ", "k"]).words[0].phones
    assert phones[0].start == pytest.approx(0.06)
    assert all(a.end <= b.start for a, b in zip(phones, phones[1:], strict=False))


def test_a_sound_the_model_has_no_label_for_is_split_into_ones_it_has():
    result = assess("sick", ["s", "ɪ", "k"])  # "kʰ" is not a label; "k" is
    assert [p.expected for p in result.words[0].phones] == ["s", "ɪ", "k"]


def test_words_without_sounds_are_skipped_and_text_without_any_is_refused():
    result = assess("think !!!", ["θ", "ɪ", "ŋ", "k"])
    assert [w.word for w in result.words] == ["think"]
    with pytest.raises(UnscorableText):
        assess("??? !!!", ["θ"])
