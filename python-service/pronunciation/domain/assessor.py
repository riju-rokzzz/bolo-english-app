"""The use case: a recording and the text that was meant in, a score for every word and sound out."""

import numpy as np

from pronunciation.domain.alignment import align
from pronunciation.domain.errors import UnscorableText
from pronunciation.domain.models import Assessment, PhoneScore, WordPhones, WordScore
from pronunciation.domain.ports import AcousticModel, Phonemizer
from pronunciation.domain.scoring import PhoneScorer


class PronunciationAssessor:
    def __init__(self, phonemizer: Phonemizer, model: AcousticModel, scorer: PhoneScorer):
        self._phonemizer = phonemizer
        self._model = model
        self._scorer = scorer

    def assess(self, samples: np.ndarray, text: str) -> Assessment:
        emissions = self._model.emissions(samples)
        index = {label: i for i, label in enumerate(emissions.labels)}
        words = [_known(word, index) for word in self._phonemizer.phonemize(text)]
        words = [word for word in words if word.phones]
        phones = [phone for word in words for phone in word.phones]
        if not phones:
            raise UnscorableText("There is nothing to say in that text.")

        spans = align(emissions.log_probs, [index[phone] for phone in phones], emissions.blank)
        scores = iter(self._scorer.score(emissions, phones, spans))
        scored = [_word(word.word, [next(scores) for _ in word.phones]) for word in words]
        return Assessment(text=text, score=_mean([p.score for w in scored for p in w.phones]), words=tuple(scored))


def _known(word: WordPhones, index: dict[str, int]) -> WordPhones:
    """The word with every sound spelled in the model's labels; a sound it has no label for is split or dropped."""
    return WordPhones(word.word, tuple(label for phone in word.phones for label in _split(phone, index)))


def _split(phone: str, index: dict[str, int]) -> list[str]:
    if phone in index:
        return [phone]
    labels, start = [], 0
    while start < len(phone):
        for end in range(len(phone), start, -1):
            if phone[start:end] in index:
                labels.append(phone[start:end])
                start = end
                break
        else:
            start += 1
    return labels


def _word(word: str, phones: list[PhoneScore]) -> WordScore:
    return WordScore(
        word=word, score=_mean([p.score for p in phones]), ok=all(p.ok for p in phones), phones=tuple(phones)
    )


def _mean(scores: list[int]) -> int:
    return round(sum(scores) / len(scores))
