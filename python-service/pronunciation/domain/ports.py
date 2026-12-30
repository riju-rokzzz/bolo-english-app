"""
The two things the scoring logic needs from the outside world. Each port is a template: the public method
checks the contract and delegates to the one method an implementation writes, so an implementation that breaks
the contract fails here, loudly, and not as a wrong score further on.
"""

from abc import ABC, abstractmethod

import numpy as np

from pronunciation.domain.errors import ContractViolation
from pronunciation.domain.models import Emissions, WordPhones

SAMPLE_RATE = 16_000


class Phonemizer(ABC):
    """Turns text into the sounds a clear speaker would make, word by word."""

    def phonemize(self, text: str) -> list[WordPhones]:
        words = self._phonemize(text)
        for word in words:
            if not isinstance(word, WordPhones) or not word.word.strip():
                raise ContractViolation(f"{type(self).__name__} returned a word without text: {word!r}")
            if any(not isinstance(phone, str) or not phone or phone != phone.strip() for phone in word.phones):
                raise ContractViolation(f"{type(self).__name__} returned a blank sound in {word!r}")
        return words

    @abstractmethod
    def _phonemize(self, text: str) -> list[WordPhones]:
        """Words in reading order; a word may have no phones when it cannot be said (a stray symbol)."""


class AcousticModel(ABC):
    """Listens to 16 kHz mono speech and says how likely each sound is in every frame."""

    def emissions(self, samples: np.ndarray) -> Emissions:
        if samples.ndim != 1 or samples.size == 0 or not np.issubdtype(samples.dtype, np.floating):
            raise ContractViolation("An acoustic model takes a non-empty one-dimensional float array.")
        out = self._emissions(samples)
        name = type(self).__name__
        if out.log_probs.ndim != 2 or out.log_probs.shape[0] == 0:
            raise ContractViolation(
                f"{name} returned emissions of shape {out.log_probs.shape}, expected (frames, labels)."
            )
        if out.log_probs.shape[1] != len(out.labels):
            raise ContractViolation(f"{name} returned {out.log_probs.shape[1]} columns for {len(out.labels)} labels.")
        if not 0 <= out.blank < len(out.labels):
            raise ContractViolation(f"{name} named a blank label that does not exist: {out.blank}.")
        if out.frame_seconds <= 0:
            raise ContractViolation(f"{name} returned a frame length of {out.frame_seconds} s.")
        totals = np.exp(out.log_probs.astype(np.float64)).sum(axis=1)
        if not np.allclose(totals, 1.0, atol=1e-3):
            raise ContractViolation(f"{name} returned frames whose probabilities do not add up to 1.")
        return out

    @abstractmethod
    def _emissions(self, samples: np.ndarray) -> Emissions:
        """Log-probabilities per frame, normalised over the labels."""
