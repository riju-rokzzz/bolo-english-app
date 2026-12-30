"""The values that travel between the parts of the service."""

from dataclasses import dataclass

import numpy as np


@dataclass(frozen=True)
class WordPhones:
    """One word of the text as the learner sees it, and the sounds a clear speaker makes for it."""

    word: str
    phones: tuple[str, ...]


@dataclass(frozen=True)
class Emissions:
    """What the acoustic model heard: for every 20 ms frame, the log-probability of each label."""

    log_probs: np.ndarray  # shape (frames, labels)
    labels: tuple[str, ...]
    blank: int
    frame_seconds: float


@dataclass(frozen=True)
class PhoneScore:
    expected: str
    #: the sound that was heard in its place; the expected one when it was said well, None when nothing was heard
    heard: str | None
    score: int  # 0..100
    ok: bool
    start: float  # seconds
    end: float


@dataclass(frozen=True)
class WordScore:
    word: str
    score: int
    ok: bool
    phones: tuple[PhoneScore, ...]


@dataclass(frozen=True)
class Assessment:
    text: str
    score: int
    words: tuple[WordScore, ...]
