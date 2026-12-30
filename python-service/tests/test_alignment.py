import pytest

from pronunciation.domain.alignment import Span, align
from pronunciation.domain.errors import AlignmentError
from tests.fakes import BLANK, GAP, LABELS, spoken


def ids(*labels: str) -> list[int]:
    return [LABELS.index(label) for label in labels]


def test_each_sound_is_found_where_it_was_said():
    emissions = spoken(["θ", "ɪ", "ŋ", "k"])
    spans = align(emissions.log_probs, ids("θ", "ɪ", "ŋ", "k"), BLANK)
    assert spans == [Span(GAP + i * (GAP + 1), GAP + i * (GAP + 1) + 1) for i in range(4)]


def test_a_sound_that_was_replaced_still_gets_a_place_between_its_neighbours():
    emissions = spoken(["t", "ɪ", "ŋ", "k"])
    spans = align(emissions.log_probs, ids("θ", "ɪ", "ŋ", "k"), BLANK)
    assert spans[0].end <= spans[1].start
    assert spans[1:] == [Span(GAP + i * (GAP + 1), GAP + i * (GAP + 1) + 1) for i in range(1, 4)]


def test_the_same_sound_twice_is_two_places():
    emissions = spoken(["t", "t"])
    first, second = align(emissions.log_probs, ids("t", "t"), BLANK)
    assert first.end < second.start  # a silent frame must lie between them


def test_a_recording_shorter_than_the_text_is_refused():
    emissions = spoken(["t"])
    with pytest.raises(AlignmentError):
        align(emissions.log_probs[:2], ids("θ", "ɪ", "ŋ", "k"), BLANK)
    with pytest.raises(AlignmentError):
        align(emissions.log_probs, [], BLANK)


def test_a_long_sentence_is_aligned_from_end_to_end():
    sounds = ["θ", "ɪ", "ŋ", "k", "s", "t"] * 40
    spans = align(spoken(sounds).log_probs, ids(*sounds), BLANK)
    assert [span.start for span in spans] == [GAP + i * (GAP + 1) for i in range(len(sounds))]
