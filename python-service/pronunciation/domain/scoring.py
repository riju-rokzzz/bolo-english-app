"""
Goodness of pronunciation. Each expected sound gets the stretch of the recording around the place it was
aligned to; within that stretch, the model's confidence in the expected sound is compared with its confidence in
the sound it heard most clearly. Equal confidence is 100; the score falls as the expected sound fades.
"""

import math
from dataclasses import dataclass

import numpy as np

from pronunciation.domain.alignment import Span
from pronunciation.domain.models import Emissions, PhoneScore
from pronunciation.domain.phones import accepted, is_vowel


@dataclass(frozen=True)
class ScoringRules:
    #: a consonant at or above this score was said well
    ok_consonant: int = 60
    #: vowels shift with accent and the model is less sure of them, so they pass more easily
    ok_vowel: int = 40
    #: the expected sound this many times weaker than the heard one scores 0
    zero_ratio: float = 0.01
    #: when no sound at all reaches this probability, nothing was said there
    presence_floor: float = 0.05
    #: how many frames (20 ms each) around a sound still belong to it
    reach: int = 2

    def __post_init__(self) -> None:
        if not 0 < self.zero_ratio < 1 or not 0 < self.presence_floor < 1 or self.reach < 0:
            raise ValueError("Scoring rules are out of range.")

    def threshold(self, phone: str) -> int:
        return self.ok_vowel if is_vowel(phone) else self.ok_consonant


class PhoneScorer:
    def __init__(self, rules: ScoringRules):
        self._rules = rules

    def score(self, emissions: Emissions, phones: list[str], spans: list[Span]) -> list[PhoneScore]:
        index = {label: i for i, label in enumerate(emissions.labels)}
        # the blank and the markers (<s>, <unk>, ...) are not sounds anyone can make
        silent = [i for i, label in enumerate(emissions.labels) if i == emissions.blank or label.startswith("<")]
        probs = np.exp(emissions.log_probs)
        windows = _windows(spans, probs.shape[0], self._rules.reach)

        scores = []
        for phone, span, (start, end) in zip(phones, spans, windows, strict=True):
            peak = probs[start:end].max(axis=0)
            peak[silent] = 0.0
            heard = int(peak.argmax())
            wanted = max(peak[index[p]] for p in accepted(phone) if p in index)
            score = self._grade(wanted, float(peak[heard]))
            ok = score >= self._rules.threshold(phone)
            said = peak[heard] >= self._rules.presence_floor
            scores.append(
                PhoneScore(
                    expected=phone,
                    heard=(phone if ok else emissions.labels[heard]) if said else None,
                    score=score,
                    ok=ok,
                    start=round(span.start * emissions.frame_seconds, 2),
                    end=round(span.end * emissions.frame_seconds, 2),
                )
            )
        return scores

    def _grade(self, wanted: float, heard: float) -> int:
        if heard < self._rules.presence_floor or wanted <= 0:
            return 0
        ratio = min(1.0, wanted / heard)
        return round(100 * max(0.0, 1 - math.log(ratio) / math.log(self._rules.zero_ratio)))


def _windows(spans: list[Span], frames: int, reach: int) -> list[tuple[int, int]]:
    """The frames that belong to each sound: its own, plus a few around it, never crossing into a neighbour's."""
    windows = []
    for i, span in enumerate(spans):
        left = 0 if i == 0 else (spans[i - 1].end + span.start + 1) // 2
        right = frames if i == len(spans) - 1 else (span.end + spans[i + 1].start + 1) // 2
        windows.append((max(left, span.start - reach), min(right, span.end + reach)))
    return windows
