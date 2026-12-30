"""
CTC forced alignment: given what the model heard in every frame and the sounds that were meant, finds the most
likely place of each sound in the recording (Viterbi over the sounds with a blank between each pair).
"""

from dataclasses import dataclass

import numpy as np

from pronunciation.domain.errors import AlignmentError


@dataclass(frozen=True)
class Span:
    """The frames in which one sound is emitted; `end` is exclusive."""

    start: int
    end: int


def align(log_probs: np.ndarray, tokens: list[int], blank: int) -> list[Span]:
    """One span per token, in order. Raises AlignmentError when the recording cannot hold every token."""
    frames = log_probs.shape[0]
    if not tokens:
        raise AlignmentError("There is nothing to align.")
    repeats = sum(1 for a, b in zip(tokens, tokens[1:], strict=False) if a == b)
    if frames < len(tokens) + repeats:
        raise AlignmentError("The recording is too short for the text.")

    # states: blank, token 0, blank, token 1, ..., blank
    states = np.full(2 * len(tokens) + 1, blank, dtype=np.int64)
    states[1::2] = tokens
    count = len(states)
    # a token may be entered from the token before it, skipping the blank, unless the two are the same sound
    may_skip = np.zeros(count, dtype=bool)
    may_skip[3::2] = states[3::2] != states[1:-2:2]

    score = np.full(count, -np.inf)
    score[0] = log_probs[0, states[0]]
    score[1] = log_probs[0, states[1]]
    came_from = np.zeros((frames, count), dtype=np.int8)  # how many states back the best path came from: 0, 1 or 2

    for t in range(1, frames):
        stay = score
        step = np.concatenate(([-np.inf], score[:-1]))
        skip = np.where(may_skip, np.concatenate(([-np.inf, -np.inf], score[:-2])), -np.inf)
        options = np.stack((stay, step, skip))
        best = options.argmax(axis=0)
        came_from[t] = best
        score = options[best, np.arange(count)] + log_probs[t, states]

    state = count - 1 if score[count - 1] >= score[count - 2] else count - 2
    if not np.isfinite(score[state]):
        raise AlignmentError("The recording does not fit the text.")

    path = np.empty(frames, dtype=np.int64)
    for t in range(frames - 1, -1, -1):
        path[t] = state
        state -= int(came_from[t, state])

    spans = []
    for index in range(len(tokens)):
        where = np.flatnonzero(path == 2 * index + 1)
        spans.append(Span(int(where[0]), int(where[-1]) + 1))
    return spans
